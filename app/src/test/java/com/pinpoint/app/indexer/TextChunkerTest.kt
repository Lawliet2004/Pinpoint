package com.pinpoint.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {

    @Test
    fun emptyOrBlankReturnsNoChunks() {
        assertTrue(TextChunker.chunk("   \n\t  ").isEmpty())
    }

    @Test
    fun shortTextReturnsSingleChunk() {
        val chunks = TextChunker.chunk("Hello offline world", maxChars = 100)
        assertEquals(listOf("Hello offline world"), chunks)
    }

    @Test
    fun longTextSplitsWithOverlapAndRespectsMaxChars() {
        val text = (1..200).joinToString(" ") { "word$it" }
        val chunks = TextChunker.chunk(text, maxChars = 120, overlapChars = 25)

        assertTrue(chunks.size > 5)
        assertTrue(chunks.all { it.length <= 120 })
        assertTrue(chunks.first().startsWith("word1"))
        assertTrue(chunks.last().endsWith("word200"))
    }
}
