package com.pinpoint.app.data.model

data class IndexedChunk(
    val id: Long = 0L,
    val fileId: Long = 0L,
    val filePath: String,
    val fileUri: String,
    val fileName: String,
    val fileType: FileType,
    val mimeType: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val chunkIndex: Int,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val pageNumber: Int? = null,
    val rawTextPreview: String? = null,
    val embedding: FloatArray,
    val embeddingDim: Int = embedding.size
)

data class SearchResult(
    val chunkId: Long,
    val filePath: String,
    val fileUri: String,
    val fileName: String,
    val fileType: FileType,
    val mimeType: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val chunkIndex: Int,
    val startMs: Long?,
    val endMs: Long?,
    val pageNumber: Int?,
    val rawTextPreview: String?,
    val score: Float
)

data class ExtractedAnswer(
    val fieldLabel: String,
    val value: String,
    val sourceFileName: String,
    val sourceFilePath: String,
    val sourceFileUri: String,
    val sourceMimeType: String,
    val confidence: Float
)

data class StorageStats(
    val indexedFiles: Int,
    val indexedChunks: Int,
    val dbSizeBytes: Long
)
