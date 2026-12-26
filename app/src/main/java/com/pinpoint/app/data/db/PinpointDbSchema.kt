package com.pinpoint.app.data.db

object PinpointDbSchema {
    const val DB_NAME = "pinpoint_index.db"
    const val DB_VERSION = 1

    const val TABLE_FILES = "indexed_files"
    const val TABLE_CHUNKS = "indexed_chunks"
    const val TABLE_VEC = "vec_chunks"

    const val SQL_CREATE_FILES = """
        CREATE TABLE IF NOT EXISTS $TABLE_FILES (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            file_path TEXT NOT NULL UNIQUE,
            file_uri TEXT NOT NULL,
            file_name TEXT NOT NULL,
            file_type TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            file_size INTEGER NOT NULL,
            modified_at INTEGER NOT NULL,
            indexed_at INTEGER NOT NULL
        );
    """

    const val SQL_CREATE_CHUNKS = """
        CREATE TABLE IF NOT EXISTS $TABLE_CHUNKS (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            file_id INTEGER NOT NULL,
            file_path TEXT NOT NULL,
            file_uri TEXT NOT NULL,
            file_name TEXT NOT NULL,
            file_type TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            file_size INTEGER NOT NULL,
            modified_at INTEGER NOT NULL,
            chunk_index INTEGER NOT NULL,
            start_ms INTEGER,
            end_ms INTEGER,
            page_number INTEGER,
            raw_text_preview TEXT,
            embedding BLOB NOT NULL,
            embedding_dim INTEGER NOT NULL,
            FOREIGN KEY (file_id) REFERENCES $TABLE_FILES(id) ON DELETE CASCADE
        );
    """

    const val SQL_CREATE_INDEXES = """
        CREATE INDEX IF NOT EXISTS idx_chunks_file_type ON $TABLE_CHUNKS(file_type);
        CREATE INDEX IF NOT EXISTS idx_chunks_file_id ON $TABLE_CHUNKS(file_id);
        CREATE INDEX IF NOT EXISTS idx_files_modified ON $TABLE_FILES(modified_at);
    """

    /**
     * Virtual table DDL used automatically when libsqlite_vec.so is bundled in jniLibs/<abi>/
     * or statically linked into a custom SQLCipher build.
     */
    fun sqlCreateVecTable(dim: Int): String = """
        CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_VEC USING vec0(
            chunk_id INTEGER PRIMARY KEY,
            file_type TEXT,
            embedding float[$dim] distance_metric=cosine
        );
    """
}
