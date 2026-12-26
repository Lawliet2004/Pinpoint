package com.pinpoint.app.indexer

object TextChunker {

    /**
     * Splits text/code into overlapping word-boundary chunks sized for EmbeddingGemma 2.
     */
    fun chunk(text: String, maxChars: Int = 1000, overlapChars: Int = 150): List<String> {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChars) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < cleaned.length) {
            var end = minOf(start + maxChars, cleaned.length)
            if (end < cleaned.length) {
                val lastSpace = cleaned.lastIndexOf(' ', end)
                if (lastSpace > start + maxChars / 2) end = lastSpace
            }
            val slice = cleaned.substring(start, end).trim()
            if (slice.isNotEmpty()) chunks.add(slice)
            if (end >= cleaned.length) break
            start = (end - overlapChars).coerceAtLeast(start + 1)
        }
        return chunks
    }
}
