package com.pinpoint.app.data.model

enum class QueryIntent {
    LOCATE,
    EXTRACT_INFO
}

data class QueryPlan(
    val rawQuery: String,
    val semanticQuery: String,
    val fileTypeFilters: Set<FileType>,
    val intent: QueryIntent,
    val extractionTarget: String? = null
)

data class AppSettings(
    val selectedFolderUris: List<String> = emptyList(),
    val embeddingDim: Int = 256,
    val biometricLockEnabled: Boolean = false
)
