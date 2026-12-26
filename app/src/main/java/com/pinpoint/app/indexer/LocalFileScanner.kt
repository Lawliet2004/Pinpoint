package com.pinpoint.app.indexer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.pinpoint.app.data.model.FileType

data class ScannedFile(
    val uri: Uri,
    val displayPath: String,
    val fileName: String,
    val fileType: FileType,
    val mimeType: String,
    val fileSize: Long,
    val modifiedAt: Long
)

class LocalFileScanner(private val context: Context) {

    /**
     * Walks user-authorized SAF folder trees recursively and collects Phase 1 indexable files.
     * Phase 2 extends this filter set to include VIDEO and AUDIO.
     */
    fun scanFolders(
        treeUris: List<String>,
        allowedTypes: Set<FileType> = setOf(FileType.TEXT, FileType.CODE, FileType.PDF, FileType.IMAGE)
    ): List<ScannedFile> {
        val discovered = mutableListOf<ScannedFile>()
        for (rawUri in treeUris) {
            val treeUri = Uri.parse(rawUri)
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: continue
            val rootLabel = formatTreeRootPath(treeUri, root.name ?: "Folder")
            walk(root, rootLabel, allowedTypes, discovered)
        }
        return discovered
    }

    private fun walk(
        dir: DocumentFile,
        currentPath: String,
        allowedTypes: Set<FileType>,
        out: MutableList<ScannedFile>
    ) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            val childPath = "$currentPath/$name"
            if (child.isDirectory) {
                walk(child, childPath, allowedTypes, out)
            } else if (child.isFile) {
                val type = FileType.detect(name, child.type) ?: continue
                if (type !in allowedTypes) continue
                out.add(
                    ScannedFile(
                        uri = child.uri,
                        displayPath = childPath,
                        fileName = name,
                        fileType = type,
                        mimeType = child.type ?: "application/octet-stream",
                        fileSize = child.length(),
                        modifiedAt = child.lastModified()
                    )
                )
            }
        }
    }

    private fun formatTreeRootPath(treeUri: Uri, fallbackName: String): String {
        val docId = treeUri.lastPathSegment.orEmpty()
        return when {
            docId.startsWith("primary:") -> "/storage/emulated/0/${docId.removePrefix("primary:")}"
            docId.contains(':') -> "/storage/${docId.replace(':', '/')}"
            else -> "/storage/emulated/0/$fallbackName"
        }
    }
}
