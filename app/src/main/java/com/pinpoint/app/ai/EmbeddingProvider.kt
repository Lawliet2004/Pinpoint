package com.pinpoint.app.ai

import java.io.Closeable
import java.io.File

enum class EncoderModality {
    TEXT_ONLY,
    TEXT_AND_VISION,
    TEXT_AND_AUDIO
}

class ModelMissingException(val expectedFile: File) : IllegalStateException(
    "EmbeddingGemma 2 model file not found at ${expectedFile.absolutePath}"
)

interface EmbeddingProvider : Closeable {
    fun isModelInstalled(): Boolean
    fun expectedModelFile(): File

    /**
     * Switches active modality encoders so only needed sub-models occupy RAM.
     */
    suspend fun ensureModality(modality: EncoderModality)

    /**
     * Embeds a user text search query using the official EmbeddingGemma 2 query prefix:
     * "task: search result | query: {query}"
     */
    suspend fun embedTextQuery(query: String, targetDim: Int): FloatArray

    /**
     * Embeds a text/code/PDF document chunk using the official EmbeddingGemma 2 document prefix:
     * "title: {title} | text: {text}"
     */
    suspend fun embedTextDocument(title: String, text: String, targetDim: Int): FloatArray

    /**
     * Embeds an image (or rendered PDF page) directly via the vision encoder without any text prefix.
     */
    suspend fun embedImageFile(imageFile: File, targetDim: Int): FloatArray

    /**
     * Releases native weights from RAM when indexing/search is idle.
     */
    suspend fun unload()
}
