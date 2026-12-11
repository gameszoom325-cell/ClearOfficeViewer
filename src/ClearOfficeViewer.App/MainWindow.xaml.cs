using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using ClearOfficeViewer.PdfEngine;
using ClearOfficeViewer.UI;
using ClearOfficeViewer.UI.Controls;
using ClearOfficeViewer.UI.Interop;
using Microsoft.Win32;

namespace ClearOfficeViewer.App;

public partial class MainWindow : Window
{
    private const int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private const int DWMWA_CAPTION_COLOR = 35;

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

    private readonly SettingsService _settings;
    private readonly HistoryService _history;
    private readonly string? _initialFile;
    private readonly List<OpenDocumentTab> _tabs = [];
    private int _activeTabIndex = -1;
    private CancellationTokenSource? _openFileCts;
    private CancellationTokenSource? _thumbCts;

    private string _activeSection = "Reader";
    private string _activeReaderSideTab = "Thumbs";
    private string _activeLibrarySource = "Recent";
    private bool _isLeftSidebarVisible = true;
    private bool _isPropertiesVisible;
    private bool _isAnnotateBarVisible;
    private bool _isLibraryGridMode = true;
    private bool _initializingControls = true;
    private bool _syncingProperties;

    private PdfToolMode _currentPdfTool = PdfToolMode.Select;
    private string _currentAnnoColor = "#FDE047";

    public MainWindow(SettingsService settings, HistoryService history, string? initialFile = null)
    {
        _settings = settings;
        _history = history;
        _initialFile = initialFile;

        InitializeComponent();

        SourceInitialized += MainWindow_SourceInitialized;
        Loaded += MainWindow_Loaded;
    }

    private OpenDocumentTab? ActiveTab =>
        _activeTabIndex >= 0 && _activeTabIndex < _tabs.Count ? _tabs[_activeTabIndex] : null;

    private IViewerControl? ActiveViewer => ActiveTab?.Viewer;

    private void MainWindow_SourceInitialized(object? sender, EventArgs e)
    {
        ApplyNativeTitleBarTheme();
        ApplyHardwareAccelerationSetting();
    }

    private async void MainWindow_Loaded(object sender, RoutedEventArgs e)
    {
        SyncSettingsControls();
        _isLibraryGridMode = !string.Equals(_settings.Current.LibraryViewMode, "List", StringComparison.OrdinalIgnoreCase);
        _initializingControls = false;

        UpdateAssociationStatusUi();
        UpdateStatusBarVisibility();
        UpdateLibraryViewToggleStyles();
        UpdateAnnotationToolStyles();
        UpdateReaderSideTabStyles();
        ApplyLeftSidebarVisibility();
        ApplyPropertiesPanelVisibility();

        RefreshLibraryView();
        RefreshHistoryView();
        RefreshRecentSubMenu();

        if (!string.IsNullOrEmpty(_initialFile))
        {
            await OpenFileAsync(_initialFile);
        }
        else if (_settings.Current.RememberLastOpenedDocument && _settings.Current.LastOpenedDocuments.Count > 0)
        {
            var existingPaths = _settings.Current.LastOpenedDocuments.Where(File.Exists).Distinct(StringComparer.OrdinalIgnoreCase).Take(5).ToList();
            if (existingPaths.Count > 0)
            {
                foreach (string p in existingPaths)
                    await OpenFileAsync(p, switchToReader: true, forceNewTab: true);
            }
            else
            {
                SwitchSection("Library");
            }
        }
        else
        {
            SwitchSection("Library");
        }
    }

    private void ApplyNativeTitleBarTheme()
    {
        IntPtr hwnd = new WindowInteropHelper(this).Handle;
        if (hwnd == IntPtr.Zero) return;

        bool isDark = TransparencyEngine.ResolveIsDark(_settings.Current.Theme);
        int darkVal = isDark ? 1 : 0;
        _ = DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, ref darkVal, sizeof(int));

        // COLORREF is 0x00BBGGRR: Light #F3F4F6 -> 0x00F6F4F3, Dark #202124 -> 0x00242120
        int captionColor = isDark ? 0x00242120 : 0x00F6F4F3;
        _ = DwmSetWindowAttribute(hwnd, DWMWA_CAPTION_COLOR, ref captionColor, sizeof(int));
    }

    private void ApplyHardwareAccelerationSetting()
    {
        RenderOptions.ProcessRenderMode = _settings.Current.HardwareAcceleration
            ? RenderMode.Default
            : RenderMode.SoftwareOnly;
    }

    #region Document Opening & Multi-Tab Management

    public async Task OpenFileAsync(string filePath, bool switchToReader = true, bool forceNewTab = false)
    {
        if (string.IsNullOrWhiteSpace(filePath) || !File.Exists(filePath))
        {
            MessageBox.Show($"File does not exist:\n{filePath}", "ClearOffice Viewer", MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        string fullPath = Path.GetFullPath(filePath);

        // If already open in a tab, activate it
        int existingIdx = _tabs.FindIndex(t => string.Equals(t.FilePath, fullPath, StringComparison.OrdinalIgnoreCase));
        if (existingIdx >= 0)
        {
            SwitchToTab(existingIdx);
            if (switchToReader) SwitchSection("Reader");
            return;
        }

        var kind = FileFormatDetector.DetectFromFile(fullPath);
        if (kind == SupportedFileKind.Unknown)
        {
            MessageBox.Show(
                $"Unsupported file format: {Path.GetExtension(fullPath)}\n\nSupported formats: PDF, DOC, DOCX, PPT, PPTX, XLS, XLSX, CSV, XML, PNG, JPG, WEBP, BMP, GIF, HTML.",
                "Unsupported Format",
                MessageBoxButton.OK,
                MessageBoxImage.Information);
            return;
        }

        if (!forceNewTab && _settings.Current.OpeningBehavior == DocumentOpeningBehavior.ReplaceActiveTab && ActiveTab != null)
        {
            if (!await ConfirmSaveTabIfDirtyAsync(ActiveTab))
                return;
            CloseTabInternal(_activeTabIndex, switchSectionIfEmpty: false);
        }

        _openFileCts?.Cancel();
        _openFileCts?.Dispose();
        _openFileCts = new CancellationTokenSource();
        var ct = _openFileCts.Token;

        if (switchToReader) SwitchSection("Reader");
        ReaderEmptyState.Visibility = Visibility.Collapsed;
        LoadingMessageText.Text = $"Opening {Path.GetFileName(fullPath)}...";
        LoadingOverlay.Visibility = Visibility.Visible;

        IViewerControl? pendingViewer = null;
        try
        {
            var historyEntry = _history.GetByPath(fullPath);
            int resumePage = _settings.Current.RememberLastViewedPage && historyEntry is { LastPageOrSlide: > 1 }
                ? historyEntry.LastPageOrSlide
                : 1;

            switch (kind)
            {
                case SupportedFileKind.Pdf:
                {
                    var pdfCtrl = new PdfViewerControl
                    {
                        AuthorName = string.IsNullOrWhiteSpace(_settings.Current.DefaultAuthorName)
                            ? Environment.UserName
                            : _settings.Current.DefaultAuthorName,
                        ActiveTool = _currentPdfTool,
                        ActiveColorHex = _currentAnnoColor
                    };
                    pendingViewer = pdfCtrl;
                    await pdfCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct, _settings.Current.DefaultPageLayout, resumePage);
                    break;
                }
                case SupportedFileKind.WordLegacy:
                case SupportedFileKind.WordOpenXml:
                {
                    var docCtrl = new DocumentViewerControl();
                    pendingViewer = docCtrl;
                    await docCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct);
                    if (resumePage > 1) docCtrl.GoToPage(resumePage);
                    break;
                }
                case SupportedFileKind.PowerPointLegacy:
                case SupportedFileKind.PowerPointOpenXml:
                {
                    var pptCtrl = new PresentationViewerControl();
                    pendingViewer = pptCtrl;
                    await pptCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct);
                    if (resumePage > 1) pptCtrl.GoToPage(resumePage);
                    break;
                }
                case SupportedFileKind.SpreadsheetLegacy:
                case SupportedFileKind.SpreadsheetOpenXml:
                case SupportedFileKind.Csv:
                {
                    var sheetCtrl = new SpreadsheetViewerControl();
                    pendingViewer = sheetCtrl;
                    await sheetCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct);
                    if (resumePage > 1) sheetCtrl.GoToPage(resumePage);
                    break;
                }
                case SupportedFileKind.Xml:
                {
                    var xmlCtrl = new XmlViewerControl();
                    pendingViewer = xmlCtrl;
                    await xmlCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct);
                    break;
                }
                case SupportedFileKind.Image:
                {
                    var imgCtrl = new ImageViewerControl();
                    pendingViewer = imgCtrl;
                    await imgCtrl.LoadAsync(fullPath, _settings.Current.DefaultZoom, ct);
                    break;
                }
                case SupportedFileKind.Html:
                {
                    var htmlCtrl = new HtmlViewerControl();
                    pendingViewer = htmlCtrl;
                    ViewerHost.Content = htmlCtrl;
                    ViewerHost.Visibility = Visibility.Visible;
                    await htmlCtrl.LoadAsync(fullPath, ct);
                    break;
                }
                default:
                    throw new NotSupportedException($"Format '{kind}' is not supported.");
            }

            if (ct.IsCancellationRequested)
            {
                pendingViewer?.Dispose();
                return;
            }

            var tab = new OpenDocumentTab(fullPath, kind, pendingViewer);
            AttachViewerEvents(tab);
            _tabs.Add(tab);
            SwitchToTab(_tabs.Count - 1);

            long fileSize = 0;
            try { fileSize = new FileInfo(fullPath).Length; } catch { }
            bool isPinned = _settings.IsFavorite(fullPath);
            _history.RecordOpened(fullPath, kind, fileSize, pendingViewer.TotalPagesOrSlides, isPinned);
            if (resumePage > 1)
                _history.UpdateLastPosition(fullPath, pendingViewer.CurrentPageNumber, pendingViewer.TotalPagesOrSlides);

            _settings.RecordFileOpened(fullPath);
            SaveLastOpenedDocumentsList();

            RefreshLibraryView();
            RefreshHistoryView();
            RefreshRecentSubMenu();

            AppLogger.Instance.Info(nameof(MainWindow), $"Opened '{fullPath}' ({kind}).");
        }
        catch (OperationCanceledException)
        {
            pendingViewer?.Dispose();
            if (_tabs.Count == 0)
                ReaderEmptyState.Visibility = Visibility.Visible;
        }
        catch (Exception ex)
        {
            pendingViewer?.Dispose();
            if (_tabs.Count == 0)
                ReaderEmptyState.Visibility = Visibility.Visible;
            AppLogger.Instance.Error(nameof(MainWindow), $"Failed to open '{fullPath}'.", ex);
            MessageBox.Show(
                $"Unable to open '{Path.GetFileName(fullPath)}'.\n\n{ex.Message}",
                "Open File Error",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
        }
        finally
        {
            LoadingOverlay.Visibility = Visibility.Collapsed;
        }
    }

    private void AttachViewerEvents(OpenDocumentTab tab)
    {
        tab.Viewer.StatusChanged += (_, _) =>
        {
            if (ReferenceEquals(tab, ActiveTab))
            {
                _history.UpdateLastPosition(tab.FilePath, tab.Viewer.CurrentPageNumber, tab.Viewer.TotalPagesOrSlides);
                UpdateReaderChromeState();
                RebuildDocumentTabsBar();
            }
        };

        if (tab.Viewer is PdfViewerControl pdfCtrl)
        {
            pdfCtrl.AnnotationsChanged += (_, _) =>
            {
                if (ReferenceEquals(tab, ActiveTab))
                {
                    RefreshAnnotationsSidebar();
                    UpdateReaderChromeState();
                    RebuildDocumentTabsBar();
                }
            };
            pdfCtrl.SelectionChanged += (_, _) =>
            {
                if (ReferenceEquals(tab, ActiveTab))
                {
                    RefreshPropertiesSelection();
                    if (pdfCtrl.SelectedAnnotation != null || pdfCtrl.SelectedTextEdit != null)
                    {
                        _isPropertiesVisible = true;
                        ApplyPropertiesPanelVisibility();
                    }
                }
            };
            pdfCtrl.FindRequested += (_, _) =>
            {
                if (ReferenceEquals(tab, ActiveTab))
                    ActivateSearchSidebar();
            };
        }
        else if (tab.Viewer is DocumentViewerControl docCtrl)
        {
            docCtrl.FindRequested += (_, _) =>
            {
                if (ReferenceEquals(tab, ActiveTab))
                    ActivateSearchSidebar();
            };
        }
        else if (tab.Viewer is ImageViewerControl imgCtrl)
        {
            imgCtrl.ActiveImageFileChanged += (_, newPath) =>
            {
                tab.FilePath = newPath;
                if (ReferenceEquals(tab, ActiveTab))
                {
                    _history.RecordOpened(newPath, SupportedFileKind.Image, totalPagesOrSlides: imgCtrl.TotalPagesOrSlides);
                    _settings.RecordFileOpened(newPath);
                    UpdateReaderChromeState();
                    RebuildDocumentTabsBar();
                    RefreshHistoryView();
                    RefreshLibraryView();
                }
            };
        }
    }

    private void SwitchToTab(int index)
    {
        if (index < 0 || index >= _tabs.Count)
        {
            _activeTabIndex = -1;
            ViewerHost.Content = null;
            ViewerHost.Visibility = Visibility.Collapsed;
            ReaderEmptyState.Visibility = Visibility.Visible;
            RebuildDocumentTabsBar();
            UpdateReaderChromeState();
            return;
        }

        _activeTabIndex = index;
        var tab = _tabs[index];
        ViewerHost.Content = (UIElement)tab.Viewer;
        ViewerHost.Visibility = Visibility.Visible;
        ReaderEmptyState.Visibility = Visibility.Collapsed;

        RebuildDocumentTabsBar();
        UpdateReaderChromeState();
        RefreshReaderSidebarsForActiveTab();
        RefreshPropertiesSelection();
    }

    private void RebuildDocumentTabsBar()
    {
        DocumentTabsPanel.Children.Clear();
        if (_tabs.Count == 0 || _activeSection != "Reader")
        {
            DocumentTabsBar.Visibility = Visibility.Collapsed;
            return;
        }

        DocumentTabsBar.Visibility = Visibility.Visible;
        for (int i = 0; i < _tabs.Count; i++)
        {
            int idx = i;
            var tab = _tabs[i];
            bool active = i == _activeTabIndex;

            var row = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            var badgeBorder = new Border
            {
                CornerRadius = new CornerRadius(2),
                Padding = new Thickness(4, 1, 4, 1),
                Margin = new Thickness(0, 0, 6, 0),
                Background = active ? (Brush)FindResource("PrimaryBrush") : (Brush)FindResource("BorderBrush"),
                Child = new TextBlock
                {
                    Text = FileFormatDetector.GetShortBadge(tab.Kind),
                    FontSize = 9.5,
                    FontWeight = FontWeights.Bold,
                    Foreground = active ? (Brush)FindResource("OnPrimaryBrush") : (Brush)FindResource("OnSurfaceBrush")
                }
            };
            row.Children.Add(badgeBorder);

            string dirtyStar = tab.Viewer.HasUnsavedChanges ? " *" : string.Empty;
            var titleTb = new TextBlock
            {
                Text = Path.GetFileName(tab.FilePath) + dirtyStar,
                FontSize = 11.5,
                FontWeight = active ? FontWeights.SemiBold : FontWeights.Normal,
                MaxWidth = 175,
                TextTrimming = TextTrimming.CharacterEllipsis,
                VerticalAlignment = VerticalAlignment.Center,
                Margin = new Thickness(0, 0, 6, 0)
            };
            row.Children.Add(titleTb);

            var closeBtn = new Button
            {
                Content = "×",
                Width = 16,
                Height = 16,
                Padding = new Thickness(0),
                FontSize = 12,
                Background = Brushes.Transparent,
                BorderThickness = new Thickness(0),
                Cursor = Cursors.Hand,
                ToolTip = "Close Tab (Ctrl+W)"
            };
            closeBtn.Click += async (_, e) =>
            {
                e.Handled = true;
                await CloseTabAsync(idx);
            };
            row.Children.Add(closeBtn);

            var tabBorder = new Border
            {
                Height = 25,
                Padding = new Thickness(8, 0, 4, 0),
                Margin = new Thickness(0, 4, 4, 0),
                CornerRadius = new CornerRadius(3, 3, 0, 0),
                BorderThickness = new Thickness(1, 1, 1, 0),
                Cursor = Cursors.Hand,
                ToolTip = tab.FilePath,
                Child = row
            };
            tabBorder.SetResourceReference(BackgroundProperty, active ? "ToolbarBrush" : "AppBgBrush");
            tabBorder.SetResourceReference(BorderBrushProperty, active ? "BorderBrush" : "BorderBrush");
            tabBorder.MouseLeftButtonUp += (_, _) => SwitchToTab(idx);
            DocumentTabsPanel.Children.Add(tabBorder);
        }
    }

    private async Task CloseTabAsync(int index)
    {
        if (index < 0 || index >= _tabs.Count) return;
        var tab = _tabs[index];
        if (!await ConfirmSaveTabIfDirtyAsync(tab))
            return;

        CloseTabInternal(index, switchSectionIfEmpty: true);
    }

    private void CloseTabInternal(int index, bool switchSectionIfEmpty)
    {
        if (index < 0 || index >= _tabs.Count) return;
        var tab = _tabs[index];
        _history.UpdateLastPosition(tab.FilePath, tab.Viewer.CurrentPageNumber, tab.Viewer.TotalPagesOrSlides);
        tab.Viewer.Dispose();
        _tabs.RemoveAt(index);

        SaveLastOpenedDocumentsList();

        if (_tabs.Count == 0)
        {
            SwitchToTab(-1);
            if (switchSectionIfEmpty)
                SwitchSection("Library");
        }
        else
        {
            int nextIdx = Math.Clamp(index >= _tabs.Count ? _tabs.Count - 1 : index, 0, _tabs.Count - 1);
            SwitchToTab(nextIdx);
        }
    }

    private async Task<bool> ConfirmSaveTabIfDirtyAsync(OpenDocumentTab tab)
    {
        if (!_settings.Current.ConfirmBeforeClosingUnsaved || !tab.Viewer.HasUnsavedChanges)
            return true;

        var res = MessageBox.Show(
            $"Save changes to '{Path.GetFileName(tab.FilePath)}' before closing?",
            "Unsaved Changes",
            MessageBoxButton.YesNoCancel,
            MessageBoxImage.Question);

        if (res == MessageBoxResult.Cancel)
            return false;

        if (res == MessageBoxResult.Yes)
        {
            await SaveTabAsync(tab, saveAs: false);
        }
        return true;
    }

    private async Task SaveTabAsync(OpenDocumentTab tab, bool saveAs)
    {
        if (!tab.Viewer.SupportsSave) return;
        string? targetPath = null;
        if (saveAs)
        {
            var dlg = new SaveFileDialog
            {
                Title = "Save PDF As",
                Filter = "PDF Document (*.pdf)|*.pdf",
                FileName = Path.GetFileName(tab.FilePath),
                InitialDirectory = Path.GetDirectoryName(tab.FilePath)
            };
            if (dlg.ShowDialog(this) != true)
                return;
            targetPath = dlg.FileName;
        }

        try
        {
            LoadingMessageText.Text = "Saving PDF...";
            LoadingOverlay.Visibility = Visibility.Visible;
            await tab.Viewer.SaveAsync(targetPath);
            if (!string.IsNullOrWhiteSpace(targetPath))
            {
                tab.FilePath = Path.GetFullPath(targetPath);
                _history.RecordOpened(tab.FilePath, tab.Kind, totalPagesOrSlides: tab.Viewer.TotalPagesOrSlides);
                _settings.RecordFileOpened(tab.FilePath);
            }
            UpdateReaderChromeState();
            RebuildDocumentTabsBar();
            RefreshReaderSidebarsForActiveTab();
            RefreshHistoryView();
            RefreshLibraryView();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Failed to save PDF:\n{ex.Message}", "Save Error", MessageBoxButton.OK, MessageBoxImage.Error);
        }
        finally
        {
            LoadingOverlay.Visibility = Visibility.Collapsed;
        }
    }

    private void SaveLastOpenedDocumentsList()
    {
        _settings.Current.LastOpenedDocuments = _tabs.Select(t => t.FilePath).ToList();
        _settings.Save();
    }

    #endregion

    #region Navigation & Chrome Synchronization

    private void SwitchSection(string section)
    {
        _activeSection = section;

        ReaderWorkspace.Visibility = section == "Reader" ? Visibility.Visible : Visibility.Collapsed;
        LibraryWorkspace.Visibility = section == "Library" ? Visibility.Visible : Visibility.Collapsed;
        HistoryWorkspace.Visibility = section == "History" ? Visibility.Visible : Visibility.Collapsed;
        SettingsWorkspace.Visibility = section == "Settings" ? Visibility.Visible : Visibility.Collapsed;

        ReaderToolbar.Visibility = section == "Reader" ? Visibility.Visible : Visibility.Collapsed;
        LibraryToolbar.Visibility = section == "Library" ? Visibility.Visible : Visibility.Collapsed;
        HistoryToolbar.Visibility = section == "History" ? Visibility.Visible : Visibility.Collapsed;
        MainToolbarHost.Visibility = section == "Settings" ? Visibility.Collapsed : Visibility.Visible;

        AnnotationToolbar.Visibility = section == "Reader" && _isAnnotateBarVisible && ActiveViewer?.SupportsAnnotations == true
            ? Visibility.Visible
            : Visibility.Collapsed;

        RebuildDocumentTabsBar();
        UpdateSectionPillStyles();
        UpdateReaderChromeState();

        if (section == "Library") RefreshLibraryView();
        else if (section == "History") RefreshHistoryView();
    }

    private void UpdateSectionPillStyles()
    {
        void StylePill(Button btn, string target)
        {
            bool active = string.Equals(_activeSection, target, StringComparison.OrdinalIgnoreCase);
            btn.SetResourceReference(BackgroundProperty, active ? "PrimaryContainerBrush" : "TransparentBrush");
            btn.SetResourceReference(ForegroundProperty, active ? "OnPrimaryContainerBrush" : "OnSurfaceMutedBrush");
            if (!active) btn.Background = Brushes.Transparent;
            btn.FontWeight = active ? FontWeights.SemiBold : FontWeights.Normal;
        }

        StylePill(PillReaderBtn, "Reader");
        StylePill(PillLibraryBtn, "Library");
        StylePill(PillHistoryBtn, "History");
        StylePill(PillSettingsBtn, "Settings");
    }

    private void UpdateReaderChromeState()
    {
        var tab = ActiveTab;
        var viewer = ActiveViewer;

        if (_activeSection != "Reader" || tab == null || viewer == null)
        {
            Title = _activeSection switch
            {
                "Library" => "Document Library — ClearOffice Viewer",
                "History" => "Document History — ClearOffice Viewer",
                "Settings" => "Settings — ClearOffice Viewer",
                _ => "ClearOffice Viewer"
            };

            if (_activeSection == "Library")
            {
                StatusDot.SetResourceReference(System.Windows.Shapes.Shape.FillProperty, "SuccessBrush");
                StatusLeftPrimaryText.Text = $"Ready — {_settings.Current.RecentFiles.Count} recent documents";
                StatusLeftSecondaryText.Text = Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments);
                StatusLayoutText.Text = string.Empty;
                StatusSep1.Visibility = Visibility.Collapsed;
                StatusPageText.Text = string.Empty;
                StatusSep2.Visibility = Visibility.Collapsed;
                StatusZoomText.Text = string.Empty;
            }
            else if (_activeSection == "History")
            {
                StatusDot.SetResourceReference(System.Windows.Shapes.Shape.FillProperty, "SuccessBrush");
                StatusLeftPrimaryText.Text = HistoryStatsLabel.Text;
                StatusLeftSecondaryText.Text = _history.DatabasePath;
                StatusLayoutText.Text = string.Empty;
                StatusSep1.Visibility = Visibility.Collapsed;
                StatusPageText.Text = string.Empty;
                StatusSep2.Visibility = Visibility.Collapsed;
                StatusZoomText.Text = string.Empty;
            }
            else if (_activeSection == "Settings")
            {
                StatusDot.SetResourceReference(System.Windows.Shapes.Shape.FillProperty, "SuccessBrush");
                StatusLeftPrimaryText.Text = "Settings — Changes saved automatically";
                StatusLeftSecondaryText.Text = "ClearOffice Viewer v2.0 (x64)";
                StatusLayoutText.Text = string.Empty;
                StatusSep1.Visibility = Visibility.Collapsed;
                StatusPageText.Text = string.Empty;
                StatusSep2.Visibility = Visibility.Collapsed;
                StatusZoomText.Text = string.Empty;
            }
            else
            {
                StatusLeftPrimaryText.Text = "Ready";
                StatusLeftSecondaryText.Text = string.Empty;
                StatusLayoutText.Text = string.Empty;
                StatusSep1.Visibility = Visibility.Collapsed;
                StatusPageText.Text = string.Empty;
                StatusSep2.Visibility = Visibility.Collapsed;
                StatusZoomText.Text = string.Empty;
            }
            return;
        }

        string fileName = Path.GetFileName(tab.FilePath);
        string dirtyMark = viewer.HasUnsavedChanges ? " *" : string.Empty;
        Title = $"{fileName}{dirtyMark} — ClearOffice Viewer";

        SaveToolbarBtn.IsEnabled = viewer.SupportsSave;
        SaveAsToolbarBtn.IsEnabled = viewer.SupportsSave;
        MenuSaveItem.IsEnabled = viewer.SupportsSave;
        MenuSaveAsItem.IsEnabled = viewer.SupportsSave;
        PrintToolbarBtn.IsEnabled = viewer.SupportsPrint;
        MenuPrintItem.IsEnabled = viewer.SupportsPrint;
        MenuCloseTabItem.IsEnabled = true;

        LayoutModeBtn.IsEnabled = viewer.SupportsPageLayout;
        RotateToolbarBtn.IsEnabled = viewer.SupportsRotate;
        FindToolbarBtn.IsEnabled = viewer.SupportsFind;
        AnnotateToggleBtn.Visibility = viewer.SupportsAnnotations ? Visibility.Visible : Visibility.Collapsed;
        MenuEditPdfTextItem.IsEnabled = viewer.SupportsAnnotations;
        PresentToolbarBtn.Visibility = viewer.SupportsPresentation ? Visibility.Visible : Visibility.Collapsed;

        AnnotationToolbar.Visibility = _isAnnotateBarVisible && viewer.SupportsAnnotations
            ? Visibility.Visible
            : Visibility.Collapsed;

        PageInputBox.Text = viewer.CurrentPageNumber.ToString();
        TotalPagesLabel.Text = $"/ {viewer.TotalPagesOrSlides}";
        ToolbarZoomText.Text = $"{viewer.ZoomPercent:0}%";

        var info = viewer.GetDocumentInfo();
        InfoFormatText.Text = info.FormatLabel;
        InfoDimensionsText.Text = info.DimensionsText;
        InfoVersionText.Text = info.VersionOrDetails;
        InfoFileSizeText.Text = FormatBytes(info.FileSizeBytes);
        InfoPagesText.Text = info.TotalPagesOrSlides.ToString();

        // Bottom status bar
        StatusDot.SetResourceReference(System.Windows.Shapes.Shape.FillProperty, viewer.HasUnsavedChanges ? "AnnoOrangeBrush" : "SuccessBrush");
        StatusLeftPrimaryText.Text = viewer.StatusPrimaryText;
        StatusLeftSecondaryText.Text = $"{info.DimensionsText}  ·  {fileName}";

        StatusLayoutText.Text = viewer.SupportsPageLayout ? FormatLayoutName(viewer.PageLayout) : info.FormatLabel;
        StatusSep1.Visibility = Visibility.Visible;
        StatusPageText.Text = $"Page {viewer.CurrentPageNumber} of {viewer.TotalPagesOrSlides}";
        StatusSep2.Visibility = Visibility.Visible;
        StatusZoomText.Text = $"{viewer.ZoomPercent:0}%";
    }

    private static string FormatLayoutName(PdfPageLayoutMode mode) => mode switch
    {
        PdfPageLayoutMode.SinglePage => "Single Page",
        PdfPageLayoutMode.TwoPage => "Two-Page View",
        PdfPageLayoutMode.TwoPageContinuous => "Two-Page Continuous",
        _ => "Continuous Scrolling"
    };

    private static string FormatBytes(long bytes)
    {
        if (bytes < 1024) return $"{bytes} B";
        if (bytes < 1024 * 1024) return $"{bytes / 1024.0:F1} KB";
        return $"{bytes / (1024.0 * 1024.0):F1} MB";
    }

    #endregion

    #region Reader Left Sidebar (Thumbnails / TOC / Annotations / Search) & Properties Panel

    private void ApplyLeftSidebarVisibility()
    {
        LeftSidebarCol.Width = _isLeftSidebarVisible
            ? new GridLength(_activeReaderSideTab == "Search" ? 280 : 240)
            : new GridLength(0);
        SidebarToggleBtn.SetResourceReference(BackgroundProperty, _isLeftSidebarVisible ? "PrimaryContainerBrush" : "ToolbarBrush");
        SidebarToggleBtn.SetResourceReference(BorderBrushProperty, _isLeftSidebarVisible ? "PrimaryBrush" : "BorderBrush");
        if (!_isLeftSidebarVisible)
        {
            SidebarToggleBtn.Background = Brushes.Transparent;
            SidebarToggleBtn.BorderBrush = Brushes.Transparent;
        }
    }

    private void ApplyPropertiesPanelVisibility()
    {
        RightPropertiesCol.Width = _isPropertiesVisible ? new GridLength(256) : new GridLength(0);
        PropertiesToggleBtn.SetResourceReference(BackgroundProperty, _isPropertiesVisible ? "PrimaryContainerBrush" : "ToolbarBrush");
        PropertiesToggleBtn.SetResourceReference(BorderBrushProperty, _isPropertiesVisible ? "PrimaryBrush" : "BorderBrush");
        if (!_isPropertiesVisible)
        {
            PropertiesToggleBtn.Background = Brushes.Transparent;
            PropertiesToggleBtn.BorderBrush = Brushes.Transparent;
        }
    }

    private void SwitchReaderSideTab(string tab)
    {
        _activeReaderSideTab = tab;
        _isLeftSidebarVisible = true;
        ApplyLeftSidebarVisibility();

        SidePanelThumbs.Visibility = tab == "Thumbs" ? Visibility.Visible : Visibility.Collapsed;
        SidePanelToc.Visibility = tab == "Toc" ? Visibility.Visible : Visibility.Collapsed;
        SidePanelAnnos.Visibility = tab == "Annos" ? Visibility.Visible : Visibility.Collapsed;
        SidePanelSearch.Visibility = tab == "Search" ? Visibility.Visible : Visibility.Collapsed;

        UpdateReaderSideTabStyles();

        if (tab == "Thumbs") RefreshThumbnailsSidebar();
        else if (tab == "Toc") RefreshTocSidebar();
        else if (tab == "Annos") RefreshAnnotationsSidebar();
    }

    private void UpdateReaderSideTabStyles()
    {
        void StyleTab(Button btn, string key)
        {
            bool active = _activeReaderSideTab == key;
            btn.SetResourceReference(BorderBrushProperty, active ? "PrimaryBrush" : "BorderBrush");
            btn.SetResourceReference(ForegroundProperty, active ? "PrimaryBrush" : "OnSurfaceMutedBrush");
            if (!active) btn.BorderBrush = Brushes.Transparent;
        }

        StyleTab(SideTabThumbsBtn, "Thumbs");
        StyleTab(SideTabTocBtn, "Toc");
        StyleTab(SideTabAnnosBtn, "Annos");
        StyleTab(SideTabSearchBtn, "Search");
    }

    private void RefreshReaderSidebarsForActiveTab()
    {
        RefreshThumbnailsSidebar();
        RefreshTocSidebar();
        RefreshAnnotationsSidebar();
        SearchResultsListBox.ItemsSource = null;
        SearchMatchesCountText.Text = "0 matches";
        SearchPositionText.Text = "0 of 0";
    }

    private async void RefreshThumbnailsSidebar()
    {
        _thumbCts?.Cancel();
        _thumbCts?.Dispose();
        _thumbCts = new CancellationTokenSource();
        var ct = _thumbCts.Token;

        ThumbsListBox.Items.Clear();
        if (ActiveViewer is not PdfViewerControl pdfCtrl)
        {
            ThumbsCountLabel.Text = ActiveViewer != null ? $"{ActiveViewer.TotalPagesOrSlides}" : "0 pp";
            return;
        }

        int count = pdfCtrl.TotalPagesOrSlides;
        ThumbsCountLabel.Text = $"{count} pp";
        int renderLimit = Math.Min(count, 40);

        for (int i = 0; i < count; i++)
        {
            var img = new Image { Width = 128, Height = 166, Stretch = Stretch.Uniform };
            var paperBox = new Border
            {
                Width = 132,
                Height = 170,
                Background = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromRgb(197, 198, 200)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(2),
                Child = img
            };
            var label = new TextBlock
            {
                Text = (i + 1).ToString(),
                FontSize = 11,
                HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 4, 0, 0)
            };
            var stack = new StackPanel { Tag = i + 1 };
            stack.Children.Add(paperBox);
            stack.Children.Add(label);
            ThumbsListBox.Items.Add(stack);
        }

        for (int i = 0; i < renderLimit; i++)
        {
            if (ct.IsCancellationRequested) break;
            var bmp = await pdfCtrl.RenderThumbnailAsync(i, ct);
            if (ct.IsCancellationRequested) break;
            if (bmp != null && i < ThumbsListBox.Items.Count &&
                ThumbsListBox.Items[i] is StackPanel sp &&
                sp.Children[0] is Border b &&
                b.Child is Image targetImg)
            {
                targetImg.Source = bmp;
            }
        }
    }

    private void RefreshTocSidebar()
    {
        TocListBox.ItemsSource = null;
        if (ActiveViewer is PdfViewerControl pdfCtrl)
        {
            var outline = pdfCtrl.GetOutline();
            var flat = new List<TocDisplayItem>();
            void Flatten(IEnumerable<PdfOutlineItem> items)
            {
                foreach (var it in items)
                {
                    flat.Add(new TocDisplayItem(it.Title, it.PageIndex + 1, it.Level));
                    Flatten(it.Children);
                }
            }
            Flatten(outline);
            TocListBox.ItemsSource = flat;
            TocEmptyText.Visibility = flat.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
            TocListBox.Visibility = flat.Count == 0 ? Visibility.Collapsed : Visibility.Visible;
        }
        else
        {
            TocEmptyText.Visibility = Visibility.Visible;
            TocListBox.Visibility = Visibility.Collapsed;
        }
    }

    private void RefreshAnnotationsSidebar()
    {
        AnnosListBox.ItemsSource = null;
        if (ActiveViewer is not PdfViewerControl pdfCtrl)
        {
            AnnosCountLabel.Text = "0 items";
            AnnosEmptyText.Visibility = Visibility.Visible;
            return;
        }

        var items = new List<AnnotationListItem>();
        foreach (var a in pdfCtrl.Annotations)
        {
            string preview = !string.IsNullOrWhiteSpace(a.Contents)
                ? a.Contents
                : (!string.IsNullOrWhiteSpace(a.QuotedText) ? $"\"{a.QuotedText}\"" : $"{a.KindDisplayName} on page {a.PageIndex + 1}");
            items.Add(new AnnotationListItem(
                a,
                null,
                a.KindDisplayName,
                $"p. {a.PageIndex + 1}",
                preview,
                $"{a.Author} · {a.FormattedModified}",
                CreateFrozenBrush(a.ColorHex, Colors.Gold)));
        }

        foreach (var te in pdfCtrl.TextEdits)
        {
            items.Add(new AnnotationListItem(
                null,
                te,
                te.IsReplacement ? "Edited PDF Text" : "Added PDF Text",
                $"p. {te.PageIndex + 1}",
                te.NewText,
                $"{te.Author} · {te.FontSizePt:0.#}pt",
                (Brush)FindResource("PrimaryBrush")));
        }

        AnnosCountLabel.Text = $"{items.Count} items";
        AnnosEmptyText.Visibility = items.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        AnnosListBox.ItemsSource = items;
    }

    private void RefreshPropertiesSelection()
    {
        if (ActiveViewer is not PdfViewerControl pdfCtrl)
        {
            PropSelectionSection.Visibility = Visibility.Collapsed;
            return;
        }

        _syncingProperties = true;
        try
        {
            if (pdfCtrl.SelectedTextEdit != null)
            {
                var te = pdfCtrl.SelectedTextEdit;
                PropSelectionSection.Visibility = Visibility.Visible;
                PropSelectionHeader.Text = te.IsReplacement ? "Edit PDF Text" : "New PDF Text";
                PropTypeText.Text = te.IsReplacement ? "Replace Text" : "Add Text";
                PropAuthorText.Text = te.Author;
                PropModifiedText.Text = te.ModifiedUtc.ToLocalTime().ToString("MMM d, HH:mm");

                PropOriginalTextPanel.Visibility = te.IsReplacement ? Visibility.Visible : Visibility.Collapsed;
                PropOriginalTextBlock.Text = te.OriginalText;

                PropOpacityPanel.Visibility = Visibility.Collapsed;
                PropFontSizePanel.Visibility = Visibility.Visible;
                SelectFontSizeCombo(te.FontSizePt);

                PropContentLabel.Text = te.IsReplacement ? "Replacement Text" : "Text Content";
                PropCommentTextBox.Text = te.NewText;
            }
            else if (pdfCtrl.SelectedAnnotation != null)
            {
                var a = pdfCtrl.SelectedAnnotation;
                PropSelectionSection.Visibility = Visibility.Visible;
                PropSelectionHeader.Text = "Selected Annotation";
                PropTypeText.Text = a.KindDisplayName;
                PropAuthorText.Text = a.Author;
                PropModifiedText.Text = a.FormattedModified;

                PropOriginalTextPanel.Visibility = Visibility.Collapsed;
                PropOpacityPanel.Visibility = Visibility.Visible;
                PropOpacitySlider.Value = Math.Clamp(a.Opacity * 100.0, 20, 100);
                PropOpacityValueText.Text = $"{(int)Math.Round(PropOpacitySlider.Value)}%";

                PropFontSizePanel.Visibility = a.Kind == PdfAnnotationKind.TextBox ? Visibility.Visible : Visibility.Collapsed;
                if (a.Kind == PdfAnnotationKind.TextBox)
                    SelectFontSizeCombo(a.FontSizePt);

                PropContentLabel.Text = a.Kind == PdfAnnotationKind.TextBox ? "Text Box Content" : "Comment";
                PropCommentTextBox.Text = a.Contents;
            }
            else
            {
                PropSelectionSection.Visibility = Visibility.Collapsed;
            }
        }
        finally
        {
            _syncingProperties = false;
        }
    }

    private void SelectFontSizeCombo(double sizePt)
    {
        string target = ((int)Math.Round(sizePt)).ToString();
        foreach (ComboBoxItem item in PropFontSizeCombo.Items)
        {
            if (string.Equals(item.Content?.ToString(), target, StringComparison.Ordinal))
            {
                PropFontSizeCombo.SelectedItem = item;
                return;
            }
        }
    }

    private void ActivateSearchSidebar()
    {
        SwitchSection("Reader");
        SwitchReaderSideTab("Search");
        SidebarSearchBox.Focus();
        SidebarSearchBox.SelectAll();
    }

    private void RunSidebarSearch()
    {
        if (ActiveViewer == null || !ActiveViewer.SupportsFind)
            return;

        string query = SidebarSearchBox.Text;
        if (string.IsNullOrWhiteSpace(query))
        {
            ActiveViewer.ClearSearch();
            SearchResultsListBox.ItemsSource = null;
            SearchMatchesCountText.Text = "0 matches";
            SearchPositionText.Text = "0 of 0";
            return;
        }

        bool matchCase = SearchMatchCaseToggle.IsChecked == true;
        bool wholeWord = SearchWholeWordToggle.IsChecked == true;
        var results = ActiveViewer.ExecuteSearch(query, matchCase, wholeWord);

        var vms = results.Select(r => new SearchResultVm(r.Index, r.HeaderLabel, $"Match {r.Index + 1}/{results.Count}", r.Snippet)).ToList();
        SearchResultsListBox.ItemsSource = vms;
        SearchMatchesCountText.Text = $"{results.Count} matches";
        UpdateSearchPositionText(results.Count);
    }

    private void UpdateSearchPositionText(int total)
    {
        if (ActiveViewer == null || total == 0)
        {
            SearchPositionText.Text = "0 of 0";
            return;
        }
        int cur = ActiveViewer.ActiveSearchIndex >= 0 ? ActiveViewer.ActiveSearchIndex + 1 : 0;
        SearchPositionText.Text = $"{cur} of {total}";
        if (ActiveViewer.ActiveSearchIndex >= 0 && ActiveViewer.ActiveSearchIndex < SearchResultsListBox.Items.Count)
        {
            SearchResultsListBox.SelectedIndex = ActiveViewer.ActiveSearchIndex;
            SearchResultsListBox.ScrollIntoView(SearchResultsListBox.SelectedItem);
        }
    }

    #endregion

    #region Document Library & History Views

    private void RefreshLibraryView()
    {
        if (LibraryFilterPlaceholder != null)
            LibraryFilterPlaceholder.Visibility = string.IsNullOrEmpty(LibraryFilterBox.Text) ? Visibility.Visible : Visibility.Collapsed;

        var recents = _settings.Current.RecentFiles;
        var favs = _settings.GetFavorites();
        LibRailRecentCount.Text = recents.Count.ToString();
        LibRailPinnedCount.Text = favs.Count.ToString();

        LibraryCustomFoldersList.ItemsSource = null;
        LibraryCustomFoldersList.ItemsSource = _settings.Current.LibraryFolders.ToList();

        // Update rail button styles
        void StyleRail(Button btn, string key)
        {
            bool active = string.Equals(_activeLibrarySource, key, StringComparison.OrdinalIgnoreCase);
            btn.SetResourceReference(BackgroundProperty, active ? "PrimaryContainerBrush" : "TransparentBrush");
            btn.SetResourceReference(ForegroundProperty, active ? "OnPrimaryContainerBrush" : "OnSurfaceBrush");
            if (!active) btn.Background = Brushes.Transparent;
        }
        StyleRail(LibRailRecentBtn, "Recent");
        StyleRail(LibRailPinnedBtn, "Pinned");
        StyleRail(LibRailLocalBtn, "LocalDocuments");

        var items = new List<LibraryCardVm>();
        if (_activeLibrarySource == "Recent")
        {
            LibraryHeaderTitle.Text = "Recent Documents";
            foreach (var r in recents)
            {
                items.Add(new LibraryCardVm(r.FilePath, r.FileName, r.FormatBadge, r.FileSizeBytes, r.LastOpenedUtc, r.IsFavorite));
            }
        }
        else if (_activeLibrarySource == "Pinned")
        {
            LibraryHeaderTitle.Text = "Pinned Documents";
            foreach (var f in favs)
            {
                items.Add(new LibraryCardVm(f.FilePath, f.FileName, f.FormatBadge, f.FileSizeBytes, f.LastOpenedUtc, true));
            }
        }
        else
        {
            string folder = _activeLibrarySource == "LocalDocuments"
                ? Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments)
                : _activeLibrarySource;
            LibraryHeaderTitle.Text = _activeLibrarySource == "LocalDocuments"
                ? "Local Documents"
                : Path.GetFileName(folder);

            if (Directory.Exists(folder))
            {
                try
                {
                    foreach (string file in Directory.EnumerateFiles(folder))
                    {
                        if (!FileFormatDetector.IsSupportedExtension(file)) continue;
                        var fi = new FileInfo(file);
                        var kind = FileFormatDetector.DetectByExtension(file);
                        items.Add(new LibraryCardVm(
                            fi.FullName,
                            fi.Name,
                            FileFormatDetector.GetShortBadge(kind),
                            fi.Length,
                            fi.LastWriteTimeUtc,
                            _settings.IsFavorite(fi.FullName)));
                    }
                }
                catch (Exception ex)
                {
                    AppLogger.Instance.Warn(nameof(MainWindow), $"Could not enumerate '{folder}': {ex.Message}");
                }
            }
        }

        string q = LibraryFilterBox.Text.Trim();
        if (!string.IsNullOrEmpty(q))
        {
            items = items.Where(i =>
                i.FileName.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                i.FormatBadge.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                i.FilePath.Contains(q, StringComparison.OrdinalIgnoreCase)).ToList();
        }

        string sortTag = (LibrarySortCombo.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "LastOpenedDesc";
        LibrarySortLabel.Text = $"Sorted by: {(LibrarySortCombo.SelectedItem as ComboBoxItem)?.Content ?? "Last Opened"}";
        items = sortTag switch
        {
            "NameAsc" => items.OrderBy(i => i.FileName, StringComparer.OrdinalIgnoreCase).ToList(),
            "FileTypeAsc" => items.OrderBy(i => i.FormatBadge, StringComparer.OrdinalIgnoreCase).ThenBy(i => i.FileName, StringComparer.OrdinalIgnoreCase).ToList(),
            "FileSizeDesc" => items.OrderByDescending(i => i.FileSizeBytes).ToList(),
            _ => items.OrderByDescending(i => i.DateUtc).ToList()
        };

        LibraryEmptyText.Visibility = items.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        LibraryGridCards.ItemsSource = items;
        LibraryListView.ItemsSource = items;

        LibraryGridCards.Visibility = _isLibraryGridMode && items.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        LibraryListView.Visibility = !_isLibraryGridMode && items.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void UpdateLibraryViewToggleStyles()
    {
        LibraryGridBtn.SetResourceReference(BackgroundProperty, _isLibraryGridMode ? "PrimaryContainerBrush" : "SurfaceBrush");
        LibraryGridBtn.SetResourceReference(ForegroundProperty, _isLibraryGridMode ? "OnPrimaryContainerBrush" : "OnSurfaceMutedBrush");
        LibraryListBtn.SetResourceReference(BackgroundProperty, !_isLibraryGridMode ? "PrimaryContainerBrush" : "SurfaceBrush");
        LibraryListBtn.SetResourceReference(ForegroundProperty, !_isLibraryGridMode ? "OnPrimaryContainerBrush" : "OnSurfaceMutedBrush");
    }

    private void RefreshHistoryView()
    {
        if (HistoryFilterPlaceholder != null)
            HistoryFilterPlaceholder.Visibility = string.IsNullOrEmpty(HistoryFilterBox.Text) ? Visibility.Visible : Visibility.Collapsed;

        string sortTag = (HistorySortCombo.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "LastOpenedDesc";
        Enum.TryParse<HistorySortBy>(sortTag, out var sortBy);

        var entries = _history.Query(HistoryFilterBox.Text, sortBy);
        HistoryListView.ItemsSource = entries;
        HistoryStatsLabel.Text = $"{entries.Count} document(s) in history";
        HistoryEmptyText.Visibility = entries.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        HistoryListView.Visibility = entries.Count == 0 ? Visibility.Collapsed : Visibility.Visible;
    }

    private void RefreshRecentSubMenu()
    {
        FileRecentSubMenu.Items.Clear();
        var recents = _settings.Current.RecentFiles;
        if (recents.Count == 0)
        {
            FileRecentSubMenu.Items.Add(new MenuItem { Header = "(Empty)", IsEnabled = false });
            return;
        }

        foreach (var r in recents.Take(12))
        {
            var item = new MenuItem { Header = $"{r.FileName}  ({r.FormatBadge})", ToolTip = r.FilePath, Tag = r.FilePath };
            item.Click += async (s, _) =>
            {
                if (s is MenuItem mi && mi.Tag is string path)
                    await OpenFileAsync(path);
            };
            FileRecentSubMenu.Items.Add(item);
        }
    }

    #endregion

    #region Settings Synchronization

    private void SyncSettingsControls()
    {
        SetRememberDocSwitch.IsChecked = _settings.Current.RememberLastOpenedDocument;
        SetRememberPageSwitch.IsChecked = _settings.Current.RememberLastViewedPage;
        SetAuthorTextBox.Text = _settings.Current.DefaultAuthorName;
        SetConfirmCloseSwitch.IsChecked = _settings.Current.ConfirmBeforeClosingUnsaved;

        SelectComboByTag(SetThemeCombo, _settings.Current.Theme.ToString());
        SetStatusBarSwitch.IsChecked = _settings.Current.ShowStatusBar;

        SelectComboByTag(SetLayoutCombo, _settings.Current.DefaultPageLayout.ToString());
        SelectComboByTag(SetZoomCombo, _settings.Current.DefaultZoom.ToString());
        SelectComboByTag(SetOpenBehaviorCombo, _settings.Current.OpeningBehavior.ToString());

        SetHardwareAccelSwitch.IsChecked = _settings.Current.HardwareAcceleration;
        SelectComboByTag(SetCacheLimitCombo, _settings.Current.PageCacheLimitMb.ToString());
    }

    private static void SelectComboByTag(ComboBox combo, string tag)
    {
        foreach (ComboBoxItem item in combo.Items)
        {
            if (string.Equals(item.Tag?.ToString(), tag, StringComparison.OrdinalIgnoreCase))
            {
                combo.SelectedItem = item;
                break;
            }
        }
    }

    private void UpdateStatusBarVisibility() =>
        StatusBarBorder.Visibility = _settings.Current.ShowStatusBar ? Visibility.Visible : Visibility.Collapsed;

    private void UpdateAssociationStatusUi()
    {
        bool reg = FileAssociationService.IsRegisteredForCurrentUser();
        FileAssocStatusText.Text = reg
            ? "Registered for the current Windows user (appears in File Explorer Open With)."
            : "Not registered for the current user yet.";
    }

    #endregion

    #region Event Handlers (Menus, Toolbars, Annotations, Library, History, Settings)

    private void MenuFileBtn_Click(object sender, RoutedEventArgs e) => OpenButtonContextMenu(MenuFileBtn);
    private void MenuButton_OpenContext(object sender, RoutedEventArgs e)
    {
        if (sender is Button b) OpenButtonContextMenu(b);
    }

    private static void OpenButtonContextMenu(Button btn)
    {
        if (btn.ContextMenu == null) return;
        btn.ContextMenu.PlacementTarget = btn;
        btn.ContextMenu.Placement = PlacementMode.Bottom;
        btn.ContextMenu.IsOpen = true;
    }

    private void NavSection_Click(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.Tag is string sec)
            SwitchSection(sec);
    }

    private async void OpenDocument_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog
        {
            Title = "Open Document",
            Filter = FileFormatDetector.OpenFileDialogFilter,
            Multiselect = true,
            CheckFileExists = true
        };
        if (dlg.ShowDialog(this) == true)
        {
            foreach (string file in dlg.FileNames)
                await OpenFileAsync(file, switchToReader: true, forceNewTab: dlg.FileNames.Length > 1);
        }
    }

    private async void SaveDocument_Click(object sender, RoutedEventArgs e)
    {
        if (ActiveTab != null) await SaveTabAsync(ActiveTab, saveAs: false);
    }

    private async void SaveAsDocument_Click(object sender, RoutedEventArgs e)
    {
        if (ActiveTab != null) await SaveTabAsync(ActiveTab, saveAs: true);
    }

    private void PrintDocument_Click(object sender, RoutedEventArgs e) => ActiveViewer?.Print();
    private async void CloseActiveTab_Click(object sender, RoutedEventArgs e) => await CloseTabAsync(_activeTabIndex);
    private void ExitApp_Click(object sender, RoutedEventArgs e) => Close();

    private void FirstPage_Click(object sender, RoutedEventArgs e) => ActiveViewer?.FirstPage();
    private void PrevPage_Click(object sender, RoutedEventArgs e) => ActiveViewer?.PreviousPage();
    private void NextPage_Click(object sender, RoutedEventArgs e) => ActiveViewer?.NextPage();
    private void LastPage_Click(object sender, RoutedEventArgs e) => ActiveViewer?.LastPage();

    private void PageInputBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter && int.TryParse(PageInputBox.Text, out int page))
        {
            ActiveViewer?.GoToPage(page);
            e.Handled = true;
        }
    }

    private void FocusPageBox_Click(object sender, RoutedEventArgs e)
    {
        SwitchSection("Reader");
        PageInputBox.Focus();
        PageInputBox.SelectAll();
    }

    private void ZoomIn_Click(object sender, RoutedEventArgs e) => ActiveViewer?.ZoomIn();
    private void ZoomOut_Click(object sender, RoutedEventArgs e) => ActiveViewer?.ZoomOut();
    private void FitWidth_Click(object sender, RoutedEventArgs e) => ActiveViewer?.FitWidth();
    private void FitPage_Click(object sender, RoutedEventArgs e) => ActiveViewer?.FitPage();
    private void ResetZoom_Click(object sender, RoutedEventArgs e) => ResetActiveZoom();
    private void RotateClockwise_Click(object sender, RoutedEventArgs e) => ActiveViewer?.RotateClockwise();

    private void ResetActiveZoom()
    {
        if (ActiveViewer == null) return;
        switch (_settings.Current.DefaultZoom)
        {
            case DefaultZoomBehavior.ActualSize:
                ActiveViewer.SetZoomPercent(100);
                break;
            case DefaultZoomBehavior.FitPage:
                ActiveViewer.FitPage();
                break;
            default:
                ActiveViewer.FitWidth();
                break;
        }
    }
    private void PresentToolbar_Click(object sender, RoutedEventArgs e) => ActiveViewer?.StartPresentation();

    private void ZoomDropdownBtn_Click(object sender, RoutedEventArgs e) => OpenButtonContextMenu(ZoomDropdownBtn);
    private void LayoutModeBtn_Click(object sender, RoutedEventArgs e) => OpenButtonContextMenu(LayoutModeBtn);

    private void ZoomPreset_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuItem mi && double.TryParse(mi.Tag?.ToString(), out double pct))
            ActiveViewer?.SetZoomPercent(pct);
    }

    private void SetLayout_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuItem mi && Enum.TryParse<PdfPageLayoutMode>(mi.Tag?.ToString(), out var mode) && ActiveViewer is { SupportsPageLayout: true })
        {
            ActiveViewer.PageLayout = mode;
            UpdateReaderChromeState();
        }
    }

    private void FindToolbar_Click(object sender, RoutedEventArgs e)
    {
        if (ActiveViewer == null || !ActiveViewer.SupportsFind) return;
        ActivateSearchSidebar();
    }

    private void ToggleLeftSidebar_Click(object sender, RoutedEventArgs e)
    {
        _isLeftSidebarVisible = !_isLeftSidebarVisible;
        ApplyLeftSidebarVisibility();
    }

    private void TogglePropertiesPanel_Click(object sender, RoutedEventArgs e)
    {
        _isPropertiesVisible = !_isPropertiesVisible;
        ApplyPropertiesPanelVisibility();
    }

    private void ClosePropertiesPanel_Click(object sender, RoutedEventArgs e)
    {
        _isPropertiesVisible = false;
        ApplyPropertiesPanelVisibility();
    }

    private void ToggleAnnotateBar_Click(object sender, RoutedEventArgs e)
    {
        _isAnnotateBarVisible = !_isAnnotateBarVisible;
        AnnotationToolbar.Visibility = _activeSection == "Reader" && _isAnnotateBarVisible && ActiveViewer?.SupportsAnnotations == true
            ? Visibility.Visible
            : Visibility.Collapsed;
        AnnotateToggleBtn.SetResourceReference(BackgroundProperty, _isAnnotateBarVisible ? "PrimaryContainerBrush" : "SurfaceBrush");
        AnnotateToggleBtn.SetResourceReference(BorderBrushProperty, _isAnnotateBarVisible ? "PrimaryBrush" : "BorderBrush");
    }

    private void SelectToolFromMenu_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuItem mi && Enum.TryParse<PdfToolMode>(mi.Tag?.ToString(), out var tool))
        {
            _isAnnotateBarVisible = true;
            SetPdfTool(tool);
            UpdateReaderChromeState();
        }
    }

    private void PdfToolBtn_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && Enum.TryParse<PdfToolMode>(btn.Tag?.ToString(), out var tool))
            SetPdfTool(tool);
    }

    private void SetPdfTool(PdfToolMode tool)
    {
        _currentPdfTool = tool;
        if (ActiveViewer is PdfViewerControl pdfCtrl)
            pdfCtrl.ActiveTool = tool;
        UpdateAnnotationToolStyles();
    }

    private void UpdateAnnotationToolStyles()
    {
        Button[] toolButtons =
        [
            ToolSelectBtn, ToolHighlightBtn, ToolUnderlineBtn, ToolStrikeBtn,
            ToolCommentBtn, ToolStickyBtn, ToolTextBoxBtn, ToolEditTextBtn,
            ToolFreehandBtn, ToolRectBtn, ToolCircleBtn, ToolArrowBtn, ToolEraserBtn
        ];

        foreach (var btn in toolButtons)
        {
            bool active = Enum.TryParse<PdfToolMode>(btn.Tag?.ToString(), out var t) && t == _currentPdfTool;
            if (active)
            {
                btn.SetResourceReference(BackgroundProperty, "PrimaryContainerBrush");
                btn.SetResourceReference(BorderBrushProperty, "PrimaryBrush");
                btn.SetResourceReference(ForegroundProperty, "OnPrimaryContainerBrush");
            }
            else
            {
                if (btn == ToolHighlightBtn || btn == ToolEditTextBtn)
                    btn.SetResourceReference(BackgroundProperty, "SurfaceBrush");
                else
                    btn.Background = Brushes.Transparent;
                btn.BorderBrush = Brushes.Transparent;
                btn.SetResourceReference(ForegroundProperty, "OnSurfaceBrush");
            }
        }
    }

    private void ColorSwatch_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string hex)
        {
            _currentAnnoColor = hex;
            if (ActiveViewer is PdfViewerControl pdfCtrl)
                pdfCtrl.ActiveColorHex = hex;
            UpdateSwatchSelectionRings();
        }
    }

    private void UpdateSwatchSelectionRings()
    {
        Button[] swatches = [SwatchYellow, SwatchGreen, SwatchBlue, SwatchPink, SwatchOrange];
        foreach (var sw in swatches)
        {
            bool active = string.Equals(sw.Tag?.ToString(), _currentAnnoColor, StringComparison.OrdinalIgnoreCase);
            sw.Width = active ? 18 : 16;
            sw.Height = active ? 18 : 16;
            sw.Opacity = active ? 1.0 : 0.78;
        }
    }

    private void ReaderSideTab_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string tab)
            SwitchReaderSideTab(tab);
    }

    private void ThumbsListBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (ThumbsListBox.SelectedItem is StackPanel sp && sp.Tag is int pageNum)
            ActiveViewer?.GoToPage(pageNum);
    }

    private void TocListBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (TocListBox.SelectedItem is TocDisplayItem item)
            ActiveViewer?.GoToPage(item.PageNumber);
    }

    private void AnnosListBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (AnnosListBox.SelectedItem is AnnotationListItem item && ActiveViewer is PdfViewerControl pdfCtrl)
        {
            if (item.Annotation != null) pdfCtrl.SelectAnnotation(item.Annotation);
            else if (item.TextEdit != null) pdfCtrl.SelectTextEdit(item.TextEdit);
        }
    }

    private void SidebarSearchBox_TextChanged(object sender, TextChangedEventArgs e) => RunSidebarSearch();
    private void SearchOption_Changed(object sender, RoutedEventArgs e) => RunSidebarSearch();

    private void SidebarSearchBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            ActiveViewer?.NavigateSearchMatch((Keyboard.Modifiers & ModifierKeys.Shift) == ModifierKeys.Shift ? -1 : 1);
            UpdateSearchPositionText(SearchResultsListBox.Items.Count);
            e.Handled = true;
        }
        else if (e.Key == Key.Escape)
        {
            ActiveViewer?.ClearSearch();
            e.Handled = true;
        }
    }

    private void SearchPrev_Click(object sender, RoutedEventArgs e)
    {
        ActiveViewer?.NavigateSearchMatch(-1);
        UpdateSearchPositionText(SearchResultsListBox.Items.Count);
    }

    private void SearchNext_Click(object sender, RoutedEventArgs e)
    {
        ActiveViewer?.NavigateSearchMatch(1);
        UpdateSearchPositionText(SearchResultsListBox.Items.Count);
    }

    private void SearchResultsListBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (SearchResultsListBox.SelectedItem is SearchResultVm vm)
        {
            ActiveViewer?.JumpToSearchMatch(vm.Index);
            UpdateSearchPositionText(SearchResultsListBox.Items.Count);
        }
    }

    private void PropColor_Click(object sender, RoutedEventArgs e)
    {
        if (_syncingProperties || ActiveViewer is not PdfViewerControl pdfCtrl) return;
        if (sender is Button b && b.Tag is string hex)
        {
            if (pdfCtrl.SelectedTextEdit != null)
                pdfCtrl.UpdateSelectedTextEdit(colorHex: hex);
            else if (pdfCtrl.SelectedAnnotation != null)
                pdfCtrl.UpdateSelectedAnnotation(colorHex: hex);
        }
    }

    private void PropOpacitySlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        int pct = (int)Math.Round(e.NewValue);
        if (PropOpacityValueText != null) PropOpacityValueText.Text = $"{pct}%";
        if (_syncingProperties || ActiveViewer is not PdfViewerControl pdfCtrl) return;
        pdfCtrl.UpdateSelectedAnnotation(opacity: pct / 100.0);
    }

    private void PropFontSizeCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_syncingProperties || ActiveViewer is not PdfViewerControl pdfCtrl) return;
        if (PropFontSizeCombo.SelectedItem is ComboBoxItem ci && double.TryParse(ci.Content?.ToString(), out double pt))
        {
            if (pdfCtrl.SelectedTextEdit != null)
                pdfCtrl.UpdateSelectedTextEdit(fontSizePt: pt);
            else if (pdfCtrl.SelectedAnnotation != null)
                pdfCtrl.UpdateSelectedAnnotation(fontSizePt: pt);
        }
    }

    private void PropCommentTextBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (_syncingProperties || ActiveViewer is not PdfViewerControl pdfCtrl) return;
        if (pdfCtrl.SelectedTextEdit != null)
            pdfCtrl.UpdateSelectedTextEdit(newText: PropCommentTextBox.Text);
        else if (pdfCtrl.SelectedAnnotation != null)
            pdfCtrl.UpdateSelectedAnnotation(contents: PropCommentTextBox.Text);
    }

    private void ApplyPropChanges_Click(object sender, RoutedEventArgs e)
    {
        if (ActiveViewer is not PdfViewerControl pdfCtrl) return;
        if (pdfCtrl.SelectedTextEdit != null)
        {
            pdfCtrl.UpdateSelectedTextEdit(newText: PropCommentTextBox.Text);
        }
        else if (pdfCtrl.SelectedAnnotation != null)
        {
            pdfCtrl.UpdateSelectedAnnotation(contents: PropCommentTextBox.Text);
        }
    }

    private void DeleteSelectedAnnotation_Click(object sender, RoutedEventArgs e)
    {
        if (ActiveViewer is PdfViewerControl pdfCtrl)
            pdfCtrl.DeleteSelectedItem();
    }

    private void LibraryRail_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string src)
        {
            _activeLibrarySource = src;
            RefreshLibraryView();
        }
    }

    private void SelectCustomFolder_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string folder)
        {
            _activeLibrarySource = folder;
            RefreshLibraryView();
        }
    }

    private void RemoveLibraryFolder_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string folder)
        {
            _settings.Current.LibraryFolders.RemoveAll(f => string.Equals(f, folder, StringComparison.OrdinalIgnoreCase));
            _settings.Save();
            if (string.Equals(_activeLibrarySource, folder, StringComparison.OrdinalIgnoreCase))
                _activeLibrarySource = "Recent";
            RefreshLibraryView();
        }
    }

    private void LibraryAddFolder_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new OpenFolderDialog { Title = "Add Document Folder to Library" };
        if (dlg.ShowDialog(this) == true && !string.IsNullOrWhiteSpace(dlg.FolderName))
        {
            if (!_settings.Current.LibraryFolders.Any(f => string.Equals(f, dlg.FolderName, StringComparison.OrdinalIgnoreCase)))
            {
                _settings.Current.LibraryFolders.Add(dlg.FolderName);
                _settings.Save();
            }
            _activeLibrarySource = dlg.FolderName;
            RefreshLibraryView();
        }
    }

    private void LibraryFilterBox_TextChanged(object sender, TextChangedEventArgs e) => RefreshLibraryView();
    private void LibrarySortCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_initializingControls) RefreshLibraryView();
    }

    private void LibraryGridView_Click(object sender, RoutedEventArgs e)
    {
        _isLibraryGridMode = true;
        _settings.Current.LibraryViewMode = "Grid";
        _settings.Save();
        UpdateLibraryViewToggleStyles();
        RefreshLibraryView();
    }

    private void LibraryListView_Click(object sender, RoutedEventArgs e)
    {
        _isLibraryGridMode = false;
        _settings.Current.LibraryViewMode = "List";
        _settings.Save();
        UpdateLibraryViewToggleStyles();
        RefreshLibraryView();
    }

    private async void LibraryCard_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.Tag is string path)
            await OpenFileAsync(path);
    }

    private async void LibraryListView_MouseDoubleClick(object sender, MouseButtonEventArgs e)
    {
        if (LibraryListView.SelectedItem is LibraryCardVm vm)
            await OpenFileAsync(vm.FilePath);
    }

    private void LibraryTogglePin_Click(object sender, RoutedEventArgs e)
    {
        e.Handled = true;
        if (sender is Button btn && btn.Tag is string path)
        {
            bool pinned = _settings.ToggleFavorite(path);
            _history.SetPinned(path, pinned);
            RefreshLibraryView();
        }
    }

    private void LibraryRemoveItem_Click(object sender, RoutedEventArgs e)
    {
        e.Handled = true;
        if (sender is Button btn && btn.Tag is string path)
        {
            _settings.Current.RecentFiles.RemoveAll(r => string.Equals(r.FilePath, path, StringComparison.OrdinalIgnoreCase));
            _settings.Save();
            RefreshLibraryView();
            RefreshRecentSubMenu();
        }
    }

    private void HistoryFilterBox_TextChanged(object sender, TextChangedEventArgs e) => RefreshHistoryView();
    private void HistorySortCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_initializingControls) RefreshHistoryView();
    }

    private async void HistoryListView_MouseDoubleClick(object sender, MouseButtonEventArgs e)
    {
        if (HistoryListView.SelectedItem is HistoryEntry entry)
            await OpenFileAsync(entry.FilePath);
    }

    private async void HistoryOpenEntry_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string path)
            await OpenFileAsync(path);
    }

    private void HistoryRemoveEntry_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string path)
        {
            _history.RemoveEntry(path);
            RefreshHistoryView();
        }
    }

    private void ClearHistory_Click(object sender, RoutedEventArgs e)
    {
        var res = MessageBox.Show(
            "Clear all document history entries? This cannot be undone.",
            "Clear History",
            MessageBoxButton.YesNo,
            MessageBoxImage.Warning);
        if (res == MessageBoxResult.Yes)
        {
            _history.ClearAll();
            RefreshHistoryView();
        }
    }

    private void SettingsTab_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && btn.Tag is string tab)
            ShowSettingsSubTab(tab);
    }

    private void ShowSettingsSubTab(string tab)
    {
        SetPanelGeneral.Visibility = tab == "General" ? Visibility.Visible : Visibility.Collapsed;
        SetPanelAppearance.Visibility = tab == "Appearance" ? Visibility.Visible : Visibility.Collapsed;
        SetPanelReading.Visibility = tab == "Reading" ? Visibility.Visible : Visibility.Collapsed;
        SetPanelShortcuts.Visibility = tab == "Shortcuts" ? Visibility.Visible : Visibility.Collapsed;
        SetPanelPerformance.Visibility = tab == "Performance" ? Visibility.Visible : Visibility.Collapsed;

        void StyleSetBtn(Button b, string key)
        {
            bool active = key == tab;
            b.SetResourceReference(BackgroundProperty, active ? "PrimaryContainerBrush" : "TransparentBrush");
            b.SetResourceReference(ForegroundProperty, active ? "OnPrimaryContainerBrush" : "OnSurfaceBrush");
            if (!active) b.Background = Brushes.Transparent;
        }
        StyleSetBtn(SetTabGeneralBtn, "General");
        StyleSetBtn(SetTabAppearanceBtn, "Appearance");
        StyleSetBtn(SetTabReadingBtn, "Reading");
        StyleSetBtn(SetTabShortcutsBtn, "Shortcuts");
        StyleSetBtn(SetTabPerformanceBtn, "Performance");
    }

    private void OpenShortcutsSettings_Click(object sender, RoutedEventArgs e)
    {
        SwitchSection("Settings");
        ShowSettingsSubTab("Shortcuts");
    }

    private void SettingsSwitch_Changed(object sender, RoutedEventArgs e)
    {
        if (_initializingControls) return;
        _settings.Current.RememberLastOpenedDocument = SetRememberDocSwitch.IsChecked != false;
        _settings.Current.RememberLastViewedPage = SetRememberPageSwitch.IsChecked != false;
        _settings.Current.ConfirmBeforeClosingUnsaved = SetConfirmCloseSwitch.IsChecked != false;
        _settings.Current.ShowStatusBar = SetStatusBarSwitch.IsChecked != false;
        _settings.Current.HardwareAcceleration = SetHardwareAccelSwitch.IsChecked != false;
        _settings.Save();
        UpdateStatusBarVisibility();
        ApplyHardwareAccelerationSetting();
    }

    private void SetAuthorTextBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (_initializingControls) return;
        _settings.Current.DefaultAuthorName = SetAuthorTextBox.Text;
        _settings.Save();
        foreach (var t in _tabs)
        {
            if (t.Viewer is PdfViewerControl pdfCtrl)
                pdfCtrl.AuthorName = SetAuthorTextBox.Text;
        }
    }

    private void SetThemeCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializingControls) return;
        if (SetThemeCombo.SelectedItem is ComboBoxItem ci && Enum.TryParse<AppThemePreference>(ci.Tag?.ToString(), out var pref))
        {
            _settings.Current.Theme = pref;
            _settings.Save();
            ((App)Application.Current).ApplyThemePreference(pref);
            ApplyNativeTitleBarTheme();
        }
    }

    private void SetLayoutCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializingControls) return;
        if (SetLayoutCombo.SelectedItem is ComboBoxItem ci && Enum.TryParse<PdfPageLayoutMode>(ci.Tag?.ToString(), out var mode))
        {
            _settings.Current.DefaultPageLayout = mode;
            _settings.Save();
        }
    }

    private void SetZoomCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializingControls) return;
        if (SetZoomCombo.SelectedItem is ComboBoxItem ci && Enum.TryParse<DefaultZoomBehavior>(ci.Tag?.ToString(), out var dz))
        {
            _settings.Current.DefaultZoom = dz;
            _settings.Save();
        }
    }

    private void SetOpenBehaviorCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializingControls) return;
        if (SetOpenBehaviorCombo.SelectedItem is ComboBoxItem ci && Enum.TryParse<DocumentOpeningBehavior>(ci.Tag?.ToString(), out var ob))
        {
            _settings.Current.OpeningBehavior = ob;
            _settings.Save();
        }
    }

    private void SetCacheLimitCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_initializingControls) return;
        if (SetCacheLimitCombo.SelectedItem is ComboBoxItem ci && int.TryParse(ci.Tag?.ToString(), out int mb))
        {
            _settings.Current.PageCacheLimitMb = mb;
            _settings.Save();
        }
    }

    private void RegisterAssociations_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            FileAssociationService.RegisterForCurrentUser();
            UpdateAssociationStatusUi();
            MessageBox.Show("Registered ClearOffice Viewer in Windows 'Open With' for all supported formats.", "File Associations", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Failed to register associations:\n{ex.Message}", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    private void UnregisterAssociations_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            FileAssociationService.UnregisterForCurrentUser();
            UpdateAssociationStatusUi();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Failed to remove associations:\n{ex.Message}", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    private void OpenWindowsDefaultApps_Click(object sender, RoutedEventArgs e)
    {
        try { FileAssociationService.OpenWindowsDefaultAppsSettings(); }
        catch (Exception ex) { MessageBox.Show($"Could not open Windows Settings:\n{ex.Message}", "Error", MessageBoxButton.OK, MessageBoxImage.Warning); }
    }

    private void OpenLogsFolder_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Directory.CreateDirectory(AppLogger.Instance.LogDirectory);
            Process.Start(new ProcessStartInfo("explorer.exe", AppLogger.Instance.LogDirectory) { UseShellExecute = true });
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Unable to open log folder:\n{ex.Message}", "Error", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private void About_Click(object sender, RoutedEventArgs e)
    {
        MessageBox.Show(
            "ClearOffice Viewer 2.0\n\nUnified offline Windows desktop viewer & PDF editor supporting PDF, Word (.doc/.docx), PowerPoint (.ppt/.pptx), Excel/CSV (.xls/.xlsx/.csv), Images (.png/.jpg/.webp/.bmp/.gif), and HTML.",
            "About ClearOffice Viewer",
            MessageBoxButton.OK,
            MessageBoxImage.Information);
    }

    private void NextTabMenu_Click(object sender, RoutedEventArgs e) => CycleTab(1);
    private void PrevTabMenu_Click(object sender, RoutedEventArgs e) => CycleTab(-1);

    private void CycleTab(int delta)
    {
        if (_tabs.Count <= 1) return;
        int next = (_activeTabIndex + delta + _tabs.Count) % _tabs.Count;
        SwitchSection("Reader");
        SwitchToTab(next);
    }

    #endregion

    #region Drag-Drop & Keyboard Shortcuts

    private void Window_DragOver(object sender, DragEventArgs e)
    {
        if (e.Data.GetDataPresent(DataFormats.FileDrop))
        {
            var files = e.Data.GetData(DataFormats.FileDrop) as string[];
            e.Effects = files is { Length: > 0 } && files.Any(FileFormatDetector.IsSupportedExtension)
                ? DragDropEffects.Copy
                : DragDropEffects.None;
        }
        else
        {
            e.Effects = DragDropEffects.None;
        }
        e.Handled = true;
    }

    private async void Window_Drop(object sender, DragEventArgs e)
    {
        if (e.Data.GetData(DataFormats.FileDrop) is string[] files && files.Length > 0)
        {
            var supported = files.Where(FileFormatDetector.IsSupportedExtension).ToList();
            for (int i = 0; i < supported.Count; i++)
                await OpenFileAsync(supported[i], switchToReader: true, forceNewTab: supported.Count > 1);
        }
    }

    private async void Window_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        bool ctrl = (Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control;
        bool shift = (Keyboard.Modifiers & ModifierKeys.Shift) == ModifierKeys.Shift;
        bool isEditingText = Keyboard.FocusedElement is TextBox;

        if (ctrl && e.Key == Key.Tab)
        {
            CycleTab(shift ? -1 : 1);
            e.Handled = true;
            return;
        }

        if (ctrl)
        {
            switch (e.Key)
            {
                case Key.O:
                    OpenDocument_Click(this, new RoutedEventArgs());
                    e.Handled = true;
                    return;
                case Key.S:
                    if (ActiveTab != null && ActiveViewer?.SupportsSave == true)
                        await SaveTabAsync(ActiveTab, saveAs: shift);
                    e.Handled = true;
                    return;
                case Key.P:
                    if (ActiveViewer?.SupportsPrint == true)
                        ActiveViewer.Print();
                    e.Handled = true;
                    return;
                case Key.F:
                    if (ActiveViewer?.SupportsFind == true)
                        ActivateSearchSidebar();
                    e.Handled = true;
                    return;
                case Key.G:
                    FocusPageBox_Click(this, new RoutedEventArgs());
                    e.Handled = true;
                    return;
                case Key.W:
                    if (ActiveTab != null)
                        await CloseTabAsync(_activeTabIndex);
                    e.Handled = true;
                    return;
                case Key.OemPlus:
                case Key.Add:
                    if (!isEditingText)
                    {
                        ActiveViewer?.ZoomIn();
                        e.Handled = true;
                    }
                    return;
                case Key.OemMinus:
                case Key.Subtract:
                    if (!isEditingText)
                    {
                        ActiveViewer?.ZoomOut();
                        e.Handled = true;
                    }
                    return;
                case Key.D0:
                case Key.NumPad0:
                    if (!isEditingText)
                    {
                        if (shift) ResetActiveZoom();
                        else ActiveViewer?.FitPage();
                        e.Handled = true;
                    }
                    return;
                case Key.D1:
                case Key.NumPad1:
                    if (!isEditingText)
                    {
                        ActiveViewer?.SetZoomPercent(100);
                        e.Handled = true;
                    }
                    return;
            }
        }
        else
        {
            switch (e.Key)
            {
                case Key.F5:
                    if (ActiveViewer?.SupportsPresentation == true)
                    {
                        ActiveViewer.StartPresentation();
                        e.Handled = true;
                    }
                    return;
                case Key.F9:
                    ToggleLeftSidebar_Click(this, new RoutedEventArgs());
                    e.Handled = true;
                    return;
                case Key.Escape:
                    if (!isEditingText && _activeReaderSideTab == "Search")
                    {
                        ActiveViewer?.ClearSearch();
                        SwitchReaderSideTab("Thumbs");
                        e.Handled = true;
                    }
                    else if (!isEditingText && _isPropertiesVisible)
                    {
                        _isPropertiesVisible = false;
                        ApplyPropertiesPanelVisibility();
                        e.Handled = true;
                    }
                    return;
                case Key.Delete:
                    if (!isEditingText && ActiveViewer is PdfViewerControl pdfCtrl &&
                        (pdfCtrl.SelectedAnnotation != null || pdfCtrl.SelectedTextEdit != null))
                    {
                        pdfCtrl.DeleteSelectedItem();
                        e.Handled = true;
                    }
                    return;
            }
        }
    }

    private void Window_Closing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        if (_settings.Current.ConfirmBeforeClosingUnsaved && _tabs.Any(t => t.Viewer.HasUnsavedChanges))
        {
            var dirtyTab = _tabs.First(t => t.Viewer.HasUnsavedChanges);
            var res = MessageBox.Show(
                $"'{Path.GetFileName(dirtyTab.FilePath)}' has unsaved PDF edits or annotations. Close anyway without saving?",
                "Unsaved Changes",
                MessageBoxButton.YesNo,
                MessageBoxImage.Warning);
            if (res != MessageBoxResult.Yes)
            {
                e.Cancel = true;
                return;
            }
        }

        foreach (var t in _tabs)
            _history.UpdateLastPosition(t.FilePath, t.Viewer.CurrentPageNumber, t.Viewer.TotalPagesOrSlides);

        SaveLastOpenedDocumentsList();
    }

    private void Window_Closed(object? sender, EventArgs e)
    {
        _openFileCts?.Cancel();
        _openFileCts?.Dispose();
        _thumbCts?.Cancel();
        _thumbCts?.Dispose();
        foreach (var t in _tabs)
            t.Viewer.Dispose();
        _tabs.Clear();
    }

    #endregion

    private static Brush CreateFrozenBrush(string hex, Color fallback)
    {
        Color c = fallback;
        try
        {
            if (ColorConverter.ConvertFromString(hex) is Color parsed) c = parsed;
        }
        catch { }
        var b = new SolidColorBrush(c);
        b.Freeze();
        return b;
    }

    private sealed class OpenDocumentTab(string filePath, SupportedFileKind kind, IViewerControl viewer)
    {
        public string FilePath { get; set; } = filePath;
        public SupportedFileKind Kind { get; } = kind;
        public IViewerControl Viewer { get; } = viewer;
    }

    private sealed record TocDisplayItem(string Title, int PageNumber, int Level)
    {
        public string IndentedTitle => new string(' ', Math.Clamp(Level, 0, 5) * 3) + Title;
        public string PageLabel => PageNumber.ToString();
    }

    private sealed record AnnotationListItem(
        PdfAnnotationModel? Annotation,
        PdfTextEditModel? TextEdit,
        string Title,
        string PageLabel,
        string PreviewText,
        string MetaText,
        Brush ColorBrush);

    private sealed record SearchResultVm(int Index, string HeaderLabel, string MatchTag, string Snippet);

    private sealed class LibraryCardVm
    {
        public string FilePath { get; }
        public string FileName { get; }
        public string FormatBadge { get; }
        public long FileSizeBytes { get; }
        public DateTimeOffset DateUtc { get; }
        public bool IsPinned { get; }

        public string PinGlyph => IsPinned ? "\uE840" : "\uE718";
        public string FormattedSize => FormatBytes(FileSizeBytes);
        public string FormattedDate => DateUtc.ToLocalTime().ToString("MMM d, yyyy");
        public string MetaSummary => $"{FormatBadge} · {FormattedSize}";

        public Brush BadgeBrush { get; }

        public LibraryCardVm(string path, string name, string badge, long size, DateTimeOffset dateUtc, bool pinned)
        {
            FilePath = path;
            FileName = name;
            FormatBadge = badge;
            FileSizeBytes = size;
            DateUtc = dateUtc;
            IsPinned = pinned;

            Color c = badge switch
            {
                "PDF" => Color.FromRgb(0xB9, 0x1C, 0x1C),
                "DOC" or "DOCX" => Color.FromRgb(0x1D, 0x4E, 0xD8),
                "PPT" or "PPTX" => Color.FromRgb(0xC2, 0x41, 0x0C),
                "XLS" or "XLSX" or "CSV" => Color.FromRgb(0x15, 0x80, 0x3D),
                "XML" => Color.FromRgb(0x0E, 0x74, 0x90),
                "IMG" => Color.FromRgb(0x7E, 0x22, 0xCE),
                _ => Color.FromRgb(0x35, 0x6A, 0xC3)
            };
            var b = new SolidColorBrush(c);
            b.Freeze();
            BadgeBrush = b;
        }
    }
}
