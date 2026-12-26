package com.pinpoint.app.indexer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream

data class PdfPageImage(val pageNumber: Int, val tempFile: File)

class FileContentPreparer(private val context: Context) {

    fun cleanupTempCache() {
        File(context.cacheDir, "pdf_pages").deleteRecursively()
        File(context.cacheDir, "img_embed").deleteRecursively()
    }

    fun readPlainText(uri: Uri, maxBytes: Int = 512 * 1024): String {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArray(maxBytes)
            val read = stream.read(buf)
            if (read <= 0) return ""
            return String(buf, 0, read, Charsets.UTF_8)
        }
        return ""
    }

    fun extractPdfTextByPage(uri: Uri, maxPages: Int = 30): List<Pair<Int, String>> {
        val result = mutableListOf<Pair<Int, String>>()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            PDDocument.load(stream).use { doc ->
                val count = minOf(doc.numberOfPages, maxPages)
                val stripper = PDFTextStripper()
                for (page in 1..count) {
                    stripper.startPage = page
                    stripper.endPage = page
                    val text = stripper.getText(doc).trim()
                    if (text.isNotEmpty()) result.add(page to text)
                }
            }
        }
        return result
    }

    /**
     * Renders PDF pages to downscaled JPEG files so scanned documents, tickets, and IDs
     * are searchable via EmbeddingGemma 2's vision encoder.
     */
    fun renderPdfPagesToImages(uri: Uri, maxPages: Int = 10, maxEdgePx: Int = 1024): List<PdfPageImage> {
        val out = mutableListOf<PdfPageImage>()
        val cacheDir = File(context.cacheDir, "pdf_pages").apply { mkdirs() }
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return out
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = minOf(
                            maxEdgePx.toFloat() / page.width.coerceAtLeast(1),
                            maxEdgePx.toFloat() / page.height.coerceAtLeast(1),
                            2f
                        )
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val file = File(cacheDir, "page_${System.nanoTime()}_${i + 1}.jpg")
                        FileOutputStream(file).use { fos ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                        }
                        bmp.recycle()
                        out.add(PdfPageImage(pageNumber = i + 1, tempFile = file))
                    }
                }
            }
        }
        return out
    }

    /**
     * Copies and downscales a SAF image URI into a bounded temp JPEG so the vision encoder
     * receives a clean file path without exhausting heap memory.
     */
    fun prepareImageForEmbedding(uri: Uri, maxEdgePx: Int = 1024): File? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sample = 1
        val longest = maxOf(opts.outWidth, opts.outHeight)
        while (longest / sample > maxEdgePx) sample *= 2

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val cacheDir = File(context.cacheDir, "img_embed").apply { mkdirs() }
        val outFile = File(cacheDir, "img_${System.nanoTime()}.jpg")
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        bmp.recycle()
        return outFile
    }
}
