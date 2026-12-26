package com.pinpoint.app.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.InputData
import com.pinpoint.app.data.db.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * LiteRT-LM runner for Google EmbeddingGemma 2 (740M modular: 270M text + 170M vision + 300M audio).
 *
 * Key optimizations:
 * - Selective encoder loading: only initializes vision/audio backends when that modality is active.
 * - Official prefixes strictly enforced for text queries/documents; omitted for vision/audio.
 * - Matryoshka truncation + L2 renormalization to targetDim (128/256/512/768).
 *
 * Note: Exact LiteRT-LM EmbeddingEngine signatures can vary slightly across minor 0.20.x releases;
 * all SDK calls are isolated in this single file for easy version alignment.
 */
class LiteRtLmEmbedder(
    private val context: Context,
    private val modelFileName: String = DEFAULT_MODEL_FILE
) : EmbeddingProvider {

    private val mutex = Mutex()
    private var engine: EmbeddingEngine? = null
    private var activeModality: EncoderModality? = null

    override fun expectedModelFile(): File {
        val dir = File(context.getExternalFilesDir(null), "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, modelFileName)
    }

    override fun isModelInstalled(): Boolean = expectedModelFile().let { it.exists() && it.length() > 0L }

    override suspend fun ensureModality(modality: EncoderModality) {
        mutex.withLock {
            ensureModalityLocked(modality)
        }
    }

    private suspend fun ensureModalityLocked(modality: EncoderModality) = withContext(Dispatchers.IO) {
        if (engine != null && activeModality == modality) return@withContext

        val modelFile = expectedModelFile()
        if (!modelFile.exists()) throw ModelMissingException(modelFile)

        // Release previous modality weights before loading new encoders to cap peak RAM.
        engine?.close()
        engine = null

        val config = when (modality) {
            EncoderModality.TEXT_ONLY -> EmbeddingEngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU()
            )
            EncoderModality.TEXT_AND_VISION -> EmbeddingEngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                visionBackend = Backend.GPU()
            )
            EncoderModality.TEXT_AND_AUDIO -> EmbeddingEngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                audioBackend = Backend.CPU()
            )
        }

        val newEngine = EmbeddingEngine(config)
        newEngine.initialize()
        engine = newEngine
        activeModality = modality
    }

    override suspend fun embedTextQuery(query: String, targetDim: Int): FloatArray = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (engine == null) ensureModalityLocked(EncoderModality.TEXT_ONLY)
            val prefixed = "$QUERY_PREFIX${query.trim()}"
            val raw = engine!!.computeEmbedding(listOf(InputData.Text(prefixed))).embedding
            VectorMath.truncateAndNormalize(raw, targetDim)
        }
    }

    override suspend fun embedTextDocument(title: String, text: String, targetDim: Int): FloatArray = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (engine == null) ensureModalityLocked(EncoderModality.TEXT_ONLY)
            val safeTitle = title.trim().ifEmpty { "none" }
            val prefixed = "title: $safeTitle | text: ${text.trim()}"
            val raw = engine!!.computeEmbedding(listOf(InputData.Text(prefixed))).embedding
            VectorMath.truncateAndNormalize(raw, targetDim)
        }
    }

    override suspend fun embedImageFile(imageFile: File, targetDim: Int): FloatArray = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (activeModality != EncoderModality.TEXT_AND_VISION) {
                ensureModalityLocked(EncoderModality.TEXT_AND_VISION)
            }
            // Images MUST be passed without any text instruction prefix.
            val raw = engine!!.computeEmbedding(listOf(InputData.Image(imageFile.readBytes()))).embedding
            VectorMath.truncateAndNormalize(raw, targetDim)
        }
    }

    override suspend fun unload() = mutex.withLock {
        withContext(Dispatchers.IO) {
            engine?.close()
            engine = null
            activeModality = null
        }
    }

    override fun close() {
        engine?.close()
        engine = null
        activeModality = null
    }

    companion object {
        const val DEFAULT_MODEL_FILE = "embeddinggemma-2-740m.litertlm"
        const val QUERY_PREFIX = "task: search result | query: "
    }
}
