using System.IO;

namespace ClearOfficeViewer.Core.Models;

public enum SupportedFileKind
{
    Unknown = 0,
    Pdf,
    WordLegacy,
    WordOpenXml,
    PowerPointLegacy,
    PowerPointOpenXml,
    SpreadsheetLegacy,
    SpreadsheetOpenXml,
    Csv,
    Xml,
    Image,
    Html
}

public static class FileFormatDetector
{
    public static readonly string[] SupportedImageExtensions =
    [
        ".png",
        ".jpg",
        ".jpeg",
        ".webp",
        ".bmp",
        ".gif"
    ];

    public static readonly string[] SupportedExtensions =
    [
        ".pdf",
        ".doc",
        ".docx",
        ".ppt",
        ".pptx",
        ".xls",
        ".xlsx",
        ".csv",
        ".xml",
        ".png",
        ".jpg",
        ".jpeg",
        ".webp",
        ".bmp",
        ".gif",
        ".html",
        ".htm"
    ];

    public const string OpenFileDialogFilter =
        "All Supported Files|*.pdf;*.doc;*.docx;*.ppt;*.pptx;*.xls;*.xlsx;*.csv;*.xml;*.png;*.jpg;*.jpeg;*.webp;*.bmp;*.gif;*.html;*.htm|" +
        "PDF Documents (*.pdf)|*.pdf|" +
        "Word Documents (*.docx;*.doc)|*.docx;*.doc|" +
        "PowerPoint Presentations (*.pptx;*.ppt)|*.pptx;*.ppt|" +
        "Spreadsheets (*.xlsx;*.xls;*.csv)|*.xlsx;*.xls;*.csv|" +
        "XML Documents (*.xml)|*.xml|" +
        "Images (*.png;*.jpg;*.jpeg;*.webp;*.bmp;*.gif)|*.png;*.jpg;*.jpeg;*.webp;*.bmp;*.gif|" +
        "Web Pages (*.html;*.htm)|*.html;*.htm|" +
        "All Files (*.*)|*.*";

    public static bool IsSupportedExtension(string? path)
    {
        if (string.IsNullOrWhiteSpace(path))
            return false;

        string ext = Path.GetExtension(path).ToLowerInvariant();
        return Array.Exists(SupportedExtensions, e => e == ext);
    }

    public static bool IsImageExtension(string? path)
    {
        if (string.IsNullOrWhiteSpace(path))
            return false;

        string ext = Path.GetExtension(path).ToLowerInvariant();
        return Array.Exists(SupportedImageExtensions, e => e == ext);
    }

    public static SupportedFileKind DetectByExtension(string? path)
    {
        if (string.IsNullOrWhiteSpace(path))
            return SupportedFileKind.Unknown;

        return Path.GetExtension(path).ToLowerInvariant() switch
        {
            ".pdf" => SupportedFileKind.Pdf,
            ".doc" => SupportedFileKind.WordLegacy,
            ".docx" => SupportedFileKind.WordOpenXml,
            ".ppt" => SupportedFileKind.PowerPointLegacy,
            ".pptx" => SupportedFileKind.PowerPointOpenXml,
            ".xls" => SupportedFileKind.SpreadsheetLegacy,
            ".xlsx" => SupportedFileKind.SpreadsheetOpenXml,
            ".csv" => SupportedFileKind.Csv,
            ".xml" => SupportedFileKind.Xml,
            ".png" or ".jpg" or ".jpeg" or ".webp" or ".bmp" or ".gif" => SupportedFileKind.Image,
            ".html" or ".htm" => SupportedFileKind.Html,
            _ => SupportedFileKind.Unknown
        };
    }

    public static SupportedFileKind DetectFromFile(string path)
    {
        var extKind = DetectByExtension(path);
        if (!File.Exists(path))
            return extKind;

        try
        {
            Span<byte> header = stackalloc byte[8];
            using var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            int read = fs.Read(header);
            if (read >= 5 && header[0] == (byte)'%' && header[1] == (byte)'P' && header[2] == (byte)'D' && header[3] == (byte)'F' && header[4] == (byte)'-')
            {
                return SupportedFileKind.Pdf;
            }
        }
        catch
        {
            // Fall back to extension classification if header read is locked or fails.
        }

        return extKind;
    }

    public static string GetDisplayTypeName(SupportedFileKind kind) => kind switch
    {
        SupportedFileKind.Pdf => "PDF Document",
        SupportedFileKind.WordLegacy => "Word 97-2003 Document",
        SupportedFileKind.WordOpenXml => "Word Document",
        SupportedFileKind.PowerPointLegacy => "PowerPoint 97-2003 Presentation",
        SupportedFileKind.PowerPointOpenXml => "PowerPoint Presentation",
        SupportedFileKind.SpreadsheetLegacy => "Excel 97-2003 Workbook",
        SupportedFileKind.SpreadsheetOpenXml => "Excel Workbook",
        SupportedFileKind.Csv => "CSV Spreadsheet",
        SupportedFileKind.Xml => "XML Document",
        SupportedFileKind.Image => "Image File",
        SupportedFileKind.Html => "HTML Web Document",
        _ => "Document"
    };

    public static string GetShortBadge(SupportedFileKind kind) => kind switch
    {
        SupportedFileKind.Pdf => "PDF",
        SupportedFileKind.WordLegacy => "DOC",
        SupportedFileKind.WordOpenXml => "DOCX",
        SupportedFileKind.PowerPointLegacy => "PPT",
        SupportedFileKind.PowerPointOpenXml => "PPTX",
        SupportedFileKind.SpreadsheetLegacy => "XLS",
        SupportedFileKind.SpreadsheetOpenXml => "XLSX",
        SupportedFileKind.Csv => "CSV",
        SupportedFileKind.Xml => "XML",
        SupportedFileKind.Image => "IMG",
        SupportedFileKind.Html => "HTML",
        _ => "FILE"
    };
}
