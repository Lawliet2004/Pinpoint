package com.pinpoint.app.indexer

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pinpoint.app.PinpointApp
import com.pinpoint.app.ai.EncoderModality
import com.pinpoint.app.ai.ModelMissingException
import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.data.model.IndexedChunk
import kotlinx.coroutines.CancellationException

/**
 * Incremental background indexer using selective modality loading:
 * Pass 1 (TEXT_ONLY encoder): indexes all text, code, and PDF text chunks.
 * Pass 2 (TEXT_AND_VISION encoder): indexes images and rendered PDF pages.
 * Pauses automatically if battery drops below 20% or device enters severe thermal throttling.
 */
class IndexingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PinpointApp).container
        val settings = container.settingsRepository.settings.value
        val forceReindex = inputData.getBoolean(KEY_FORCE_REINDEX, false)

        if (settings.selectedFolderUris.isEmpty()) {
            return Result.success(workDataOf(KEY_STATUS to "No folders selected"))
        }

        val healthGuard = DeviceHealthGuard(applicationContext)
        healthGuard.shouldPauseIndexing()?.let { reason ->
            setProgress(workDataOf(KEY_STATUS to reason))
            return Result.retry()
        }

        if (!container.embedder.isModelInstalled()) {
            return Result.failure(
                workDataOf(KEY_STATUS to "Missing model: ${container.embedder.expectedModelFile().name}")
            )
        }

        val scanner = LocalFileScanner(applicationContext)
        val preparer = FileContentPreparer(applicationContext)
        val dim = settings.embeddingDim

        val allFiles = scanner.scanFolders(settings.selectedFolderUris)
        container.vectorRepository.pruneMissingFiles(allFiles.map { it.displayPath }.toSet())

        val pendingFiles = if (forceReindex) {
            allFiles
        } else {
            allFiles.filter { file ->
                val indexedAt = container.vectorRepository.getIndexedModifiedAt(file.displayPath)
                indexedAt == null || indexedAt < file.modifiedAt
            }
        }

        if (pendingFiles.isEmpty()) {
            return Result.success(workDataOf(KEY_STATUS to "Up to date (${allFiles.size} files)"))
        }

        val textAndPdf = pendingFiles.filter {
            it.fileType == FileType.TEXT || it.fileType == FileType.CODE || it.fileType == FileType.PDF
        }
        val visionTargets = pendingFiles.filter {
            it.fileType == FileType.IMAGE || it.fileType == FileType.PDF
        }

        val totalSteps = pendingFiles.size
        var completed = 0
        var skipped = 0
        // Only PDFs span both Pass 1 (text) and Pass 2 (rendered pages); release immediately after upsert.
        val stagedPdfChunks = HashMap<String, MutableList<IndexedChunk>>()

        preparer.cleanupTempCache()
        try {
            // Pass 1: TEXT_ONLY encoder (270M text core only -> minimal RAM)
            if (textAndPdf.isNotEmpty()) {
                container.embedder.ensureModality(EncoderModality.TEXT_ONLY)
                for (file in textAndPdf) {
                    val pauseReason = healthGuard.shouldPauseIndexing()
                    if (isStopped || pauseReason != null) {
                        if (pauseReason != null) setProgress(workDataOf(KEY_STATUS to pauseReason))
                        return Result.retry()
                    }
                    setProgress(workDataOf(KEY_CURRENT to completed, KEY_TOTAL to totalSteps, KEY_STATUS to "Indexing text: ${file.fileName}"))

                    try {
                        when (file.fileType) {
                            FileType.TEXT, FileType.CODE -> {
                                val raw = preparer.readPlainText(file.uri)
                                val chunks = TextChunker.chunk(raw).mapIndexed { idx, piece ->
                                    val vec = container.embedder.embedTextDocument(file.fileName, piece, dim)
                                    IndexedChunk(
                                        filePath = file.displayPath,
                                        fileUri = file.uri.toString(),
                                        fileName = file.fileName,
                                        fileType = file.fileType,
                                        mimeType = file.mimeType,
                                        fileSize = file.fileSize,
                                        modifiedAt = file.modifiedAt,
                                        chunkIndex = idx,
                                        rawTextPreview = piece.take(300),
                                        embedding = vec
                                    )
                                }
                                if (chunks.isNotEmpty()) container.vectorRepository.upsertFileChunks(chunks)
                                completed++
                            }

                            FileType.PDF -> {
                                val pdfChunks = stagedPdfChunks.getOrPut(file.displayPath) { mutableListOf() }
                                var chunkCounter = 0
                                preparer.extractPdfTextByPage(file.uri).forEach { (pageNum, pageText) ->
                                    TextChunker.chunk(pageText).forEach { piece ->
                                        val vec = container.embedder.embedTextDocument(file.fileName, piece, dim)
                                        pdfChunks.add(
                                            IndexedChunk(
                                                filePath = file.displayPath,
                                                fileUri = file.uri.toString(),
                                                fileName = file.fileName,
                                                fileType = FileType.PDF,
                                                mimeType = file.mimeType,
                                                fileSize = file.fileSize,
                                                modifiedAt = file.modifiedAt,
                                                chunkIndex = chunkCounter++,
                                                pageNumber = pageNum,
                                                rawTextPreview = piece.take(300),
                                                embedding = vec
                                            )
                                        )
                                    }
                                }
                            }

                            else -> Unit
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ModelMissingException) {
                        throw e
                    } catch (_: Exception) {
                        // Skip unreadable or password-protected files without aborting the batch.
                        if (file.fileType != FileType.PDF) skipped++
                    }
                }
            }

            // Pass 2: TEXT_AND_VISION encoder (loads 170M vision encoder for images + PDF page renders)
            if (visionTargets.isNotEmpty()) {
                container.embedder.ensureModality(EncoderModality.TEXT_AND_VISION)
                for (file in visionTargets) {
                    val pauseReason = healthGuard.shouldPauseIndexing()
                    if (isStopped || pauseReason != null) {
                        if (pauseReason != null) setProgress(workDataOf(KEY_STATUS to pauseReason))
                        return Result.retry()
                    }
                    setProgress(workDataOf(KEY_CURRENT to completed, KEY_TOTAL to totalSteps, KEY_STATUS to "Indexing visuals: ${file.fileName}"))

                    try {
                        when (file.fileType) {
                            FileType.IMAGE -> {
                                val prepared = preparer.prepareImageForEmbedding(file.uri)
                                if (prepared != null) {
                                    try {
                                        val vec = container.embedder.embedImageFile(prepared, dim)
                                        container.vectorRepository.upsertFileChunks(
                                            listOf(
                                                IndexedChunk(
                                                    filePath = file.displayPath,
                                                    fileUri = file.uri.toString(),
                                                    fileName = file.fileName,
                                                    fileType = FileType.IMAGE,
                                                    mimeType = file.mimeType,
                                                    fileSize = file.fileSize,
                                                    modifiedAt = file.modifiedAt,
                                                    chunkIndex = 0,
                                                    embedding = vec
                                                )
                                            )
                                        )
                                        completed++
                                    } finally {
                                        prepared.delete()
                                    }
                                } else {
                                    skipped++
                                }
                            }

                            FileType.PDF -> {
                                val chunks = stagedPdfChunks.remove(file.displayPath) ?: mutableListOf()
                                val rendered = preparer.renderPdfPagesToImages(file.uri)
                                var chunkCounter = chunks.size
                                for (pageImg in rendered) {
                                    try {
                                        val vec = container.embedder.embedImageFile(pageImg.tempFile, dim)
                                        chunks.add(
                                            IndexedChunk(
                                                filePath = file.displayPath,
                                                fileUri = file.uri.toString(),
                                                fileName = file.fileName,
                                                fileType = FileType.PDF,
                                                mimeType = file.mimeType,
                                                fileSize = file.fileSize,
                                                modifiedAt = file.modifiedAt,
                                                chunkIndex = chunkCounter++,
                                                pageNumber = pageImg.pageNumber,
                                                rawTextPreview = "Visual page ${pageImg.pageNumber}",
                                                embedding = vec
                                            )
                                        )
                                    } finally {
                                        pageImg.tempFile.delete()
                                    }
                                }
                                if (chunks.isNotEmpty()) {
                                    container.vectorRepository.upsertFileChunks(chunks)
                                    completed++
                                } else {
                                    skipped++
                                }
                            }

                            else -> Unit
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ModelMissingException) {
                        throw e
                    } catch (_: Exception) {
                        stagedPdfChunks.remove(file.displayPath)
                        skipped++
                    }
                }
            }

            val summary = if (skipped > 0) "Indexed $completed files ($skipped skipped)" else "Indexed $completed files"
            return Result.success(workDataOf(KEY_STATUS to summary))
        } catch (e: ModelMissingException) {
            return Result.failure(workDataOf(KEY_STATUS to e.message))
        } catch (e: Exception) {
            return Result.failure(workDataOf(KEY_STATUS to (e.message ?: "Indexing error")))
        } finally {
            preparer.cleanupTempCache()
            container.embedder.unload()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "pinpoint_incremental_index"
        const val KEY_FORCE_REINDEX = "force_reindex"
        const val KEY_CURRENT = "current"
        const val KEY_TOTAL = "total"
        const val KEY_STATUS = "status"

        fun enqueue(context: Context, forceReindex: Boolean = false) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val req = OneTimeWorkRequestBuilder<IndexingWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_FORCE_REINDEX to forceReindex))
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
