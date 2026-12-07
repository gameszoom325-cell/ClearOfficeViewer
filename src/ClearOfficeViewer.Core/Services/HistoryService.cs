using System.IO;
using ClearOfficeViewer.Core.Models;
using Microsoft.Data.Sqlite;

namespace ClearOfficeViewer.Core.Services;

/// <summary>
/// Offline SQLite-backed persistent document history store.
/// Tracks every opened document without duplicating paths, including open counts and last viewed page/slide.
/// </summary>
public sealed class HistoryService
{
    private readonly string _dbPath;
    private readonly string _connectionString;
    private readonly object _sync = new();

    public string DatabasePath => _dbPath;

    public HistoryService(string? customDatabasePath = null)
    {
        if (!string.IsNullOrWhiteSpace(customDatabasePath))
        {
            _dbPath = customDatabasePath;
        }
        else
        {
            string localAppData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            _dbPath = Path.Combine(localAppData, "ClearOfficeViewer", "history.db");
        }

        string? dir = Path.GetDirectoryName(_dbPath);
        if (!string.IsNullOrEmpty(dir))
            Directory.CreateDirectory(dir);

        _connectionString = new SqliteConnectionStringBuilder
        {
            DataSource = _dbPath,
            Mode = SqliteOpenMode.ReadWriteCreate,
            Pooling = false
        }.ToString();

        EnsureSchema();
    }

    private void EnsureSchema()
    {
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = """
                CREATE TABLE IF NOT EXISTS DocumentHistory (
                    Id INTEGER PRIMARY KEY AUTOINCREMENT,
                    FilePath TEXT NOT NULL UNIQUE COLLATE NOCASE,
                    FileName TEXT NOT NULL,
                    FileKind TEXT NOT NULL,
                    FormatBadge TEXT NOT NULL,
                    FileSizeBytes INTEGER NOT NULL DEFAULT 0,
                    FirstOpenedUtc TEXT NOT NULL,
                    LastOpenedUtc TEXT NOT NULL,
                    OpenCount INTEGER NOT NULL DEFAULT 1,
                    LastPageOrSlide INTEGER NOT NULL DEFAULT 1,
                    TotalPagesOrSlides INTEGER NOT NULL DEFAULT 0,
                    IsPinned INTEGER NOT NULL DEFAULT 0
                );
                CREATE INDEX IF NOT EXISTS IX_DocumentHistory_LastOpened ON DocumentHistory(LastOpenedUtc DESC);
                """;
            cmd.ExecuteNonQuery();
        }
    }

    public HistoryEntry RecordOpened(
        string filePath,
        SupportedFileKind? kindOverride = null,
        long? sizeBytesOverride = null,
        int? totalPagesOrSlides = null,
        bool isPinned = false)
    {
        if (string.IsNullOrWhiteSpace(filePath))
            throw new ArgumentException("File path cannot be empty.", nameof(filePath));

        string normalized = Path.GetFullPath(filePath);
        string fileName = Path.GetFileName(normalized);
        var kind = kindOverride ?? FileFormatDetector.DetectFromFile(normalized);
        string badge = FileFormatDetector.GetShortBadge(kind);

        long size = sizeBytesOverride ?? 0;
        if (!sizeBytesOverride.HasValue)
        {
            try
            {
                if (File.Exists(normalized))
                    size = new FileInfo(normalized).Length;
            }
            catch
            {
                // Ignore stat failure.
            }
        }

        string nowIso = DateTimeOffset.UtcNow.ToString("O");
        int totalPages = totalPagesOrSlides ?? 0;

        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = """
                INSERT INTO DocumentHistory (
                    FilePath, FileName, FileKind, FormatBadge, FileSizeBytes,
                    FirstOpenedUtc, LastOpenedUtc, OpenCount, LastPageOrSlide, TotalPagesOrSlides, IsPinned
                ) VALUES (
                    $path, $name, $kind, $badge, $size,
                    $now, $now, 1, 1, $total, $pinned
                )
                ON CONFLICT(FilePath) DO UPDATE SET
                    FileName = excluded.FileName,
                    FileKind = excluded.FileKind,
                    FormatBadge = excluded.FormatBadge,
                    FileSizeBytes = excluded.FileSizeBytes,
                    LastOpenedUtc = excluded.LastOpenedUtc,
                    OpenCount = DocumentHistory.OpenCount + 1,
                    TotalPagesOrSlides = CASE WHEN excluded.TotalPagesOrSlides > 0 THEN excluded.TotalPagesOrSlides ELSE DocumentHistory.TotalPagesOrSlides END,
                    IsPinned = CASE WHEN excluded.IsPinned = 1 THEN 1 ELSE DocumentHistory.IsPinned END;
                """;
            cmd.Parameters.AddWithValue("$path", normalized);
            cmd.Parameters.AddWithValue("$name", fileName);
            cmd.Parameters.AddWithValue("$kind", kind.ToString());
            cmd.Parameters.AddWithValue("$badge", badge);
            cmd.Parameters.AddWithValue("$size", size);
            cmd.Parameters.AddWithValue("$now", nowIso);
            cmd.Parameters.AddWithValue("$total", totalPages);
            cmd.Parameters.AddWithValue("$pinned", isPinned ? 1 : 0);
            cmd.ExecuteNonQuery();

            return GetByPathInternal(conn, normalized)!;
        }
    }

    public void UpdateLastPosition(string filePath, int pageOrSlide, int totalPagesOrSlides = 0)
    {
        if (string.IsNullOrWhiteSpace(filePath)) return;
        string normalized = Path.GetFullPath(filePath);
        int safePage = Math.Max(1, pageOrSlide);

        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = """
                UPDATE DocumentHistory
                SET LastPageOrSlide = $page,
                    TotalPagesOrSlides = CASE WHEN $total > 0 THEN $total ELSE TotalPagesOrSlides END
                WHERE FilePath = $path;
                """;
            cmd.Parameters.AddWithValue("$page", safePage);
            cmd.Parameters.AddWithValue("$total", Math.Max(0, totalPagesOrSlides));
            cmd.Parameters.AddWithValue("$path", normalized);
            cmd.ExecuteNonQuery();
        }
    }

    public HistoryEntry? GetByPath(string filePath)
    {
        if (string.IsNullOrWhiteSpace(filePath)) return null;
        string normalized = Path.GetFullPath(filePath);
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            return GetByPathInternal(conn, normalized);
        }
    }

    public void SetPinned(string filePath, bool pinned)
    {
        if (string.IsNullOrWhiteSpace(filePath)) return;
        string normalized = Path.GetFullPath(filePath);
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = "UPDATE DocumentHistory SET IsPinned = $pinned WHERE FilePath = $path;";
            cmd.Parameters.AddWithValue("$pinned", pinned ? 1 : 0);
            cmd.Parameters.AddWithValue("$path", normalized);
            cmd.ExecuteNonQuery();
        }
    }

    public IReadOnlyList<HistoryEntry> Query(string? searchText = null, HistorySortBy sortBy = HistorySortBy.LastOpenedDesc, bool pinnedOnly = false)
    {
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();

            string orderClause = sortBy switch
            {
                HistorySortBy.NameAsc => "FileName COLLATE NOCASE ASC, LastOpenedUtc DESC",
                HistorySortBy.FileTypeAsc => "FormatBadge COLLATE NOCASE ASC, FileName COLLATE NOCASE ASC",
                HistorySortBy.OpenCountDesc => "OpenCount DESC, LastOpenedUtc DESC",
                HistorySortBy.FileSizeDesc => "FileSizeBytes DESC, LastOpenedUtc DESC",
                _ => "LastOpenedUtc DESC"
            };

            var conditions = new List<string>();
            if (pinnedOnly)
                conditions.Add("IsPinned = 1");
            if (!string.IsNullOrWhiteSpace(searchText))
                conditions.Add("(FileName LIKE $q OR FilePath LIKE $q OR FormatBadge LIKE $q)");

            string where = conditions.Count > 0 ? "WHERE " + string.Join(" AND ", conditions) : string.Empty;

            using var cmd = conn.CreateCommand();
            cmd.CommandText = $"""
                SELECT Id, FilePath, FileName, FileKind, FormatBadge, FileSizeBytes,
                       FirstOpenedUtc, LastOpenedUtc, OpenCount, LastPageOrSlide, TotalPagesOrSlides, IsPinned
                FROM DocumentHistory
                {where}
                ORDER BY {orderClause};
                """;
            if (!string.IsNullOrWhiteSpace(searchText))
                cmd.Parameters.AddWithValue("$q", $"%{searchText.Trim()}%");

            var list = new List<HistoryEntry>();
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
                list.Add(ReadRow(reader));
            return list;
        }
    }

    public bool RemoveEntry(string filePath)
    {
        if (string.IsNullOrWhiteSpace(filePath)) return false;
        string normalized = Path.GetFullPath(filePath);
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = "DELETE FROM DocumentHistory WHERE FilePath = $path;";
            cmd.Parameters.AddWithValue("$path", normalized);
            return cmd.ExecuteNonQuery() > 0;
        }
    }

    public void ClearAll()
    {
        lock (_sync)
        {
            using var conn = new SqliteConnection(_connectionString);
            conn.Open();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = "DELETE FROM DocumentHistory;";
            cmd.ExecuteNonQuery();
        }
    }

    private static HistoryEntry? GetByPathInternal(SqliteConnection conn, string normalizedPath)
    {
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            SELECT Id, FilePath, FileName, FileKind, FormatBadge, FileSizeBytes,
                   FirstOpenedUtc, LastOpenedUtc, OpenCount, LastPageOrSlide, TotalPagesOrSlides, IsPinned
            FROM DocumentHistory
            WHERE FilePath = $path
            LIMIT 1;
            """;
        cmd.Parameters.AddWithValue("$path", normalizedPath);
        using var reader = cmd.ExecuteReader();
        return reader.Read() ? ReadRow(reader) : null;
    }

    private static HistoryEntry ReadRow(SqliteDataReader r)
    {
        Enum.TryParse<SupportedFileKind>(r.GetString(3), ignoreCase: true, out var kind);
        DateTimeOffset.TryParse(r.GetString(6), out var firstUtc);
        DateTimeOffset.TryParse(r.GetString(7), out var lastUtc);
        return new HistoryEntry
        {
            Id = r.GetInt64(0),
            FilePath = r.GetString(1),
            FileName = r.GetString(2),
            FileKind = kind,
            FormatBadge = r.GetString(4),
            FileSizeBytes = r.GetInt64(5),
            FirstOpenedUtc = firstUtc,
            LastOpenedUtc = lastUtc,
            OpenCount = r.GetInt32(8),
            LastPageOrSlide = r.GetInt32(9),
            TotalPagesOrSlides = r.GetInt32(10),
            IsPinned = r.GetInt32(11) != 0
        };
    }
}
