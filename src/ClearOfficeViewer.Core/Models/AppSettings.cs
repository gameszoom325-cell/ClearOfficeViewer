namespace ClearOfficeViewer.Core.Models;

public enum BackdropMaterial
{
    DeepAcrylic = 0,
    Acrylic = 1,
    Mica = 2,
    CustomGlass = 3
}

public enum AppThemePreference
{
    System = 0,
    Light = 1,
    Dark = 2
}

public enum DefaultZoomBehavior
{
    FitWidth = 0,
    FitPage = 1,
    ActualSize = 2
}

public enum PdfPageLayoutMode
{
    Continuous = 0,
    SinglePage = 1,
    TwoPage = 2,
    TwoPageContinuous = 3
}

public enum DocumentOpeningBehavior
{
    NewTab = 0,
    ReplaceActiveTab = 1
}

public sealed class AppSettings
{
    public BackdropMaterial Backdrop { get; set; } = BackdropMaterial.DeepAcrylic;
    public AppThemePreference Theme { get; set; } = AppThemePreference.Light;
    public int BlurIntensityPercent { get; set; } = 68;
    public int TintStrengthPercent { get; set; } = 36;
    public bool BackgroundAdaptation { get; set; } = true;
    public DefaultZoomBehavior DefaultZoom { get; set; } = DefaultZoomBehavior.FitWidth;
    public PdfPageLayoutMode DefaultPageLayout { get; set; } = PdfPageLayoutMode.Continuous;
    public DocumentOpeningBehavior OpeningBehavior { get; set; } = DocumentOpeningBehavior.NewTab;
    public bool RememberLastOpenedDocument { get; set; } = true;
    public bool RememberLastViewedPage { get; set; } = true;
    public bool RestorePreviousSession { get; set; } = true;
    public string DefaultAuthorName { get; set; } = Environment.UserName;
    public bool ConfirmBeforeClosingUnsaved { get; set; } = true;
    public bool HardwareAcceleration { get; set; } = true;
    public int PageCacheLimitMb { get; set; } = 512;
    public int MaxRecentFiles { get; set; } = 30;
    public bool ShowStatusBar { get; set; } = true;
    public string LibraryViewMode { get; set; } = "Grid";
    public List<string> LibraryFolders { get; set; } = [];
    public List<string> LastOpenedDocuments { get; set; } = [];
    public List<RecentFileEntry> RecentFiles { get; set; } = [];
    public List<string> FavoritePaths { get; set; } = [];
}
