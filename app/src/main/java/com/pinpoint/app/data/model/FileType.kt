package com.pinpoint.app.data.model

enum class FileType(val dbValue: String, val label: String) {
    PDF("pdf", "PDFs"),
    IMAGE("image", "Images"),
    VIDEO("video", "Videos"),
    AUDIO("audio", "Audio"),
    TEXT("text", "Docs"),
    CODE("code", "Code");

    companion object {
        fun fromDb(value: String): FileType =
            entries.firstOrNull { it.dbValue == value } ?: TEXT

        fun detect(fileName: String, mimeType: String?): FileType? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mime = mimeType?.lowercase().orEmpty()

            return when {
                mime == "application/pdf" || ext == "pdf" -> PDF
                mime.startsWith("image/") || ext in IMAGE_EXTS -> IMAGE
                mime.startsWith("video/") || ext in VIDEO_EXTS -> VIDEO
                mime.startsWith("audio/") || ext in AUDIO_EXTS -> AUDIO
                ext in CODE_EXTS -> CODE
                mime.startsWith("text/") || ext in TEXT_EXTS -> TEXT
                else -> null
            }
        }

        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "heic", "bmp")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")
        private val AUDIO_EXTS = setOf("mp3", "m4a", "wav", "ogg", "opus", "flac", "aac")
        private val CODE_EXTS = setOf(
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "h",
            "hpp", "rs", "go", "swift", "rb", "php", "sh", "sql", "xml", "json",
            "yaml", "yml", "toml", "gradle", "html", "css"
        )
        private val TEXT_EXTS = setOf("txt", "md", "markdown", "csv", "tsv", "log", "rtf")
    }
}
