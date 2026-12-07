using System.Windows;

namespace ClearOfficeViewer.PdfEngine;

public sealed record PdfPageMetadata(
    int PageIndex,
    int PageNumber,
    double WidthDip,
    double HeightDip);

public sealed record PdfWordBox(
    string Text,
    double NormX,
    double NormY,
    double NormWidth,
    double NormHeight,
    double FontSizePt = 12.0,
    string FontName = "")
{
    public Rect ToPixelRect(double pageWidth, double pageHeight) =>
        new(NormX * pageWidth, NormY * pageHeight, NormWidth * pageWidth, NormHeight * pageHeight);
}

public sealed record PdfSearchMatch(
    int PageIndex,
    int PageNumber,
    IReadOnlyList<PdfWordBox> Boxes,
    string ContextSnippet);

public sealed record PdfSearchOptions(
    bool MatchCase = false,
    bool WholeWord = false);

public sealed record PdfOutlineItem(
    string Title,
    int PageIndex,
    int Level,
    IReadOnlyList<PdfOutlineItem> Children);

public sealed record PdfDocumentInfo(
    string PdfVersion,
    long FileSizeBytes,
    bool HasTextLayer,
    int ImagePageCount);

public enum PdfAnnotationKind
{
    Highlight = 0,
    Underline = 1,
    Strikethrough = 2,
    StickyNote = 3,
    Comment = 4,
    TextBox = 5,
    Freehand = 6,
    Rectangle = 7,
    Circle = 8,
    Arrow = 9
}

public sealed class PdfAnnotationModel
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N");
    public int PageIndex { get; set; }
    public PdfAnnotationKind Kind { get; set; }
    public string ColorHex { get; set; } = "#FDE047";
    public double Opacity { get; set; } = 0.85;
    public string Author { get; set; } = Environment.UserName;
    public DateTimeOffset ModifiedUtc { get; set; } = DateTimeOffset.UtcNow;
    public string Contents { get; set; } = string.Empty;
    public string QuotedText { get; set; } = string.Empty;
    public double FontSizePt { get; set; } = 12.0;
    public double StrokeWidthPt { get; set; } = 2.0;
    public bool IsFromFile { get; set; }
    public bool IsModified { get; set; }
    public List<Rect> NormalizedRects { get; set; } = [];
    public List<List<Point>> NormalizedInkPaths { get; set; } = [];

    public string KindDisplayName => Kind switch
    {
        PdfAnnotationKind.Highlight => "Highlight",
        PdfAnnotationKind.Underline => "Underline",
        PdfAnnotationKind.Strikethrough => "Strikethrough",
        PdfAnnotationKind.StickyNote => "Sticky Note",
        PdfAnnotationKind.Comment => "Comment",
        PdfAnnotationKind.TextBox => "Text Box",
        PdfAnnotationKind.Freehand => "Freehand",
        PdfAnnotationKind.Rectangle => "Rectangle",
        PdfAnnotationKind.Circle => "Circle",
        PdfAnnotationKind.Arrow => "Arrow",
        _ => "Annotation"
    };

    public string FormattedModified => ModifiedUtc.ToLocalTime().ToString("MMM d, HH:mm");

    public Rect GetBoundingRect()
    {
        if (NormalizedRects.Count > 0)
        {
            var r = NormalizedRects[0];
            for (int i = 1; i < NormalizedRects.Count; i++)
                r.Union(NormalizedRects[i]);
            return r;
        }
        if (NormalizedInkPaths.Count > 0)
        {
            double minX = 1, minY = 1, maxX = 0, maxY = 0;
            bool any = false;
            foreach (var path in NormalizedInkPaths)
            {
                foreach (var pt in path)
                {
                    any = true;
                    minX = Math.Min(minX, pt.X);
                    minY = Math.Min(minY, pt.Y);
                    maxX = Math.Max(maxX, pt.X);
                    maxY = Math.Max(maxY, pt.Y);
                }
            }
            if (any)
                return new Rect(minX, minY, Math.Max(0.01, maxX - minX), Math.Max(0.01, maxY - minY));
        }
        return new Rect(0.1, 0.1, 0.1, 0.05);
    }
}

public sealed class PdfTextEditModel
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N");
    public int PageIndex { get; set; }
    public Rect NormalizedBounds { get; set; }
    public string OriginalText { get; set; } = string.Empty;
    public string NewText { get; set; } = string.Empty;
    public string FontFamily { get; set; } = "Arial";
    public double FontSizePt { get; set; } = 12.0;
    public string ColorHex { get; set; } = "#191C1E";
    public string BackgroundHex { get; set; } = "#FFFFFF";
    public bool IsReplacement { get; set; }
    public string Author { get; set; } = Environment.UserName;
    public DateTimeOffset ModifiedUtc { get; set; } = DateTimeOffset.UtcNow;
}
