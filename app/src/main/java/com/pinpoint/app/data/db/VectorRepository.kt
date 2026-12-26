package com.pinpoint.app.data.db

import android.content.ContentValues
import android.content.Context
import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.data.model.IndexedChunk
import com.pinpoint.app.data.model.SearchResult
import com.pinpoint.app.data.model.StorageStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.PriorityQueue

class VectorRepository(
    private val context: Context,
    private val dbHelper: PinpointDatabaseHelper
) {
    /**
     * Returns modified_at timestamp if file is already indexed, or null if unseen.
     */
    suspend fun getIndexedModifiedAt(filePath: String): Long? = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT modified_at FROM ${PinpointDbSchema.TABLE_FILES} WHERE file_path = ? LIMIT 1",
            arrayOf(filePath)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }

    /**
     * Atomically replaces all chunks for a single file (incremental re-indexing).
     */
    suspend fun upsertFileChunks(chunks: List<IndexedChunk>) = withContext(Dispatchers.IO) {
        if (chunks.isEmpty()) return@withContext
        val first = chunks.first()
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            if (dbHelper.sqliteVecAvailable) {
                db.execSQL(
                    """
                    DELETE FROM ${PinpointDbSchema.TABLE_VEC}
                    WHERE chunk_id IN (
                        SELECT id FROM ${PinpointDbSchema.TABLE_CHUNKS} WHERE file_path = ?
                    )
                    """.trimIndent(),
                    arrayOf(first.filePath)
                )
            }
            db.delete(PinpointDbSchema.TABLE_FILES, "file_path = ?", arrayOf(first.filePath))

            val fileValues = ContentValues().apply {
                put("file_path", first.filePath)
                put("file_uri", first.fileUri)
                put("file_name", first.fileName)
                put("file_type", first.fileType.dbValue)
                put("mime_type", first.mimeType)
                put("file_size", first.fileSize)
                put("modified_at", first.modifiedAt)
                put("indexed_at", System.currentTimeMillis())
            }
            val fileId = db.insertOrThrow(PinpointDbSchema.TABLE_FILES, null, fileValues)

            for (chunk in chunks) {
                val blob = VectorMath.toLittleEndianBytes(chunk.embedding)
                val chunkValues = ContentValues().apply {
                    put("file_id", fileId)
                    put("file_path", chunk.filePath)
                    put("file_uri", chunk.fileUri)
                    put("file_name", chunk.fileName)
                    put("file_type", chunk.fileType.dbValue)
                    put("mime_type", chunk.mimeType)
                    put("file_size", chunk.fileSize)
                    put("modified_at", chunk.modifiedAt)
                    put("chunk_index", chunk.chunkIndex)
                    if (chunk.startMs != null) put("start_ms", chunk.startMs) else putNull("start_ms")
                    if (chunk.endMs != null) put("end_ms", chunk.endMs) else putNull("end_ms")
                    if (chunk.pageNumber != null) put("page_number", chunk.pageNumber) else putNull("page_number")
                    if (chunk.rawTextPreview != null) put("raw_text_preview", chunk.rawTextPreview) else putNull("raw_text_preview")
                    put("embedding", blob)
                    put("embedding_dim", chunk.embeddingDim)
                }
                val chunkId = db.insertOrThrow(PinpointDbSchema.TABLE_CHUNKS, null, chunkValues)

                if (dbHelper.sqliteVecAvailable) {
                    db.execSQL(
                        "INSERT INTO ${PinpointDbSchema.TABLE_VEC}(chunk_id, file_type, embedding) VALUES (?, ?, ?)",
                        arrayOf(chunkId, chunk.fileType.dbValue, blob)
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Removes files that were deleted from disk since the last scan.
     */
    suspend fun pruneMissingFiles(existingPaths: Set<String>) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val toDelete = mutableListOf<String>()
        db.rawQuery("SELECT file_path FROM ${PinpointDbSchema.TABLE_FILES}", null).use { c ->
            while (c.moveToNext()) {
                val path = c.getString(0)
                if (path !in existingPaths) toDelete.add(path)
            }
        }
        if (toDelete.isEmpty()) return@withContext
        db.beginTransaction()
        try {
            for (path in toDelete) {
                if (dbHelper.sqliteVecAvailable) {
                    db.execSQL(
                        """
                        DELETE FROM ${PinpointDbSchema.TABLE_VEC}
                        WHERE chunk_id IN (
                            SELECT id FROM ${PinpointDbSchema.TABLE_CHUNKS} WHERE file_path = ?
                        )
                        """.trimIndent(),
                        arrayOf(path)
                    )
                }
                db.delete(PinpointDbSchema.TABLE_FILES, "file_path = ?", arrayOf(path))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Hybrid search: strict SQLite metadata filtering on file_type + cosine similarity ranking.
     * Uses sqlite-vec vec0 KNN index when available, otherwise falls back to filtered Kotlin scan.
     * Deduplicates to the highest-scoring chunk per file (keeping its exact timestamp/page).
     */
    suspend fun search(
        queryVector: FloatArray,
        fileTypes: Set<FileType>,
        topK: Int = 20,
        minScore: Float = 0.15f
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val normalizedQuery = VectorMath.truncateAndNormalize(queryVector, queryVector.size)
        val heapLimit = topK * 3

        if (dbHelper.sqliteVecAvailable) {
            return@withContext searchWithSqliteVec(db, normalizedQuery, fileTypes, topK, heapLimit, minScore)
        }

        val whereClause = if (fileTypes.isEmpty()) {
            ""
        } else {
            val placeholders = fileTypes.joinToString(",") { "?" }
            "WHERE file_type IN ($placeholders)"
        }
        val args = fileTypes.map { it.dbValue }.toTypedArray()

        val sql = """
            SELECT id, file_path, file_uri, file_name, file_type, mime_type,
                   file_size, modified_at, chunk_index, start_ms, end_ms,
                   page_number, raw_text_preview, embedding
            FROM ${PinpointDbSchema.TABLE_CHUNKS}
            $whereClause
        """.trimIndent()

        // Min-heap keeping top (topK * 3) chunks before per-file dedup.
        val heap = PriorityQueue<SearchResult>(compareBy { it.score })

        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val blob = c.getBlob(13)
                val vec = VectorMath.fromLittleEndianBytes(blob)
                val score = VectorMath.dotProduct(normalizedQuery, vec)
                if (score < minScore) continue

                val item = SearchResult(
                    chunkId = c.getLong(0),
                    filePath = c.getString(1),
                    fileUri = c.getString(2),
                    fileName = c.getString(3),
                    fileType = FileType.fromDb(c.getString(4)),
                    mimeType = c.getString(5),
                    fileSize = c.getLong(6),
                    modifiedAt = c.getLong(7),
                    chunkIndex = c.getInt(8),
                    startMs = if (c.isNull(9)) null else c.getLong(9),
                    endMs = if (c.isNull(10)) null else c.getLong(10),
                    pageNumber = if (c.isNull(11)) null else c.getInt(11),
                    rawTextPreview = if (c.isNull(12)) null else c.getString(12),
                    score = score
                )
                if (heap.size < heapLimit) {
                    heap.add(item)
                } else if (score > heap.peek()!!.score) {
                    heap.poll()
                    heap.add(item)
                }
            }
        }

        dedupeTopPerFile(heap.sortedByDescending { it.score }, topK)
    }

    private fun searchWithSqliteVec(
        db: android.database.sqlite.SQLiteDatabase,
        normalizedQuery: FloatArray,
        fileTypes: Set<FileType>,
        topK: Int,
        heapLimit: Int,
        minScore: Float
    ): List<SearchResult> {
        // sqlite-vec accepts JSON float arrays cleanly through Android's String-typed rawQuery args.
        val queryJson = normalizedQuery.joinToString(prefix = "[", postfix = "]", separator = ",")
        val typeFilterSql = if (fileTypes.isEmpty()) {
            ""
        } else {
            val quoted = fileTypes.joinToString(",") { "'${it.dbValue}'" }
            "AND v.file_type IN ($quoted)"
        }
        val sql = """
            SELECT c.id, c.file_path, c.file_uri, c.file_name, c.file_type, c.mime_type,
                   c.file_size, c.modified_at, c.chunk_index, c.start_ms, c.end_ms,
                   c.page_number, c.raw_text_preview, (1.0 - v.distance) AS score
            FROM ${PinpointDbSchema.TABLE_VEC} v
            JOIN ${PinpointDbSchema.TABLE_CHUNKS} c ON c.id = v.chunk_id
            WHERE v.embedding MATCH vec_f32(?) AND k = $heapLimit $typeFilterSql
            ORDER BY v.distance ASC
        """.trimIndent()

        val raw = mutableListOf<SearchResult>()
        db.rawQuery(sql, arrayOf(queryJson)).use { c ->
            while (c.moveToNext()) {
                val score = c.getFloat(13)
                if (score < minScore) continue
                raw.add(
                    SearchResult(
                        chunkId = c.getLong(0),
                        filePath = c.getString(1),
                        fileUri = c.getString(2),
                        fileName = c.getString(3),
                        fileType = FileType.fromDb(c.getString(4)),
                        mimeType = c.getString(5),
                        fileSize = c.getLong(6),
                        modifiedAt = c.getLong(7),
                        chunkIndex = c.getInt(8),
                        startMs = if (c.isNull(9)) null else c.getLong(9),
                        endMs = if (c.isNull(10)) null else c.getLong(10),
                        pageNumber = if (c.isNull(11)) null else c.getInt(11),
                        rawTextPreview = if (c.isNull(12)) null else c.getString(12),
                        score = score
                    )
                )
            }
        }
        return dedupeTopPerFile(raw, topK)
    }

    private fun dedupeTopPerFile(sorted: List<SearchResult>, topK: Int): List<SearchResult> {
        val seenFiles = HashSet<String>()
        val deduped = ArrayList<SearchResult>(topK)
        for (res in sorted) {
            if (seenFiles.add(res.filePath)) {
                deduped.add(res)
                if (deduped.size >= topK) break
            }
        }
        return deduped
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            if (dbHelper.sqliteVecAvailable) {
                db.execSQL("DELETE FROM ${PinpointDbSchema.TABLE_VEC}")
            }
            db.delete(PinpointDbSchema.TABLE_CHUNKS, null, null)
            db.delete(PinpointDbSchema.TABLE_FILES, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun getStats(): StorageStats = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        val fileCount = db.rawQuery("SELECT COUNT(*) FROM ${PinpointDbSchema.TABLE_FILES}", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val chunkCount = db.rawQuery("SELECT COUNT(*) FROM ${PinpointDbSchema.TABLE_CHUNKS}", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val dbSize = context.getDatabasePath(PinpointDbSchema.DB_NAME)?.length() ?: 0L
        StorageStats(fileCount, chunkCount, dbSize)
    }
}
