package com.pinpoint.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object FileOpener {

    fun openFile(context: Context, uriString: String, mimeType: String, startMs: Long? = null) {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            // Standard extra honored by VLC, MX Player, and custom media players for timestamp jumps.
            if (startMs != null && startMs > 0L) {
                putExtra("position", startMs)
                putExtra("from_start", false)
            }
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open with"))
        } catch (_: Exception) {
            Toast.makeText(context, "No app installed to open this file", Toast.LENGTH_SHORT).show()
        }
    }

    fun formatTimestamp(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }
}
