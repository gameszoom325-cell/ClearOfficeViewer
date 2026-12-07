namespace ClearOfficeViewer.Core.Models;

public enum HistorySortBy
{
    LastOpenedDesc = 0,
    NameAsc = 1,
    FileTypeAsc = 2,
    OpenCountDesc = 3,
    FileSizeDesc = 4
}

public sealed class HistoryEntry
{
    public long Id { get; set; }
    public string FilePath { get; set; } = string.Empty;
    public string FileName { get; set; } = string.Empty;
    public SupportedFileKind FileKind { get; set; }
    public string FormatBadge { get; set; } = "FILE";
    public long FileSizeBytes { get; set; }
    public DateTimeOffset FirstOpenedUtc { get; set; }
    public DateTimeOffset LastOpenedUtc { get; set; }
    public int OpenCount { get; set; } = 1;
    public int LastPageOrSlide { get; set; } = 1;
    public int TotalPagesOrSlides { get; set; }
    public bool IsPinned { get; set; }

    public string TypeDisplayName => FileFormatDetector.GetDisplayTypeName(FileKind);

    public string FormattedSize
    {
        get
        {
            if (FileSizeBytes < 1024) return $"{FileSizeBytes} B";
            if (FileSizeBytes < 1024 * 1024) return $"{FileSizeBytes / 1024.0:F1} KB";
            return $"{FileSizeBytes / (1024.0 * 1024.0):F1} MB";
        }
    }

    public string FormattedLastOpened => FormatRelativeTime(LastOpenedUtc);
    public string FormattedLastOpenedExact => LastOpenedUtc.ToLocalTime().ToString("yyyy-MM-dd HH:mm:ss");
    public string LastPositionLabel => TotalPagesOrSlides > 0
        ? $"{LastPageOrSlide} / {TotalPagesOrSlides}"
        : (LastPageOrSlide > 0 ? $"Page {LastPageOrSlide}" : "—");

    private static string FormatRelativeTime(DateTimeOffset utc)
    {
        var local = utc.ToLocalTime();
        var today = DateTime.Now.Date;
        if (local.Date == today)
            return $"Today, {local:HH:mm}";
        if (local.Date == today.AddDays(-1))
            return $"Yesterday, {local:HH:mm}";
        return local.ToString("MMM d, yyyy");
    }
}
