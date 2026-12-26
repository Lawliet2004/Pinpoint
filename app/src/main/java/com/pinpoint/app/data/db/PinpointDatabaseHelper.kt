package com.pinpoint.app.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local SQLite store using WAL mode and foreign keys.
 *
 * For Phase 1 immediate runnability, uses Android SQLite directly with float32 BLOB storage
 * and filtered cosine scan. In Phase 3, swap SQLiteOpenHelper for SQLCipher SupportFactory
 * backed by an Android Keystore key, and drop libsqlite_vec.so into jniLibs/arm64-v8a/ to
 * enable vec0 virtual table indexing without changing callers.
 */
class PinpointDatabaseHelper(
    context: Context,
    private val initialDim: Int = 256
) : SQLiteOpenHelper(context, PinpointDbSchema.DB_NAME, null, PinpointDbSchema.DB_VERSION) {

    @Volatile
    var sqliteVecAvailable: Boolean = false
        private set

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(PinpointDbSchema.SQL_CREATE_FILES)
        db.execSQL(PinpointDbSchema.SQL_CREATE_CHUNKS)
        PinpointDbSchema.SQL_CREATE_INDEXES
            .split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { db.execSQL(it) }

        if (sqliteVecAvailable) {
            db.execSQL(PinpointDbSchema.sqlCreateVecTable(initialDim))
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Handle schema migrations in future versions.
    }

    fun recreateVecTableIfAvailable(dim: Int) {
        if (!sqliteVecAvailable) return
        writableDatabase.apply {
            execSQL("DROP TABLE IF EXISTS ${PinpointDbSchema.TABLE_VEC}")
            execSQL(PinpointDbSchema.sqlCreateVecTable(dim))
        }
    }
}
