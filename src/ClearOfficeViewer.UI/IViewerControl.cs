using ClearOfficeViewer.Core.Models;

namespace ClearOfficeViewer.UI;

public sealed record ViewerSearchResult(
    int Index,
    int PageNumber,
    string Snippet,
    string HeaderLabel);

public sealed record ViewerDocumentInfo(
    string FormatLabel,
    string DimensionsText,
    string VersionOrDetails,
    long FileSizeBytes,
    int TotalPagesOrSlides,
    bool IsScannedOrImageOnly = false);

public interface IViewerControl : IDisposable
{
    event EventHandler? StatusChanged;

    string StatusPrimaryText { get; }
    double ZoomPercent { get; }
    int CurrentPageNumber { get; }
    int TotalPagesOrSlides { get; }

    bool SupportsFind { get; }
    bool SupportsPrint { get; }
    bool SupportsPresentation { get; }
    bool SupportsSave { get; }
    bool SupportsRotate { get; }
    bool SupportsPageLayout { get; }
    bool SupportsAnnotations { get; }
    bool HasUnsavedChanges { get; }
    int UnsavedChangeCount { get; }

    PdfPageLayoutMode PageLayout { get; set; }

    void ZoomIn();
    void ZoomOut();
    void FitWidth();
    void FitPage();
    void SetZoomPercent(double percent);
    void ShowFind();
    void Print();
    void StartPresentation();

    void FirstPage();
    void PreviousPage();
    void NextPage();
    void LastPage();
    void GoToPage(int pageNumber);
    void RotateClockwise();

    Task SaveAsync(string? outputPath = null, CancellationToken ct = default);
    ViewerDocumentInfo GetDocumentInfo();

    IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord);
    int ActiveSearchIndex { get; }
    void NavigateSearchMatch(int delta);
    void JumpToSearchMatch(int index);
    void ClearSearch();
}
