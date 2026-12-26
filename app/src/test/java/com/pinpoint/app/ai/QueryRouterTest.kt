package com.pinpoint.app.ai

import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.data.model.QueryIntent
import com.pinpoint.app.data.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QueryRouterTest {

    @Test
    fun detectsFileTypeFilterAndCleansSemanticQuery() {
        val plan = QueryRouter.parse("Find my boarding pass PDF")
        assertEquals(setOf(FileType.PDF), plan.fileTypeFilters)
        assertEquals(QueryIntent.EXTRACT_INFO, plan.intent)
        assertEquals("boarding pass", plan.semanticQuery)
    }

    @Test
    fun extractsPanNumberFromTopTextChunk() {
        val plan = QueryRouter.parse("What is my PAN card number")
        assertEquals(QueryIntent.EXTRACT_INFO, plan.intent)
        assertEquals("PAN Number", plan.extractionTarget)

        val mockResult = SearchResult(
            chunkId = 1L,
            filePath = "/storage/emulated/0/Documents/tax.txt",
            fileUri = "content://doc/1",
            fileName = "tax.txt",
            fileType = FileType.TEXT,
            mimeType = "text/plain",
            fileSize = 128L,
            modifiedAt = 0L,
            chunkIndex = 0,
            startMs = null,
            endMs = null,
            pageNumber = null,
            rawTextPreview = "Applicant Permanent Account Number: ABCDE1234F issued by IT Dept",
            score = 0.88f
        )

        val answer = QueryRouter.tryQuickPatternExtract(plan, listOf(mockResult))
        assertNotNull(answer)
        assertEquals("ABCDE1234F", answer!!.value)
    }

    @Test
    fun flightPnrPatternDoesNotMatchPlainEnglishWords() {
        val plan = QueryRouter.parse("flight ticket number")
        val mockResult = SearchResult(
            chunkId = 2L,
            filePath = "/storage/emulated/0/Downloads/trip.txt",
            fileUri = "content://doc/2",
            fileName = "trip.txt",
            fileType = FileType.TEXT,
            mimeType = "text/plain",
            fileSize = 64L,
            modifiedAt = 0L,
            chunkIndex = 0,
            startMs = null,
            endMs = null,
            pageNumber = null,
            rawTextPreview = "FLIGHT TICKET CONFIRMED BOARDING SOON",
            score = 0.80f
        )
        assertNull(QueryRouter.tryQuickPatternExtract(plan, listOf(mockResult)))
    }
}
