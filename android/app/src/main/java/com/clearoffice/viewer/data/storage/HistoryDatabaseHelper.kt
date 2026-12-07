package com.clearoffice.viewer.data.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.HistoryRecord

class HistoryDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_HISTORY (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                document_key TEXT NOT NULL UNIQUE,
                uri_string TEXT NOT NULL,
                local_path TEXT,
                display_name TEXT NOT NULL,
                extension TEXT NOT NULL,
                kind TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                last_opened_ms INTEGER NOT NULL,
                open_count INTEGER NOT NULL DEFAULT 1,
                last_page INTEGER NOT NULL DEFAULT 1,
                total_pages INTEGER NOT NULL DEFAULT 1,
                extra_summary TEXT NOT NULL DEFAULT '',
                pinned INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_history_last_opened ON $TABLE_HISTORY(last_opened_ms DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_HISTORY")
        onCreate(db)
    }

    @Synchronized
    fun recordDocumentOpen(
        documentKey: String,
        uriString: String,
        localPath: String?,
        displayName: String,
        extension: String,
        kind: DocumentKind,
        sizeBytes: Long,
        totalPagesOrSlides: Int = 1,
        extraSummary: String = ""
    ): HistoryRecord {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val existing = getByKeyInternal(db, documentKey)

        if (existing != null) {
            val values = ContentValues().apply {
                put("uri_string", uriString)
                if (!localPath.isNullOrBlank()) put("local_path", localPath)
                put("display_name", displayName)
                put("extension", extension)
                put("kind", kind.name)
                if (sizeBytes > 0) put("size_bytes", sizeBytes)
                put("last_opened_ms", now)
                put("open_count", existing.openCount + 1)
                if (totalPagesOrSlides > 0) put("total_pages", totalPagesOrSlides)
                if (extraSummary.isNotBlank()) put("extra_summary", extraSummary)
            }
            db.update(TABLE_HISTORY, values, "document_key = ?", arrayOf(documentKey))
            return getByKeyInternal(db, documentKey) ?: existing.copy(
                lastOpenedEpochMs = now,
                openCount = existing.openCount + 1
            )
        } else {
            val values = ContentValues().apply {
                put("document_key", documentKey)
                put("uri_string", uriString)
                put("local_path", localPath)
                put("display_name", displayName)
                put("extension", extension)
                put("kind", kind.name)
                put("size_bytes", sizeBytes.coerceAtLeast(0L))
                put("last_opened_ms", now)
                put("open_count", 1)
                put("last_page", 1)
                put("total_pages", totalPagesOrSlides.coerceAtLeast(1))
                put("extra_summary", extraSummary)
                put("pinned", 0)
            }
            val rowId = db.insert(TABLE_HISTORY, null, values)
            return HistoryRecord(
                id = rowId,
                documentKey = documentKey,
                uriString = uriString,
                localPath = localPath,
                displayName = displayName,
                extension = extension,
                kind = kind,
                sizeBytes = sizeBytes.coerceAtLeast(0L),
                lastOpenedEpochMs = now,
                openCount = 1,
                lastPageOrSlide = 1,
                totalPagesOrSlides = totalPagesOrSlides.coerceAtLeast(1),
                extraSummary = extraSummary,
                pinned = false
            )
        }
    }

    @Synchronized
    fun updateProgress(
        documentKey: String,
        lastPageOrSlide: Int,
        totalPagesOrSlides: Int,
        extraSummary: String = ""
    ) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("last_page", lastPageOrSlide.coerceAtLeast(1))
            if (totalPagesOrSlides > 0) put("total_pages", totalPagesOrSlides)
            if (extraSummary.isNotBlank()) put("extra_summary", extraSummary)
        }
        db.update(TABLE_HISTORY, values, "document_key = ?", arrayOf(documentKey))
    }

    @Synchronized
    fun updateDocumentLocation(
        documentKey: String,
        uriString: String,
        localPath: String?,
        sizeBytes: Long
    ) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("uri_string", uriString)
            if (!localPath.isNullOrBlank()) put("local_path", localPath)
            if (sizeBytes > 0) put("size_bytes", sizeBytes)
            put("last_opened_ms", System.currentTimeMillis())
        }
        db.update(TABLE_HISTORY, values, "document_key = ?", arrayOf(documentKey))
    }

    @Synchronized
    fun togglePin(documentKey: String) {
        val db = writableDatabase
        val current = getByKeyInternal(db, documentKey) ?: return
        val values = ContentValues().apply {
            put("pinned", if (current.pinned) 0 else 1)
        }
        db.update(TABLE_HISTORY, values, "document_key = ?", arrayOf(documentKey))
    }

    @Synchronized
    fun removeEntry(documentKey: String) {
        writableDatabase.delete(TABLE_HISTORY, "document_key = ?", arrayOf(documentKey))
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete(TABLE_HISTORY, null, null)
    }

    @Synchronized
    fun getAllEntries(): List<HistoryRecord> {
        val result = mutableListOf<HistoryRecord>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT * FROM $TABLE_HISTORY ORDER BY pinned DESC, last_opened_ms DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.toHistoryRecord())
            }
        }
        return result
    }

    @Synchronized
    fun getByKey(documentKey: String): HistoryRecord? {
        return getByKeyInternal(readableDatabase, documentKey)
    }

    private fun getByKeyInternal(db: SQLiteDatabase, documentKey: String): HistoryRecord? {
        db.rawQuery(
            "SELECT * FROM $TABLE_HISTORY WHERE document_key = ? LIMIT 1",
            arrayOf(documentKey)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toHistoryRecord() else null
        }
    }

    private fun Cursor.toHistoryRecord(): HistoryRecord {
        val kindStr = getString(getColumnIndexOrThrow("kind"))
        val kind = runCatching { DocumentKind.valueOf(kindStr) }.getOrDefault(DocumentKind.UNKNOWN)
        return HistoryRecord(
            id = getLong(getColumnIndexOrThrow("id")),
            documentKey = getString(getColumnIndexOrThrow("document_key")),
            uriString = getString(getColumnIndexOrThrow("uri_string")),
            localPath = getString(getColumnIndexOrThrow("local_path")),
            displayName = getString(getColumnIndexOrThrow("display_name")),
            extension = getString(getColumnIndexOrThrow("extension")),
            kind = kind,
            sizeBytes = getLong(getColumnIndexOrThrow("size_bytes")),
            lastOpenedEpochMs = getLong(getColumnIndexOrThrow("last_opened_ms")),
            openCount = getInt(getColumnIndexOrThrow("open_count")),
            lastPageOrSlide = getInt(getColumnIndexOrThrow("last_page")),
            totalPagesOrSlides = getInt(getColumnIndexOrThrow("total_pages")),
            extraSummary = getString(getColumnIndexOrThrow("extra_summary")) ?: "",
            pinned = getInt(getColumnIndexOrThrow("pinned")) == 1
        )
    }

    companion object {
        private const val DB_NAME = "clearoffice_history.db"
        private const val DB_VERSION = 1
        private const val TABLE_HISTORY = "document_history"
    }
}
