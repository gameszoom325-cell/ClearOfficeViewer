import Foundation
import SQLite3

/// Persistent offline SQLite history store (`clearoffice_history.db`) shared across iPhone, iPad, and macOS.
public final class HistoryStore: ObservableObject {
    @Published public private(set) var entries: [HistoryRecord] = []

    private let dbURL: URL
    private let queue = DispatchQueue(label: "com.clearoffice.viewer.history.sqlite")
    private var db: OpaquePointer?

    public init(databaseURL: URL? = nil) {
        if let provided = databaseURL {
            self.dbURL = provided
        } else {
            let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            let appDir = base.appendingPathComponent("ClearOfficeViewer", isDirectory: true)
            try? FileManager.default.createDirectory(at: appDir, withIntermediateDirectories: true)
            self.dbURL = appDir.appendingPathComponent("clearoffice_history.db")
        }

        queue.sync {
            openAndMigrate()
        }
        reload()
    }

    deinit {
        if let handle = db {
            sqlite3_close(handle)
        }
    }

    public func reload() {
        let loaded = queue.sync { fetchAllLocked() }
        DispatchQueue.main.async { [weak self] in
            self?.entries = loaded
        }
    }

    public func fetchSnapshotSync() -> [HistoryRecord] {
        queue.sync { fetchAllLocked() }
    }

    @discardableResult
    public func recordOpen(
        documentKey: String,
        filePath: String,
        displayName: String,
        fileExtension: String,
        kind: DocumentKind,
        sizeBytes: Int64,
        totalPagesOrSlides: Int = 1,
        extraSummary: String = "",
        bookmarkData: Data? = nil
    ) -> HistoryRecord? {
        let now = Date().timeIntervalSince1970
        let record = queue.sync { () -> HistoryRecord? in
            if let existing = fetchByKeyLocked(documentKey) {
                let sql = """
                UPDATE document_history
                SET file_path = ?, display_name = ?, extension = ?, kind = ?, size_bytes = ?,
                    last_opened_ms = ?, open_count = ?, total_pages = CASE WHEN ? > 0 THEN ? ELSE total_pages END,
                    extra_summary = CASE WHEN ? != '' THEN ? ELSE extra_summary END,
                    bookmark_data = COALESCE(?, bookmark_data)
                WHERE document_key = ?;
                """
                var stmt: OpaquePointer?
                if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                    bindText(stmt, index: 1, value: filePath)
                    bindText(stmt, index: 2, value: displayName)
                    bindText(stmt, index: 3, value: fileExtension)
                    bindText(stmt, index: 4, value: kind.rawValue)
                    sqlite3_bind_int64(stmt, 5, max(0, sizeBytes))
                    sqlite3_bind_double(stmt, 6, now)
                    sqlite3_bind_int(stmt, 7, Int32(existing.openCount + 1))
                    sqlite3_bind_int(stmt, 8, Int32(totalPagesOrSlides))
                    sqlite3_bind_int(stmt, 9, Int32(totalPagesOrSlides))
                    bindText(stmt, index: 10, value: extraSummary)
                    bindText(stmt, index: 11, value: extraSummary)
                    bindBlob(stmt, index: 12, data: bookmarkData)
                    bindText(stmt, index: 13, value: documentKey)
                    sqlite3_step(stmt)
                }
                sqlite3_finalize(stmt)
                return fetchByKeyLocked(documentKey)
            } else {
                let sql = """
                INSERT INTO document_history
                (document_key, file_path, display_name, extension, kind, size_bytes, last_opened_ms, open_count, last_page, total_pages, extra_summary, pinned, bookmark_data)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, 1, ?, ?, 0, ?);
                """
                var stmt: OpaquePointer?
                if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                    bindText(stmt, index: 1, value: documentKey)
                    bindText(stmt, index: 2, value: filePath)
                    bindText(stmt, index: 3, value: displayName)
                    bindText(stmt, index: 4, value: fileExtension)
                    bindText(stmt, index: 5, value: kind.rawValue)
                    sqlite3_bind_int64(stmt, 6, max(0, sizeBytes))
                    sqlite3_bind_double(stmt, 7, now)
                    sqlite3_bind_int(stmt, 8, Int32(max(1, totalPagesOrSlides)))
                    bindText(stmt, index: 9, value: extraSummary)
                    bindBlob(stmt, index: 10, data: bookmarkData)
                    sqlite3_step(stmt)
                }
                sqlite3_finalize(stmt)
                return fetchByKeyLocked(documentKey)
            }
        }
        reload()
        return record
    }

    public func updateProgress(documentKey: String, lastPageOrSlide: Int, totalPagesOrSlides: Int, extraSummary: String = "") {
        queue.sync {
            let sql = """
            UPDATE document_history
            SET last_page = ?,
                total_pages = CASE WHEN ? > 0 THEN ? ELSE total_pages END,
                extra_summary = CASE WHEN ? != '' THEN ? ELSE extra_summary END
            WHERE document_key = ?;
            """
            var stmt: OpaquePointer?
            if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                sqlite3_bind_int(stmt, 1, Int32(max(1, lastPageOrSlide)))
                sqlite3_bind_int(stmt, 2, Int32(totalPagesOrSlides))
                sqlite3_bind_int(stmt, 3, Int32(totalPagesOrSlides))
                bindText(stmt, index: 4, value: extraSummary)
                bindText(stmt, index: 5, value: extraSummary)
                bindText(stmt, index: 6, value: documentKey)
                sqlite3_step(stmt)
            }
            sqlite3_finalize(stmt)
        }
        reload()
    }

    public func togglePin(documentKey: String) {
        queue.sync {
            guard let existing = fetchByKeyLocked(documentKey) else { return }
            let sql = "UPDATE document_history SET pinned = ? WHERE document_key = ?;"
            var stmt: OpaquePointer?
            if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                sqlite3_bind_int(stmt, 1, existing.pinned ? 0 : 1)
                bindText(stmt, index: 2, value: documentKey)
                sqlite3_step(stmt)
            }
            sqlite3_finalize(stmt)
        }
        reload()
    }

    public func removeEntry(documentKey: String) {
        queue.sync {
            let sql = "DELETE FROM document_history WHERE document_key = ?;"
            var stmt: OpaquePointer?
            if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
                bindText(stmt, index: 1, value: documentKey)
                sqlite3_step(stmt)
            }
            sqlite3_finalize(stmt)
        }
        reload()
    }

    public func clearAll() {
        queue.sync {
            sqlite3_exec(db, "DELETE FROM document_history;", nil, nil, nil)
        }
        reload()
    }

    public func record(for key: String) -> HistoryRecord? {
        queue.sync { fetchByKeyLocked(key) }
    }

    private func openAndMigrate() {
        let dir = dbURL.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        if sqlite3_open(dbURL.path, &db) != SQLITE_OK {
            return
        }
        let createSql = """
        CREATE TABLE IF NOT EXISTS document_history (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            document_key TEXT NOT NULL UNIQUE,
            file_path TEXT NOT NULL,
            display_name TEXT NOT NULL,
            extension TEXT NOT NULL,
            kind TEXT NOT NULL,
            size_bytes INTEGER NOT NULL DEFAULT 0,
            last_opened_ms REAL NOT NULL,
            open_count INTEGER NOT NULL DEFAULT 1,
            last_page INTEGER NOT NULL DEFAULT 1,
            total_pages INTEGER NOT NULL DEFAULT 1,
            extra_summary TEXT NOT NULL DEFAULT '',
            pinned INTEGER NOT NULL DEFAULT 0,
            bookmark_data BLOB
        );
        CREATE INDEX IF NOT EXISTS idx_history_opened ON document_history(last_opened_ms DESC);
        """
        sqlite3_exec(db, createSql, nil, nil, nil)
    }

    private func fetchAllLocked() -> [HistoryRecord] {
        var list: [HistoryRecord] = []
        let sql = "SELECT id, document_key, file_path, display_name, extension, kind, size_bytes, last_opened_ms, open_count, last_page, total_pages, extra_summary, pinned, bookmark_data FROM document_history ORDER BY pinned DESC, last_opened_ms DESC;"
        var stmt: OpaquePointer?
        if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
            while sqlite3_step(stmt) == SQLITE_ROW {
                if let rec = parseRow(stmt) {
                    list.append(rec)
                }
            }
        }
        sqlite3_finalize(stmt)
        return list
    }

    private func fetchByKeyLocked(_ key: String) -> HistoryRecord? {
        let sql = "SELECT id, document_key, file_path, display_name, extension, kind, size_bytes, last_opened_ms, open_count, last_page, total_pages, extra_summary, pinned, bookmark_data FROM document_history WHERE document_key = ? LIMIT 1;"
        var stmt: OpaquePointer?
        var out: HistoryRecord?
        if sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK {
            bindText(stmt, index: 1, value: key)
            if sqlite3_step(stmt) == SQLITE_ROW {
                out = parseRow(stmt)
            }
        }
        sqlite3_finalize(stmt)
        return out
    }

    private func parseRow(_ stmt: OpaquePointer?) -> HistoryRecord? {
        guard let stmt else { return nil }
        let rowId = sqlite3_column_int64(stmt, 0)
        let key = columnString(stmt, 1)
        let path = columnString(stmt, 2)
        let name = columnString(stmt, 3)
        let ext = columnString(stmt, 4)
        let kindStr = columnString(stmt, 5)
        let kind = DocumentKind(rawValue: kindStr) ?? DocumentKind.detect(fileName: name)
        let sizeBytes = sqlite3_column_int64(stmt, 6)
        let ts = sqlite3_column_double(stmt, 7)
        let openCount = Int(sqlite3_column_int(stmt, 8))
        let lastPage = Int(sqlite3_column_int(stmt, 9))
        let totalPages = Int(sqlite3_column_int(stmt, 10))
        let extra = columnString(stmt, 11)
        let pinned = sqlite3_column_int(stmt, 12) == 1
        var bookmark: Data?
        if let blobPtr = sqlite3_column_blob(stmt, 13) {
            let blobLen = Int(sqlite3_column_bytes(stmt, 13))
            if blobLen > 0 {
                bookmark = Data(bytes: blobPtr, count: blobLen)
            }
        }
        return HistoryRecord(
            rowId: rowId,
            documentKey: key,
            filePath: path,
            displayName: name,
            fileExtension: ext,
            kind: kind,
            sizeBytes: sizeBytes,
            lastOpenedTimestamp: ts,
            openCount: openCount,
            lastPageOrSlide: lastPage,
            totalPagesOrSlides: totalPages,
            extraSummary: extra,
            pinned: pinned,
            bookmarkData: bookmark
        )
    }

    private func columnString(_ stmt: OpaquePointer?, _ idx: Int32) -> String {
        guard let cStr = sqlite3_column_text(stmt, idx) else { return "" }
        return String(cString: cStr)
    }

    private func bindText(_ stmt: OpaquePointer?, index: Int32, value: String) {
        sqlite3_bind_text(stmt, index, value, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self))
    }

    private func bindBlob(_ stmt: OpaquePointer?, index: Int32, data: Data?) {
        if let data, !data.isEmpty {
            _ = data.withUnsafeBytes { bytes in
                sqlite3_bind_blob(stmt, index, bytes.baseAddress, Int32(data.count), unsafeBitCast(-1, to: sqlite3_destructor_type.self))
            }
        } else {
            sqlite3_bind_null(stmt, index)
        }
    }
}
