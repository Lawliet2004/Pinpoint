package com.pinpoint.app.ai

import com.pinpoint.app.data.model.ExtractedAnswer
import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.data.model.QueryIntent
import com.pinpoint.app.data.model.QueryPlan
import com.pinpoint.app.data.model.SearchResult

/**
 * Lightweight zero-latency query parser executed before vector search.
 * Detects:
 * 1. Explicit file-type constraints (strict SQLite WHERE filters).
 * 2. Intent: LOCATE vs EXTRACT_INFO (triggers RAG/OCR extraction pipeline).
 */
object QueryRouter {

    private val fileTypeKeywords: Map<FileType, List<Regex>> = mapOf(
        FileType.PDF to listOf(Regex("\\bpdfs?\\b", RegexOption.IGNORE_CASE)),
        FileType.IMAGE to listOf(
            Regex("\\b(images?|photos?|pictures?|screenshots?|pics?|jpg|png)\\b", RegexOption.IGNORE_CASE)
        ),
        FileType.VIDEO to listOf(
            Regex("\\b(videos?|clips?|recordings?\\s+video|mp4|movies?)\\b", RegexOption.IGNORE_CASE)
        ),
        FileType.AUDIO to listOf(
            Regex("\\b(audio|voice\\s*notes?|voice\\s*memos?|recordings?|mp3|podcasts?)\\b", RegexOption.IGNORE_CASE)
        ),
        FileType.CODE to listOf(
            Regex("\\b(code|source\\s*files?|scripts?|kotlin|python|java|json)\\b", RegexOption.IGNORE_CASE)
        ),
        FileType.TEXT to listOf(
            Regex("\\b(docs?|documents?|notes?|markdown|txt)\\b", RegexOption.IGNORE_CASE)
        )
    )

    private val extractionTargets: List<Pair<String, Regex>> = listOf(
        "PAN Number" to Regex("\\bpan(\\s+card)?(\\s+number|\\s+no)?\\b", RegexOption.IGNORE_CASE),
        "Aadhaar Number" to Regex("\\b(aadhaar|aadhar|uidai)(\\s+card)?(\\s+number|\\s+no)?\\b", RegexOption.IGNORE_CASE),
        "Train / PNR Number" to Regex("\\b(pnr|train\\s+(number|no)|irctc)\\b", RegexOption.IGNORE_CASE),
        "Flight Ticket / PNR" to Regex("\\b(flight|boarding\\s+pass|airline|ticket\\s+(number|no)|booking\\s+ref)\\b", RegexOption.IGNORE_CASE),
        "Passport Number" to Regex("\\bpassport(\\s+number|\\s+no)?\\b", RegexOption.IGNORE_CASE),
        "Invoice / Order ID" to Regex("\\b(invoice|order|receipt)(\\s+(number|no|id))?\\b", RegexOption.IGNORE_CASE)
    )

    private val genericExtractPrefix = Regex(
        "^(what('s| is)|find|get|extract|tell me|show me)\\s+(my\\s+)?",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawQuery: String, manualChipFilters: Set<FileType> = emptySet()): QueryPlan {
        val trimmed = rawQuery.trim()
        val detectedTypes = mutableSetOf<FileType>()
        detectedTypes.addAll(manualChipFilters)

        for ((type, patterns) in fileTypeKeywords) {
            if (patterns.any { it.containsMatchIn(trimmed) }) {
                detectedTypes.add(type)
            }
        }

        val matchedTarget = extractionTargets.firstOrNull { (_, rx) -> rx.containsMatchIn(trimmed) }?.first
        val isExtract = matchedTarget != null || (
            genericExtractPrefix.containsMatchIn(trimmed) &&
                Regex("\\b(number|no|id|code|pin|amount|total|date|address)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(trimmed)
            )

        var cleanedSemantic = trimmed
            .replace(genericExtractPrefix, "")
            .trim()

        // Strip standalone file-type words from semantic query when other terms exist,
        // because strict SQLite metadata filtering already enforces file_type.
        for ((type, patterns) in fileTypeKeywords) {
            if (type in detectedTypes) {
                for (rx in patterns) {
                    val candidate = cleanedSemantic.replace(rx, " ").replace(Regex("\\s+"), " ").trim()
                    if (candidate.length >= 2) cleanedSemantic = candidate
                }
            }
        }
        if (cleanedSemantic.isEmpty()) cleanedSemantic = trimmed

        return QueryPlan(
            rawQuery = trimmed,
            semanticQuery = cleanedSemantic,
            fileTypeFilters = detectedTypes,
            intent = if (isExtract) QueryIntent.EXTRACT_INFO else QueryIntent.LOCATE,
            extractionTarget = matchedTarget
        )
    }

    /**
     * Phase 1 fast regex fallback over retrieved text chunks.
     * Phase 3 replaces/augments this with ML Kit OCR (for images/scanned PDFs) + Gemma 4 RAG.
     */
    fun tryQuickPatternExtract(plan: QueryPlan, topResults: List<SearchResult>): ExtractedAnswer? {
        if (plan.intent != QueryIntent.EXTRACT_INFO) return null
        val pattern = when (plan.extractionTarget) {
            "PAN Number" -> Regex("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b")
            "Aadhaar Number" -> Regex("\\b[2-9][0-9]{3}[\\s-]?[0-9]{4}[\\s-]?[0-9]{4}\\b")
            "Train / PNR Number" -> Regex("\\b\\d{10}\\b|\\b\\d{5}\\b")
            // Require at least one digit so normal 6-letter English words ("FLIGHT", "TICKET") are not matched.
            "Flight Ticket / PNR" -> Regex("\\b(?=[A-Z0-9]{6}\\b)(?=.*\\d)[A-Z0-9]{6}\\b")
            "Passport Number" -> Regex("\\b[A-Z][0-9]{7}\\b")
            else -> return null
        }

        for (result in topResults.take(3)) {
            val text = result.rawTextPreview ?: continue
            val match = pattern.find(text) ?: continue
            return ExtractedAnswer(
                fieldLabel = plan.extractionTarget ?: "Extracted Value",
                value = match.value.trim(),
                sourceFileName = result.fileName,
                sourceFilePath = result.filePath,
                sourceFileUri = result.fileUri,
                sourceMimeType = result.mimeType,
                confidence = result.score
            )
        }
        return null
    }
}
