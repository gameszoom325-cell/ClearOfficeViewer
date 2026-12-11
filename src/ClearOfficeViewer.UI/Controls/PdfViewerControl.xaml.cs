using System.Globalization;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using ClearOfficeViewer.PdfEngine;

namespace ClearOfficeViewer.UI.Controls;

public enum PdfToolMode
{
    Select = 0,
    Highlight = 1,
    Underline = 2,
    Strikethrough = 3,
    Comment = 4,
    StickyNote = 5,
    TextBox = 6,
    EditText = 7,
    Freehand = 8,
    Rectangle = 9,
    Circle = 10,
    Arrow = 11,
    Eraser = 12
}

public partial class PdfViewerControl : UserControl, IViewerControl
{
    private PdfDocumentSession? _session;
    private readonly List<PageSlot> _pageSlots = [];
    private readonly HashSet<int> _renderingPages = [];
    private readonly List<PdfAnnotationModel> _annotations = [];
    private readonly List<PdfTextEditModel> _textEdits = [];

    private double _zoom = 1.0;
    private int _rotationDegrees;
    private PdfPageLayoutMode _pageLayout = PdfPageLayoutMode.Continuous;
    private DefaultZoomBehavior? _pendingDefaultZoom;
    private int _currentPageNumber = 1;
    private string _selectedText = string.Empty;
    private int _selectedPageIndex = -1;
    private Rect _selectedNormRect = Rect.Empty;
    private IReadOnlyList<PdfSearchMatch> _searchMatches = [];
    private int _activeMatchIndex = -1;

    private PdfToolMode _activeTool = PdfToolMode.Select;
    private string _activeColorHex = "#FDE047";
    private double _activeOpacity = 0.85;
    private string _authorName = Environment.UserName;
    private PdfAnnotationModel? _selectedAnnotation;
    private PdfTextEditModel? _selectedTextEdit;
    private bool _hasUnsavedChanges;
    private int _unsavedChangeCount;

    private CancellationTokenSource? _renderCts;
    private bool _isRenderLoopRunning;
    private bool _renderDirty;
    private bool _isPanning;
    private Point _panLastMousePos;
    private bool _disposed;

    public event EventHandler? StatusChanged;
    public event EventHandler? AnnotationsChanged;
    public event EventHandler? SelectionChanged;
    public event EventHandler? FindRequested;

    public string StatusPrimaryText
    {
        get
        {
            if (_session == null) return "No PDF loaded";
            if (_hasUnsavedChanges) return $"Unsaved edits ({_unsavedChangeCount})";
            return $"Ready — {_session.PageCount} pages loaded";
        }
    }

    public double ZoomPercent => Math.Round(_zoom * 100.0);
    public int CurrentPageNumber => _currentPageNumber;
    public int TotalPagesOrSlides => _session?.PageCount ?? 0;

    public bool SupportsFind => true;
    public bool SupportsPrint => true;
    public bool SupportsPresentation => false;
    public bool SupportsSave => _session != null;
    public bool SupportsRotate => _session != null;
    public bool SupportsPageLayout => _session != null;
    public bool SupportsAnnotations => _session != null;
    public bool HasUnsavedChanges => _hasUnsavedChanges;
    public int UnsavedChangeCount => _unsavedChangeCount;

    public PdfPageLayoutMode PageLayout
    {
        get => _pageLayout;
        set
        {
            if (_pageLayout == value) return;
            _pageLayout = value;
            RebuildLayoutArrangement();
            QueueVisibleRender(cancelExisting: true);
            RaiseStatusChanged();
        }
    }

    public PdfToolMode ActiveTool
    {
        get => _activeTool;
        set
        {
            _activeTool = value;
            UpdateOverlayCursors();
        }
    }

    public string ActiveColorHex
    {
        get => _activeColorHex;
        set => _activeColorHex = value;
    }

    public double ActiveOpacity
    {
        get => _activeOpacity;
        set => _activeOpacity = Math.Clamp(value, 0.2, 1.0);
    }

    public string AuthorName
    {
        get => _authorName;
        set => _authorName = string.IsNullOrWhiteSpace(value) ? Environment.UserName : value.Trim();
    }

    public IReadOnlyList<PdfAnnotationModel> Annotations => _annotations;
    public IReadOnlyList<PdfTextEditModel> TextEdits => _textEdits;
    public PdfAnnotationModel? SelectedAnnotation => _selectedAnnotation;
    public PdfTextEditModel? SelectedTextEdit => _selectedTextEdit;

    public PdfViewerControl()
    {
        InitializeComponent();
        SizeChanged += OnControlSizeChanged;
        MainScrollViewer.PreviewMouseDown += MainScrollViewer_PreviewMouseDown;
        MainScrollViewer.PreviewMouseMove += MainScrollViewer_PreviewMouseMove;
        MainScrollViewer.PreviewMouseUp += MainScrollViewer_PreviewMouseUp;
    }

    private void OnControlSizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (_disposed) return;
        if (_pendingDefaultZoom.HasValue && MainScrollViewer.ActualWidth > 120)
        {
            var dz = _pendingDefaultZoom.Value;
            _pendingDefaultZoom = null;
            ApplyDefaultZoom(dz);
            return;
        }
        QueueVisibleRender(cancelExisting: false);
    }

    public async Task LoadAsync(
        string filePath,
        DefaultZoomBehavior defaultZoom,
        CancellationToken ct = default,
        PdfPageLayoutMode initialLayout = PdfPageLayoutMode.Continuous,
        int initialPage = 1)
    {
        UnloadSession();

        _session = await PdfDocumentSession.OpenAsync(filePath, password: null, ct);
        if (_disposed || ct.IsCancellationRequested)
        {
            UnloadSession();
            return;
        }

        _pageLayout = initialLayout;
        _rotationDegrees = 0;
        _currentPageNumber = Math.Clamp(initialPage, 1, Math.Max(1, _session.PageCount));
        _selectedText = string.Empty;
        _selectedPageIndex = -1;
        _selectedNormRect = Rect.Empty;
        _searchMatches = [];
        _activeMatchIndex = -1;
        _hasUnsavedChanges = false;
        _unsavedChangeCount = 0;

        _annotations.AddRange(_session.LoadAnnotations());

        BuildPageSlots();

        if (MainScrollViewer.ActualWidth > 120)
        {
            _pendingDefaultZoom = null;
            ApplyDefaultZoom(defaultZoom);
        }
        else
        {
            _pendingDefaultZoom = defaultZoom;
            SetZoomPercent(100);
        }

        if (_currentPageNumber > 1)
            GoToPage(_currentPageNumber);

        CheckAndShowOcrBannerIfNeeded(_currentPageNumber - 1);
        RaiseStatusChanged();
        AnnotationsChanged?.Invoke(this, EventArgs.Empty);
    }

    private void ApplyDefaultZoom(DefaultZoomBehavior defaultZoom)
    {
        switch (defaultZoom)
        {
            case DefaultZoomBehavior.FitPage:
                FitPage();
                break;
            case DefaultZoomBehavior.ActualSize:
                SetZoomPercent(100);
                break;
            default:
                FitWidth();
                break;
        }
    }

    private void BuildPageSlots()
    {
        PagesPanel.Children.Clear();
        _pageSlots.Clear();
        if (_session == null) return;

        foreach (var meta in _session.Pages)
        {
            var image = new Image
            {
                Stretch = Stretch.Fill,
                SnapsToDevicePixels = true,
                UseLayoutRounding = true
            };
            RenderOptions.SetBitmapScalingMode(image, BitmapScalingMode.Fant);

            var tileImage = new Image
            {
                Stretch = Stretch.Fill,
                SnapsToDevicePixels = true,
                UseLayoutRounding = true,
                IsHitTestVisible = false,
                Visibility = Visibility.Collapsed
            };
            RenderOptions.SetBitmapScalingMode(tileImage, BitmapScalingMode.Fant);

            var tileCanvas = new Canvas
            {
                IsHitTestVisible = false,
                ClipToBounds = true
            };
            tileCanvas.Children.Add(tileImage);

            var overlayCanvas = new Canvas
            {
                Background = Brushes.Transparent,
                IsHitTestVisible = true,
                Cursor = GetCursorForTool(_activeTool)
            };

            var grid = new Grid();
            grid.Children.Add(image);
            grid.Children.Add(tileCanvas);
            grid.Children.Add(overlayCanvas);

            var border = new Border
            {
                Background = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromRgb(197, 198, 200)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(1),
                Margin = new Thickness(0, 0, 0, 16),
                Child = grid
            };

            var slot = new PageSlot(meta, border, image, tileCanvas, tileImage, overlayCanvas);
            AttachInteractionHandlers(slot);
            _pageSlots.Add(slot);
        }

        RebuildLayoutArrangement();
        ApplyZoomToSlots();
    }

    private void RebuildLayoutArrangement()
    {
        PagesPanel.Children.Clear();
        if (_pageSlots.Count == 0) return;

        int curIdx = Math.Clamp(_currentPageNumber - 1, 0, _pageSlots.Count - 1);

        switch (_pageLayout)
        {
            case PdfPageLayoutMode.SinglePage:
            {
                DetachFromParent(_pageSlots[curIdx].Border);
                _pageSlots[curIdx].Border.Margin = new Thickness(0, 0, 0, 16);
                PagesPanel.Children.Add(_pageSlots[curIdx].Border);
                break;
            }
            case PdfPageLayoutMode.TwoPage:
            {
                int leftIdx = curIdx % 2 == 0 ? curIdx : curIdx - 1;
                var row = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center };
                DetachFromParent(_pageSlots[leftIdx].Border);
                _pageSlots[leftIdx].Border.Margin = new Thickness(0, 0, 12, 16);
                row.Children.Add(_pageSlots[leftIdx].Border);

                if (leftIdx + 1 < _pageSlots.Count)
                {
                    DetachFromParent(_pageSlots[leftIdx + 1].Border);
                    _pageSlots[leftIdx + 1].Border.Margin = new Thickness(0, 0, 0, 16);
                    row.Children.Add(_pageSlots[leftIdx + 1].Border);
                }
                PagesPanel.Children.Add(row);
                break;
            }
            case PdfPageLayoutMode.TwoPageContinuous:
            {
                for (int i = 0; i < _pageSlots.Count; i += 2)
                {
                    var row = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center };
                    DetachFromParent(_pageSlots[i].Border);
                    _pageSlots[i].Border.Margin = new Thickness(0, 0, i + 1 < _pageSlots.Count ? 12 : 0, 16);
                    row.Children.Add(_pageSlots[i].Border);

                    if (i + 1 < _pageSlots.Count)
                    {
                        DetachFromParent(_pageSlots[i + 1].Border);
                        _pageSlots[i + 1].Border.Margin = new Thickness(0, 0, 0, 16);
                        row.Children.Add(_pageSlots[i + 1].Border);
                    }
                    PagesPanel.Children.Add(row);
                }
                break;
            }
            default: // Continuous
            {
                foreach (var slot in _pageSlots)
                {
                    DetachFromParent(slot.Border);
                    slot.Border.Margin = new Thickness(0, 0, 0, 16);
                    PagesPanel.Children.Add(slot.Border);
                }
                break;
            }
        }
    }

    private static void DetachFromParent(FrameworkElement el)
    {
        if (el.Parent is Panel p)
            p.Children.Remove(el);
    }

    private void UpdateOverlayCursors()
    {
        var c = GetCursorForTool(_activeTool);
        foreach (var slot in _pageSlots)
            slot.Overlay.Cursor = c;
    }

    private static Cursor GetCursorForTool(PdfToolMode tool) => tool switch
    {
        PdfToolMode.Select or PdfToolMode.Highlight or PdfToolMode.Underline or PdfToolMode.Strikethrough => Cursors.IBeam,
        PdfToolMode.Freehand or PdfToolMode.Rectangle or PdfToolMode.Circle or PdfToolMode.Arrow or PdfToolMode.TextBox or PdfToolMode.EditText => Cursors.Cross,
        PdfToolMode.StickyNote or PdfToolMode.Comment or PdfToolMode.Eraser => Cursors.Hand,
        _ => Cursors.Arrow
    };

    private void AttachInteractionHandlers(PageSlot slot)
    {
        Point? dragStart = null;
        List<Point>? freehandPoints = null;

        slot.Overlay.MouseLeftButtonDown += (_, e) =>
        {
            Focus();
            Point pt = e.GetPosition(slot.Overlay);
            Point normPt = ToUnrotatedNormalizedPoint(pt, slot);

            if (_activeTool == PdfToolMode.Eraser)
            {
                TryEraseAt(slot.Meta.PageIndex, normPt);
                e.Handled = true;
                return;
            }

            if (_activeTool is PdfToolMode.StickyNote or PdfToolMode.Comment)
            {
                PlaceStickyNoteOrComment(slot.Meta.PageIndex, normPt, _activeTool == PdfToolMode.Comment ? PdfAnnotationKind.Comment : PdfAnnotationKind.StickyNote);
                e.Handled = true;
                return;
            }

            if (_activeTool == PdfToolMode.Select)
            {
                // Check if user clicked an existing text edit or annotation first
                if (TrySelectItemAt(slot.Meta.PageIndex, normPt))
                {
                    e.Handled = true;
                    return;
                }
            }

            dragStart = pt;
            if (_activeTool == PdfToolMode.Freehand)
                freehandPoints = [normPt];

            slot.Overlay.CaptureMouse();
            ClearAllSelections();
            e.Handled = true;
        };

        slot.Overlay.MouseMove += (_, e) =>
        {
            if (dragStart == null || !slot.Overlay.IsMouseCaptured || _session == null)
                return;

            Point cur = e.GetPosition(slot.Overlay);
            if (_activeTool == PdfToolMode.Freehand && freehandPoints != null)
            {
                Point normCur = ToUnrotatedNormalizedPoint(cur, slot);
                if (freehandPoints.Count == 0 || (Math.Abs(normCur.X - freehandPoints[^1].X) > 0.002 || Math.Abs(normCur.Y - freehandPoints[^1].Y) > 0.002))
                {
                    freehandPoints.Add(normCur);
                    slot.ActiveStrokePreview = freehandPoints;
                    RedrawOverlays(slot);
                }
                return;
            }

            slot.ActiveShapeToolPreview = _activeTool;
            slot.ActiveDragStart = dragStart.Value;
            slot.ActiveDragEnd = cur;
            UpdateSelectionVisual(slot, dragStart.Value, cur);
        };

        slot.Overlay.MouseLeftButtonUp += (_, e) =>
        {
            if (dragStart == null) return;
            Point end = e.GetPosition(slot.Overlay);
            slot.Overlay.ReleaseMouseCapture();

            slot.ActiveShapeToolPreview = null;
            slot.ActiveStrokePreview = null;

            FinalizeInteraction(slot, dragStart.Value, end, freehandPoints);
            dragStart = null;
            freehandPoints = null;
        };
    }

    private void FinalizeInteraction(PageSlot slot, Point p1, Point p2, List<Point>? freehandPoints)
    {
        if (_session == null) return;

        if (_activeTool == PdfToolMode.Freehand && freehandPoints is { Count: >= 2 })
        {
            var anno = new PdfAnnotationModel
            {
                PageIndex = slot.Meta.PageIndex,
                Kind = PdfAnnotationKind.Freehand,
                ColorHex = _activeColorHex,
                Opacity = 1.0,
                Author = _authorName,
                NormalizedInkPaths = [new List<Point>(freehandPoints)]
            };
            AddAnnotation(anno);
            RedrawOverlays(slot);
            return;
        }

        double dist = Math.Max(Math.Abs(p2.X - p1.X), Math.Abs(p2.Y - p1.Y));
        Rect normRect = ToUnrotatedNormalizedRect(p1, p2, slot);

        switch (_activeTool)
        {
            case PdfToolMode.Select:
                if (dist < 4)
                {
                    ClearAllSelections();
                    return;
                }
                UpdateSelectionVisual(slot, p1, p2);
                _selectedPageIndex = slot.Meta.PageIndex;
                _selectedNormRect = slot.SelectionRect;
                _selectedText = _session.GetSelectedText(slot.Meta.PageIndex, slot.SelectionRect);
                if (string.IsNullOrWhiteSpace(_selectedText) && _session.IsPageScannedOrImageOnly(slot.Meta.PageIndex))
                {
                    ScannedOcrBanner.Visibility = Visibility.Visible;
                }
                break;

            case PdfToolMode.Highlight:
            case PdfToolMode.Underline:
            case PdfToolMode.Strikethrough:
                if (dist < 4) return;
                CreateTextMarkupAnnotation(slot.Meta.PageIndex, normRect, _activeTool switch
                {
                    PdfToolMode.Underline => PdfAnnotationKind.Underline,
                    PdfToolMode.Strikethrough => PdfAnnotationKind.Strikethrough,
                    _ => PdfAnnotationKind.Highlight
                });
                slot.SelectionRect = Rect.Empty;
                break;

            case PdfToolMode.Rectangle:
            case PdfToolMode.Circle:
            case PdfToolMode.Arrow:
                if (dist < 6) return;
                var kind = _activeTool switch
                {
                    PdfToolMode.Circle => PdfAnnotationKind.Circle,
                    PdfToolMode.Arrow => PdfAnnotationKind.Arrow,
                    _ => PdfAnnotationKind.Rectangle
                };
                var shapeAnno = new PdfAnnotationModel
                {
                    PageIndex = slot.Meta.PageIndex,
                    Kind = kind,
                    ColorHex = _activeColorHex,
                    Opacity = 1.0,
                    Author = _authorName,
                    NormalizedRects = [normRect]
                };
                if (kind == PdfAnnotationKind.Arrow)
                {
                    shapeAnno.NormalizedInkPaths =
                    [
                        [ToUnrotatedNormalizedPoint(p1, slot), ToUnrotatedNormalizedPoint(p2, slot)]
                    ];
                }
                AddAnnotation(shapeAnno);
                slot.SelectionRect = Rect.Empty;
                break;

            case PdfToolMode.TextBox:
            {
                Rect boxRect = dist < 10
                    ? new Rect(Math.Clamp(normRect.X, 0.02, 0.72), Math.Clamp(normRect.Y, 0.02, 0.90), 0.25, 0.06)
                    : normRect;
                var tbAnno = new PdfAnnotationModel
                {
                    PageIndex = slot.Meta.PageIndex,
                    Kind = PdfAnnotationKind.TextBox,
                    ColorHex = "#191C1E",
                    Opacity = 1.0,
                    Author = _authorName,
                    Contents = "New text note",
                    FontSizePt = 12,
                    NormalizedRects = [boxRect]
                };
                AddAnnotation(tbAnno);
                slot.SelectionRect = Rect.Empty;
                break;
            }

            case PdfToolMode.EditText:
                HandlePdfTextEditGesture(slot, p1, p2, dist, normRect);
                slot.SelectionRect = Rect.Empty;
                break;
        }

        RedrawOverlays(slot);
    }

    private void HandlePdfTextEditGesture(PageSlot slot, Point p1, Point p2, double dist, Rect normRect)
    {
        if (_session == null) return;

        // First check if clicking an existing PdfTextEditModel to edit/move it
        Point clickPt = ToUnrotatedNormalizedPoint(p2, slot);
        var existingEdit = _textEdits.LastOrDefault(te => te.PageIndex == slot.Meta.PageIndex && te.NormalizedBounds.Contains(clickPt));
        if (existingEdit != null)
        {
            SelectTextEdit(existingEdit);
            return;
        }

        var words = _session.GetPageWords(slot.Meta.PageIndex);
        if (words.Count == 0 && _session.IsPageScannedOrImageOnly(slot.Meta.PageIndex))
        {
            ScannedOcrBanner.Visibility = Visibility.Visible;
        }

        IReadOnlyList<PdfWordBox> hitWords;
        if (dist < 6)
        {
            // Single click: find word or line near click
            var hit = words.FirstOrDefault(w => new Rect(w.NormX - 0.005, w.NormY - 0.005, w.NormWidth + 0.01, w.NormHeight + 0.01).Contains(clickPt));
            hitWords = hit != null
                ? words.Where(w => Math.Abs(w.NormY - hit.NormY) <= Math.Max(hit.NormHeight * 0.6, 0.008)).ToList()
                : [];
        }
        else
        {
            hitWords = _session.GetWordsIntersecting(slot.Meta.PageIndex, normRect);
        }

        if (hitWords.Count > 0)
        {
            // Union bounding box of the selected existing PDF words
            double minX = hitWords.Min(w => w.NormX);
            double minY = hitWords.Min(w => w.NormY);
            double maxX = hitWords.Max(w => w.NormX + w.NormWidth);
            double maxY = hitWords.Max(w => w.NormY + w.NormHeight);
            string origText = string.Join(' ', hitWords.Select(w => w.Text));
            double avgFontPt = hitWords.Average(w => w.FontSizePt);

            var edit = new PdfTextEditModel
            {
                PageIndex = slot.Meta.PageIndex,
                NormalizedBounds = new Rect(minX, minY, Math.Max(0.03, maxX - minX), Math.Max(0.015, maxY - minY)),
                OriginalText = origText,
                NewText = origText,
                FontSizePt = Math.Clamp(Math.Round(avgFontPt, 1), 7, 48),
                ColorHex = "#191C1E",
                BackgroundHex = "#FFFFFF",
                IsReplacement = true,
                Author = _authorName
            };
            _textEdits.Add(edit);
            MarkDirty();
            SelectTextEdit(edit);
        }
        else
        {
            // Insert new text at selected position
            Rect newBounds = dist < 10
                ? new Rect(Math.Clamp(clickPt.X, 0.02, 0.72), Math.Clamp(clickPt.Y, 0.02, 0.90), 0.26, 0.04)
                : normRect;
            var edit = new PdfTextEditModel
            {
                PageIndex = slot.Meta.PageIndex,
                NormalizedBounds = newBounds,
                OriginalText = string.Empty,
                NewText = "New PDF Text",
                FontSizePt = 12,
                ColorHex = "#191C1E",
                BackgroundHex = "Transparent",
                IsReplacement = false,
                Author = _authorName
            };
            _textEdits.Add(edit);
            MarkDirty();
            SelectTextEdit(edit);
        }
    }

    private void CreateTextMarkupAnnotation(int pageIndex, Rect normRect, PdfAnnotationKind kind)
    {
        if (_session == null) return;
        var words = _session.GetWordsIntersecting(pageIndex, normRect);
        var rects = new List<Rect>();
        string quoted = string.Empty;

        if (words.Count > 0)
        {
            // Group words by line so multi-line highlights stay tidy
            var lines = new List<List<PdfWordBox>>();
            foreach (var w in words)
            {
                if (lines.Count == 0 || Math.Abs(w.NormY - lines[^1][0].NormY) > Math.Max(w.NormHeight * 0.65, 0.01))
                    lines.Add([w]);
                else
                    lines[^1].Add(w);
            }
            foreach (var line in lines)
            {
                double lx = line.Min(w => w.NormX);
                double ly = line.Min(w => w.NormY);
                double rx = line.Max(w => w.NormX + w.NormWidth);
                double by = line.Max(w => w.NormY + w.NormHeight);
                rects.Add(new Rect(lx, ly, Math.Max(0.005, rx - lx), Math.Max(0.005, by - ly)));
            }
            quoted = string.Join(' ', words.Select(w => w.Text));
        }
        else
        {
            rects.Add(normRect);
        }

        var anno = new PdfAnnotationModel
        {
            PageIndex = pageIndex,
            Kind = kind,
            ColorHex = _activeColorHex,
            Opacity = _activeOpacity,
            Author = _authorName,
            QuotedText = quoted,
            NormalizedRects = rects
        };
        AddAnnotation(anno);
    }

    private void PlaceStickyNoteOrComment(int pageIndex, Point normPt, PdfAnnotationKind kind)
    {
        var rect = new Rect(Math.Clamp(normPt.X - 0.015, 0, 0.95), Math.Clamp(normPt.Y - 0.015, 0, 0.95), 0.035, 0.035);
        var anno = new PdfAnnotationModel
        {
            PageIndex = pageIndex,
            Kind = kind,
            ColorHex = _activeColorHex == "#FDE047" ? "#FDBA74" : _activeColorHex,
            Opacity = 1.0,
            Author = _authorName,
            Contents = kind == PdfAnnotationKind.StickyNote ? "Sticky note" : "Comment",
            NormalizedRects = [rect]
        };
        AddAnnotation(anno);
        if (pageIndex >= 0 && pageIndex < _pageSlots.Count)
            RedrawOverlays(_pageSlots[pageIndex]);
    }

    private bool TrySelectItemAt(int pageIndex, Point normPt)
    {
        var hitEdit = _textEdits.LastOrDefault(te => te.PageIndex == pageIndex && te.NormalizedBounds.Contains(normPt));
        if (hitEdit != null)
        {
            SelectTextEdit(hitEdit);
            return true;
        }

        var hitAnno = _annotations.LastOrDefault(a => a.PageIndex == pageIndex && HitTestAnnotation(a, normPt));
        if (hitAnno != null)
        {
            SelectAnnotation(hitAnno);
            return true;
        }

        if (_selectedAnnotation != null || _selectedTextEdit != null)
        {
            _selectedAnnotation = null;
            _selectedTextEdit = null;
            SelectionChanged?.Invoke(this, EventArgs.Empty);
            RedrawAllOverlays();
        }
        return false;
    }

    private void TryEraseAt(int pageIndex, Point normPt)
    {
        var hitEdit = _textEdits.LastOrDefault(te => te.PageIndex == pageIndex && te.NormalizedBounds.Contains(normPt));
        if (hitEdit != null)
        {
            _textEdits.Remove(hitEdit);
            if (_selectedTextEdit == hitEdit) _selectedTextEdit = null;
            MarkDirty();
            RedrawOverlays(_pageSlots[pageIndex]);
            AnnotationsChanged?.Invoke(this, EventArgs.Empty);
            SelectionChanged?.Invoke(this, EventArgs.Empty);
            return;
        }

        var hitAnno = _annotations.LastOrDefault(a => a.PageIndex == pageIndex && HitTestAnnotation(a, normPt));
        if (hitAnno != null)
        {
            _annotations.Remove(hitAnno);
            if (_selectedAnnotation == hitAnno) _selectedAnnotation = null;
            MarkDirty();
            RedrawOverlays(_pageSlots[pageIndex]);
            AnnotationsChanged?.Invoke(this, EventArgs.Empty);
            SelectionChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    private static bool HitTestAnnotation(PdfAnnotationModel anno, Point normPt)
    {
        foreach (var r in anno.NormalizedRects)
        {
            var expanded = new Rect(r.X - 0.008, r.Y - 0.008, r.Width + 0.016, r.Height + 0.016);
            if (expanded.Contains(normPt)) return true;
        }
        foreach (var stroke in anno.NormalizedInkPaths)
        {
            foreach (var p in stroke)
            {
                if (Math.Abs(p.X - normPt.X) < 0.015 && Math.Abs(p.Y - normPt.Y) < 0.015)
                    return true;
            }
        }
        return false;
    }

    private void AddAnnotation(PdfAnnotationModel anno)
    {
        _annotations.Add(anno);
        _selectedAnnotation = anno;
        _selectedTextEdit = null;
        MarkDirty();
        AnnotationsChanged?.Invoke(this, EventArgs.Empty);
        SelectionChanged?.Invoke(this, EventArgs.Empty);
    }

    public void SelectAnnotation(PdfAnnotationModel? anno)
    {
        _selectedAnnotation = anno;
        _selectedTextEdit = null;
        if (anno != null)
            GoToPage(anno.PageIndex + 1);
        RedrawAllOverlays();
        SelectionChanged?.Invoke(this, EventArgs.Empty);
    }

    public void SelectTextEdit(PdfTextEditModel? edit)
    {
        _selectedTextEdit = edit;
        _selectedAnnotation = null;
        if (edit != null)
            GoToPage(edit.PageIndex + 1);
        RedrawAllOverlays();
        SelectionChanged?.Invoke(this, EventArgs.Empty);
    }

    public void UpdateSelectedAnnotation(string? colorHex = null, double? opacity = null, string? contents = null, double? fontSizePt = null)
    {
        if (_selectedAnnotation == null) return;
        if (!string.IsNullOrWhiteSpace(colorHex)) _selectedAnnotation.ColorHex = colorHex;
        if (opacity.HasValue) _selectedAnnotation.Opacity = Math.Clamp(opacity.Value, 0.2, 1.0);
        if (contents != null) _selectedAnnotation.Contents = contents;
        if (fontSizePt.HasValue) _selectedAnnotation.FontSizePt = Math.Clamp(fontSizePt.Value, 6, 72);
        _selectedAnnotation.IsModified = true;
        _selectedAnnotation.ModifiedUtc = DateTimeOffset.UtcNow;
        MarkDirty();
        RedrawAllOverlays();
        AnnotationsChanged?.Invoke(this, EventArgs.Empty);
    }

    public void UpdateSelectedTextEdit(string? newText = null, double? fontSizePt = null, string? colorHex = null, Rect? normalizedBounds = null)
    {
        if (_selectedTextEdit == null) return;
        if (newText != null) _selectedTextEdit.NewText = newText;
        if (fontSizePt.HasValue) _selectedTextEdit.FontSizePt = Math.Clamp(fontSizePt.Value, 6, 72);
        if (!string.IsNullOrWhiteSpace(colorHex)) _selectedTextEdit.ColorHex = colorHex;
        if (normalizedBounds.HasValue) _selectedTextEdit.NormalizedBounds = normalizedBounds.Value;
        _selectedTextEdit.ModifiedUtc = DateTimeOffset.UtcNow;
        MarkDirty();
        RedrawAllOverlays();
        AnnotationsChanged?.Invoke(this, EventArgs.Empty);
    }

    public void DeleteSelectedItem()
    {
        if (_selectedAnnotation != null)
        {
            _annotations.Remove(_selectedAnnotation);
            _selectedAnnotation = null;
            MarkDirty();
            RedrawAllOverlays();
            AnnotationsChanged?.Invoke(this, EventArgs.Empty);
            SelectionChanged?.Invoke(this, EventArgs.Empty);
        }
        else if (_selectedTextEdit != null)
        {
            _textEdits.Remove(_selectedTextEdit);
            _selectedTextEdit = null;
            MarkDirty();
            RedrawAllOverlays();
            AnnotationsChanged?.Invoke(this, EventArgs.Empty);
            SelectionChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    private void MarkDirty()
    {
        _hasUnsavedChanges = true;
        _unsavedChangeCount++;
        RaiseStatusChanged();
    }

    public async Task SaveAsync(string? outputPath = null, CancellationToken ct = default)
    {
        if (_session == null) return;
        string targetPath = string.IsNullOrWhiteSpace(outputPath) ? _session.FilePath : System.IO.Path.GetFullPath(outputPath);

        int savedPage = _currentPageNumber;
        double savedZoom = _zoom;
        var savedLayout = _pageLayout;

        await _session.SaveEditedPdfAsync(targetPath, _annotations, _textEdits, ct);

        // Reload session cleanly so Windows.Data.Pdf & PdfPig reflect saved edits & annotations
        _textEdits.Clear();
        _selectedAnnotation = null;
        _selectedTextEdit = null;
        _hasUnsavedChanges = false;
        _unsavedChangeCount = 0;

        await LoadAsync(targetPath, DefaultZoomBehavior.ActualSize, ct, savedLayout, savedPage);
        SetZoomPercent(savedZoom * 100.0);
        RaiseStatusChanged();
        AnnotationsChanged?.Invoke(this, EventArgs.Empty);
        SelectionChanged?.Invoke(this, EventArgs.Empty);
    }

    public IReadOnlyList<PdfOutlineItem> GetOutline() => _session?.GetOutline() ?? [];

    public async Task<BitmapSource?> RenderThumbnailAsync(int pageIndex, CancellationToken ct = default)
    {
        if (_session == null || pageIndex < 0 || pageIndex >= _session.PageCount)
            return null;
        try
        {
            return await _session.RenderPageAsync(pageIndex, 160, ct);
        }
        catch
        {
            return null;
        }
    }

    public ViewerDocumentInfo GetDocumentInfo()
    {
        if (_session == null)
            return new ViewerDocumentInfo("PDF", "—", "—", 0, 0);

        var curMeta = _pageSlots[Math.Clamp(_currentPageNumber - 1, 0, _pageSlots.Count - 1)].Meta;
        double wIn = curMeta.WidthDip / 72.0;
        double hIn = curMeta.HeightDip / 72.0;
        string dims = string.Create(CultureInfo.InvariantCulture, $"{wIn:0.0} × {hIn:0.0} in");
        bool hasText = _session.GetPageWords(_currentPageNumber - 1).Count > 0;
        bool isScanned = !hasText && _session.IsPageScannedOrImageOnly(_currentPageNumber - 1);

        return new ViewerDocumentInfo(
            "PDF",
            dims,
            $"{_session.PdfVersion} (ISO 32000)",
            _session.FileSizeBytes,
            _session.PageCount,
            isScanned);
    }

    private void ClearAllSelections()
    {
        _selectedText = string.Empty;
        _selectedPageIndex = -1;
        _selectedNormRect = Rect.Empty;
        foreach (var slot in _pageSlots)
        {
            slot.SelectionRect = Rect.Empty;
            RedrawOverlays(slot);
        }
    }

    private void UpdateSelectionVisual(PageSlot slot, Point p1, Point p2)
    {
        slot.SelectionRect = ToUnrotatedNormalizedRect(p1, p2, slot);
        RedrawOverlays(slot);
    }

    private Point ToUnrotatedNormalizedPoint(Point p, PageSlot slot)
    {
        double w = Math.Max(1, slot.Overlay.ActualWidth);
        double h = Math.Max(1, slot.Overlay.ActualHeight);
        double nx = Math.Clamp(p.X / w, 0, 1);
        double ny = Math.Clamp(p.Y / h, 0, 1);
        return (_rotationDegrees % 360) switch
        {
            90 => new Point(ny, 1.0 - nx),
            180 => new Point(1.0 - nx, 1.0 - ny),
            270 => new Point(1.0 - ny, nx),
            _ => new Point(nx, ny)
        };
    }

    private Rect ToUnrotatedNormalizedRect(Point p1, Point p2, PageSlot slot)
    {
        Point u1 = ToUnrotatedNormalizedPoint(p1, slot);
        Point u2 = ToUnrotatedNormalizedPoint(p2, slot);
        double x = Math.Min(u1.X, u2.X);
        double y = Math.Min(u1.Y, u2.Y);
        double rw = Math.Max(0.002, Math.Abs(u2.X - u1.X));
        double rh = Math.Max(0.002, Math.Abs(u2.Y - u1.Y));
        return new Rect(x, y, Math.Min(rw, 1.0 - x), Math.Min(rh, 1.0 - y));
    }

    private Rect NormToDisplayPixelRect(Rect norm, double pw, double ph)
    {
        double x = norm.X, y = norm.Y, w = norm.Width, h = norm.Height;
        return (_rotationDegrees % 360) switch
        {
            90 => new Rect((1.0 - (y + h)) * pw, x * ph, h * pw, w * ph),
            180 => new Rect((1.0 - (x + w)) * pw, (1.0 - (y + h)) * ph, w * pw, h * ph),
            270 => new Rect(y * pw, (1.0 - (x + w)) * ph, h * pw, w * ph),
            _ => new Rect(x * pw, y * ph, w * pw, h * ph)
        };
    }

    private Point NormToDisplayPixelPoint(Point norm, double pw, double ph)
    {
        return (_rotationDegrees % 360) switch
        {
            90 => new Point((1.0 - norm.Y) * pw, norm.X * ph),
            180 => new Point((1.0 - norm.X) * pw, (1.0 - norm.Y) * ph),
            270 => new Point(norm.Y * pw, (1.0 - norm.X) * ph),
            _ => new Point(norm.X * pw, norm.Y * ph)
        };
    }

    private void RedrawAllOverlays()
    {
        foreach (var slot in _pageSlots)
            RedrawOverlays(slot);
    }

    private void RedrawOverlays(PageSlot slot)
    {
        slot.Overlay.Children.Clear();
        double pw = slot.Border.Width;
        double ph = slot.Border.Height;
        if (double.IsNaN(pw) || double.IsNaN(ph) || pw <= 0 || ph <= 0)
            return;

        // 1. Saved & pending annotations
        foreach (var anno in _annotations)
        {
            if (anno.PageIndex != slot.Meta.PageIndex) continue;
            bool isSelected = ReferenceEquals(anno, _selectedAnnotation);
            DrawAnnotationOnCanvas(slot.Overlay, anno, pw, ph, isSelected);
        }

        // 2. Pending PDF text edits (live preview of replaced / added text!)
        foreach (var edit in _textEdits)
        {
            if (edit.PageIndex != slot.Meta.PageIndex) continue;
            bool isSelected = ReferenceEquals(edit, _selectedTextEdit);
            var px = NormToDisplayPixelRect(edit.NormalizedBounds, pw, ph);

            var bg = edit.IsReplacement
                ? new SolidColorBrush(ParseColor(edit.BackgroundHex, Colors.White))
                : new SolidColorBrush(Color.FromArgb(210, 255, 255, 255));

            var border = new Border
            {
                MinWidth = Math.Max(24, px.Width),
                MinHeight = Math.Max(16, px.Height),
                Background = bg,
                BorderBrush = new SolidColorBrush(isSelected ? Color.FromRgb(53, 106, 195) : Color.FromArgb(140, 53, 106, 195)),
                BorderThickness = new Thickness(isSelected ? 1.8 : 1),
                Padding = new Thickness(2, 0, 4, 0),
                Child = new TextBlock
                {
                    Text = edit.NewText,
                    FontFamily = new FontFamily("Segoe UI, Arial"),
                    FontSize = Math.Max(6, edit.FontSizePt * _zoom),
                    Foreground = new SolidColorBrush(ParseColor(edit.ColorHex, Color.FromRgb(25, 28, 30))),
                    TextWrapping = TextWrapping.Wrap
                }
            };
            Canvas.SetLeft(border, px.X);
            Canvas.SetTop(border, px.Y);
            slot.Overlay.Children.Add(border);
        }

        // 3. Search highlights
        if (_searchMatches.Count > 0)
        {
            for (int mIdx = 0; mIdx < _searchMatches.Count; mIdx++)
            {
                var match = _searchMatches[mIdx];
                if (match.PageIndex != slot.Meta.PageIndex) continue;

                bool isActive = mIdx == _activeMatchIndex;
                var fill = isActive
                    ? new SolidColorBrush(Color.FromArgb(140, 253, 186, 116))
                    : new SolidColorBrush(Color.FromArgb(115, 253, 224, 71));

                foreach (var box in match.Boxes)
                {
                    var pxRect = NormToDisplayPixelRect(new Rect(box.NormX, box.NormY, box.NormWidth, box.NormHeight), pw, ph);
                    var rect = new Rectangle
                    {
                        Width = Math.Max(2, pxRect.Width),
                        Height = Math.Max(2, pxRect.Height),
                        Fill = fill,
                        Stroke = isActive ? new SolidColorBrush(Color.FromRgb(53, 106, 195)) : null,
                        StrokeThickness = isActive ? 1.5 : 0
                    };
                    Canvas.SetLeft(rect, pxRect.X);
                    Canvas.SetTop(rect, pxRect.Y);
                    slot.Overlay.Children.Add(rect);
                }
            }
        }

        // 4. Live freehand/shape drag preview
        if (slot.ActiveStrokePreview is { Count: >= 2 })
        {
            var poly = new Polyline
            {
                Stroke = new SolidColorBrush(ParseColor(_activeColorHex, Colors.Gold)),
                StrokeThickness = 2.2 * _zoom,
                StrokeStartLineCap = PenLineCap.Round,
                StrokeEndLineCap = PenLineCap.Round
            };
            foreach (var np in slot.ActiveStrokePreview)
                poly.Points.Add(NormToDisplayPixelPoint(np, pw, ph));
            slot.Overlay.Children.Add(poly);
        }
        else if (slot.ActiveShapeToolPreview is PdfToolMode.Rectangle or PdfToolMode.Circle or PdfToolMode.Arrow or PdfToolMode.TextBox or PdfToolMode.EditText)
        {
            var r = new Rect(
                Math.Min(slot.ActiveDragStart.X, slot.ActiveDragEnd.X),
                Math.Min(slot.ActiveDragStart.Y, slot.ActiveDragEnd.Y),
                Math.Max(2, Math.Abs(slot.ActiveDragEnd.X - slot.ActiveDragStart.X)),
                Math.Max(2, Math.Abs(slot.ActiveDragEnd.Y - slot.ActiveDragStart.Y)));
            var rect = new Rectangle
            {
                Width = r.Width,
                Height = r.Height,
                Stroke = new SolidColorBrush(Color.FromRgb(53, 106, 195)),
                StrokeDashArray = [4, 2],
                StrokeThickness = 1.5,
                Fill = new SolidColorBrush(Color.FromArgb(30, 53, 106, 195))
            };
            Canvas.SetLeft(rect, r.X);
            Canvas.SetTop(rect, r.Y);
            slot.Overlay.Children.Add(rect);
        }
        // 5. User text selection highlights
        else if (!slot.SelectionRect.IsEmpty && _session != null)
        {
            var words = _session.GetPageWords(slot.Meta.PageIndex);
            var selFill = new SolidColorBrush(Color.FromArgb(85, 53, 106, 195));
            bool drewWord = false;
            foreach (var w in words)
            {
                var wr = new Rect(w.NormX, w.NormY, w.NormWidth, w.NormHeight);
                if (!wr.IntersectsWith(slot.SelectionRect)) continue;

                drewWord = true;
                var pxRect = NormToDisplayPixelRect(wr, pw, ph);
                var rect = new Rectangle
                {
                    Width = Math.Max(2, pxRect.Width),
                    Height = Math.Max(2, pxRect.Height),
                    Fill = selFill
                };
                Canvas.SetLeft(rect, pxRect.X);
                Canvas.SetTop(rect, pxRect.Y);
                slot.Overlay.Children.Add(rect);
            }

            if (!drewWord)
            {
                var pxRect = NormToDisplayPixelRect(slot.SelectionRect, pw, ph);
                var rect = new Rectangle
                {
                    Width = Math.Max(2, pxRect.Width),
                    Height = Math.Max(2, pxRect.Height),
                    Fill = new SolidColorBrush(Color.FromArgb(45, 53, 106, 195)),
                    Stroke = new SolidColorBrush(Color.FromArgb(180, 53, 106, 195)),
                    StrokeThickness = 1
                };
                Canvas.SetLeft(rect, pxRect.X);
                Canvas.SetTop(rect, pxRect.Y);
                slot.Overlay.Children.Add(rect);
            }
        }
    }

    private void DrawAnnotationOnCanvas(Canvas canvas, PdfAnnotationModel anno, double pw, double ph, bool isSelected)
    {
        Color c = ParseColor(anno.ColorHex, Color.FromRgb(253, 224, 71));
        bool skipDoublePaint = anno.IsFromFile && !anno.IsModified;

        switch (anno.Kind)
        {
            case PdfAnnotationKind.Highlight:
            {
                byte alpha = skipDoublePaint ? (byte)0 : (byte)Math.Clamp((int)Math.Round(anno.Opacity * 115), 25, 175);
                var fill = new SolidColorBrush(Color.FromArgb(alpha, c.R, c.G, c.B));
                foreach (var nr in anno.NormalizedRects)
                {
                    var px = NormToDisplayPixelRect(nr, pw, ph);
                    var rect = new Rectangle
                    {
                        Width = Math.Max(2, px.Width),
                        Height = Math.Max(2, px.Height),
                        Fill = fill,
                        Stroke = isSelected ? new SolidColorBrush(Color.FromRgb(53, 106, 195)) : null,
                        StrokeThickness = isSelected ? 1.5 : 0
                    };
                    Canvas.SetLeft(rect, px.X);
                    Canvas.SetTop(rect, px.Y);
                    canvas.Children.Add(rect);
                }
                break;
            }
            case PdfAnnotationKind.Underline:
            {
                var stroke = new SolidColorBrush(skipDoublePaint ? Colors.Transparent : c);
                foreach (var nr in anno.NormalizedRects)
                {
                    var px = NormToDisplayPixelRect(nr, pw, ph);
                    var line = new Line
                    {
                        X1 = px.Left,
                        Y1 = px.Bottom,
                        X2 = px.Right,
                        Y2 = px.Bottom,
                        Stroke = stroke,
                        StrokeThickness = Math.Max(1.5, 2 * _zoom)
                    };
                    canvas.Children.Add(line);
                    if (isSelected)
                        AddSelectionOutline(canvas, px);
                }
                break;
            }
            case PdfAnnotationKind.Strikethrough:
            {
                var stroke = new SolidColorBrush(skipDoublePaint ? Colors.Transparent : c);
                foreach (var nr in anno.NormalizedRects)
                {
                    var px = NormToDisplayPixelRect(nr, pw, ph);
                    double midY = px.Top + px.Height * 0.5;
                    var line = new Line
                    {
                        X1 = px.Left,
                        Y1 = midY,
                        X2 = px.Right,
                        Y2 = midY,
                        Stroke = stroke,
                        StrokeThickness = Math.Max(1.5, 2 * _zoom)
                    };
                    canvas.Children.Add(line);
                    if (isSelected)
                        AddSelectionOutline(canvas, px);
                }
                break;
            }
            case PdfAnnotationKind.Rectangle:
            {
                var px = NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph);
                var rect = new Rectangle
                {
                    Width = Math.Max(4, px.Width),
                    Height = Math.Max(4, px.Height),
                    Stroke = skipDoublePaint ? Brushes.Transparent : new SolidColorBrush(c),
                    StrokeThickness = Math.Max(1.5, anno.StrokeWidthPt * _zoom),
                    Fill = skipDoublePaint ? Brushes.Transparent : new SolidColorBrush(Color.FromArgb(38, c.R, c.G, c.B))
                };
                Canvas.SetLeft(rect, px.X);
                Canvas.SetTop(rect, px.Y);
                canvas.Children.Add(rect);
                if (isSelected) AddSelectionOutline(canvas, px);
                break;
            }
            case PdfAnnotationKind.Circle:
            {
                var px = NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph);
                var ell = new Ellipse
                {
                    Width = Math.Max(4, px.Width),
                    Height = Math.Max(4, px.Height),
                    Stroke = skipDoublePaint ? Brushes.Transparent : new SolidColorBrush(c),
                    StrokeThickness = Math.Max(1.5, anno.StrokeWidthPt * _zoom),
                    Fill = skipDoublePaint ? Brushes.Transparent : new SolidColorBrush(Color.FromArgb(38, c.R, c.G, c.B))
                };
                Canvas.SetLeft(ell, px.X);
                Canvas.SetTop(ell, px.Y);
                canvas.Children.Add(ell);
                if (isSelected) AddSelectionOutline(canvas, px);
                break;
            }
            case PdfAnnotationKind.Freehand:
            {
                if (!skipDoublePaint)
                {
                    foreach (var strokePts in anno.NormalizedInkPaths)
                    {
                        if (strokePts.Count < 2) continue;
                        var poly = new Polyline
                        {
                            Stroke = new SolidColorBrush(c),
                            StrokeThickness = Math.Max(1.5, anno.StrokeWidthPt * _zoom),
                            StrokeStartLineCap = PenLineCap.Round,
                            StrokeEndLineCap = PenLineCap.Round
                        };
                        foreach (var pt in strokePts)
                            poly.Points.Add(NormToDisplayPixelPoint(pt, pw, ph));
                        canvas.Children.Add(poly);
                    }
                }
                if (isSelected) AddSelectionOutline(canvas, NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph));
                break;
            }
            case PdfAnnotationKind.Arrow:
            {
                if (!skipDoublePaint && anno.NormalizedInkPaths.Count > 0 && anno.NormalizedInkPaths[0].Count >= 2)
                {
                    var p1 = NormToDisplayPixelPoint(anno.NormalizedInkPaths[0][0], pw, ph);
                    var p2 = NormToDisplayPixelPoint(anno.NormalizedInkPaths[0][^1], pw, ph);
                    var brush = new SolidColorBrush(c);
                    double thick = Math.Max(1.5, anno.StrokeWidthPt * _zoom);
                    canvas.Children.Add(new Line { X1 = p1.X, Y1 = p1.Y, X2 = p2.X, Y2 = p2.Y, Stroke = brush, StrokeThickness = thick });

                    double angle = Math.Atan2(p2.Y - p1.Y, p2.X - p1.X);
                    double head = 10 * _zoom;
                    canvas.Children.Add(new Line { X1 = p2.X, Y1 = p2.Y, X2 = p2.X + head * Math.Cos(angle + Math.PI * 0.82), Y2 = p2.Y + head * Math.Sin(angle + Math.PI * 0.82), Stroke = brush, StrokeThickness = thick });
                    canvas.Children.Add(new Line { X1 = p2.X, Y1 = p2.Y, X2 = p2.X + head * Math.Cos(angle - Math.PI * 0.82), Y2 = p2.Y + head * Math.Sin(angle - Math.PI * 0.82), Stroke = brush, StrokeThickness = thick });
                }
                if (isSelected) AddSelectionOutline(canvas, NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph));
                break;
            }
            case PdfAnnotationKind.StickyNote or PdfAnnotationKind.Comment:
            {
                var px = NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph);
                var badge = new Border
                {
                    Width = Math.Max(20, 22 * _zoom),
                    Height = Math.Max(20, 22 * _zoom),
                    Background = new SolidColorBrush(c),
                    BorderBrush = new SolidColorBrush(isSelected ? Color.FromRgb(53, 106, 195) : Color.FromRgb(68, 71, 73)),
                    BorderThickness = new Thickness(isSelected ? 2 : 1),
                    CornerRadius = new CornerRadius(2),
                    ToolTip = $"{anno.Author}: {anno.Contents}",
                    Child = new TextBlock
                    {
                        FontFamily = new FontFamily("Segoe Fluent Icons, Segoe MDL2 Assets"),
                        Text = "\uE90A",
                        FontSize = 12,
                        Foreground = new SolidColorBrush(Color.FromRgb(25, 28, 30)),
                        HorizontalAlignment = HorizontalAlignment.Center,
                        VerticalAlignment = VerticalAlignment.Center
                    }
                };
                Canvas.SetLeft(badge, px.X);
                Canvas.SetTop(badge, px.Y);
                canvas.Children.Add(badge);
                break;
            }
            case PdfAnnotationKind.TextBox:
            {
                var px = NormToDisplayPixelRect(anno.GetBoundingRect(), pw, ph);
                if (!skipDoublePaint || isSelected)
                {
                    var tb = new Border
                    {
                        MinWidth = Math.Max(40, px.Width),
                        MinHeight = Math.Max(20, px.Height),
                        Background = skipDoublePaint ? Brushes.Transparent : new SolidColorBrush(Color.FromArgb(230, 255, 255, 255)),
                        BorderBrush = new SolidColorBrush(isSelected ? Color.FromRgb(53, 106, 195) : c),
                        BorderThickness = new Thickness(isSelected ? 1.8 : 1),
                        CornerRadius = new CornerRadius(2),
                        Padding = new Thickness(4, 2, 4, 2),
                        Child = skipDoublePaint ? null : new TextBlock
                        {
                            Text = anno.Contents,
                            FontSize = Math.Max(8, anno.FontSizePt * _zoom),
                            Foreground = new SolidColorBrush(c),
                            TextWrapping = TextWrapping.Wrap
                        }
                    };
                    Canvas.SetLeft(tb, px.X);
                    Canvas.SetTop(tb, px.Y);
                    canvas.Children.Add(tb);
                }
                break;
            }
        }
    }

    private static void AddSelectionOutline(Canvas canvas, Rect px)
    {
        var outline = new Rectangle
        {
            Width = Math.Max(4, px.Width + 4),
            Height = Math.Max(4, px.Height + 4),
            Stroke = new SolidColorBrush(Color.FromRgb(53, 106, 195)),
            StrokeThickness = 1.5,
            StrokeDashArray = [3, 2]
        };
        Canvas.SetLeft(outline, px.X - 2);
        Canvas.SetTop(outline, px.Y - 2);
        canvas.Children.Add(outline);
    }

    private void ApplyZoomToSlots()
    {
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        foreach (var slot in _pageSlots)
        {
            double baseW = rotatedQuarter ? slot.Meta.HeightDip : slot.Meta.WidthDip;
            double baseH = rotatedQuarter ? slot.Meta.WidthDip : slot.Meta.HeightDip;
            double w = baseW * _zoom;
            double h = baseH * _zoom;
            slot.Border.Width = w;
            slot.Border.Height = h;
            slot.TileCanvas.Width = w;
            slot.TileCanvas.Height = h;
            slot.TileImage.Visibility = Visibility.Collapsed;
            slot.TileImage.Source = null;
            slot.Overlay.Width = w;
            slot.Overlay.Height = h;
            slot.Image.LayoutTransform = _rotationDegrees == 0 ? Transform.Identity : new RotateTransform(_rotationDegrees);
            slot.RenderedZoom = -1;
            slot.RenderedTileKey = null;
            RedrawOverlays(slot);
        }

        QueueVisibleRender(cancelExisting: true);
    }

    private void QueueVisibleRender(bool cancelExisting = false)
    {
        if (_session == null || _pageSlots.Count == 0 || _disposed)
            return;

        if (cancelExisting)
        {
            _renderCts?.Cancel();
            _renderCts?.Dispose();
            _renderCts = null;
            _isRenderLoopRunning = false;
        }

        _renderDirty = true;
        if (_isRenderLoopRunning)
            return;

        _renderCts ??= new CancellationTokenSource();
        var ct = _renderCts.Token;
        _isRenderLoopRunning = true;
        _ = RunRenderLoopAsync(ct);
    }

    private async Task RunRenderLoopAsync(CancellationToken ct)
    {
        try
        {
            while (_renderDirty && !ct.IsCancellationRequested && !_disposed && _session != null)
            {
                _renderDirty = false;
                await RenderVisiblePagesAsync(ct);
            }
        }
        finally
        {
            _isRenderLoopRunning = false;
        }
    }

    private async Task RenderVisiblePagesAsync(CancellationToken ct)
    {
        if (_session == null || _disposed) return;

        await System.Windows.Threading.Dispatcher.Yield();
        if (ct.IsCancellationRequested || _session == null || _disposed) return;

        var visible = new List<int>();
        int firstVisiblePage = _currentPageNumber;

        if (_pageLayout is PdfPageLayoutMode.SinglePage)
        {
            int curIdx = Math.Clamp(_currentPageNumber - 1, 0, _pageSlots.Count - 1);
            visible.Add(curIdx);
            firstVisiblePage = curIdx + 1;
        }
        else if (_pageLayout is PdfPageLayoutMode.TwoPage)
        {
            int curIdx = Math.Clamp(_currentPageNumber - 1, 0, _pageSlots.Count - 1);
            int leftIdx = curIdx % 2 == 0 ? curIdx : curIdx - 1;
            visible.Add(leftIdx);
            if (leftIdx + 1 < _pageSlots.Count) visible.Add(leftIdx + 1);
            firstVisiblePage = leftIdx + 1;
        }
        else
        {
            double viewportTop = MainScrollViewer.VerticalOffset;
            double viewportHeight = MainScrollViewer.ViewportHeight > 0 ? MainScrollViewer.ViewportHeight : 700;
            double viewportBottom = viewportTop + viewportHeight;

            double yCursor = 0;
            bool foundFirstVisible = false;
            int step = _pageLayout == PdfPageLayoutMode.TwoPageContinuous ? 2 : 1;

            for (int i = 0; i < _pageSlots.Count; i += step)
            {
                double rowH = _pageSlots[i].Border.Height + _pageSlots[i].Border.Margin.Bottom;
                if (step == 2 && i + 1 < _pageSlots.Count)
                    rowH = Math.Max(rowH, _pageSlots[i + 1].Border.Height + _pageSlots[i + 1].Border.Margin.Bottom);

                double top = yCursor;
                double bottom = yCursor + rowH;

                if (bottom >= viewportTop && top <= viewportBottom)
                {
                    if (!foundFirstVisible)
                    {
                        firstVisiblePage = i + 1;
                        foundFirstVisible = true;
                    }
                    visible.Add(i);
                    if (step == 2 && i + 1 < _pageSlots.Count) visible.Add(i + 1);
                }
                else if (bottom >= viewportTop - viewportHeight && top <= viewportBottom + viewportHeight)
                {
                    visible.Add(i);
                    if (step == 2 && i + 1 < _pageSlots.Count) visible.Add(i + 1);
                }

                yCursor = bottom;
            }
        }

        if (_currentPageNumber != firstVisiblePage)
        {
            _currentPageNumber = firstVisiblePage;
            CheckAndShowOcrBannerIfNeeded(_currentPageNumber - 1);
            RaiseStatusChanged();
        }

        if (visible.Count > 0)
        {
            int minKeep = Math.Max(0, visible.Min() - 4);
            int maxKeep = Math.Min(_pageSlots.Count - 1, visible.Max() + 4);
            for (int i = 0; i < _pageSlots.Count; i++)
            {
                if (i < minKeep || i > maxKeep)
                {
                    _pageSlots[i].Image.Source = null;
                    _pageSlots[i].TileImage.Source = null;
                    _pageSlots[i].TileImage.Visibility = Visibility.Collapsed;
                    _pageSlots[i].RenderedTileKey = null;
                    _pageSlots[i].RenderedZoom = -1;
                }
            }
        }

        double dpiScale = PresentationSource.FromVisual(this) != null
            ? VisualTreeHelper.GetDpi(this).DpiScaleX
            : 1.0;
        double effectiveBaseDpi = Math.Max(1.5, dpiScale);

        foreach (int idx in visible)
        {
            if (ct.IsCancellationRequested || _session == null || _disposed) return;
            var slot = _pageSlots[idx];
            bool baseReady = Math.Abs(slot.RenderedZoom - _zoom) < 0.01 && slot.Image.Source != null;

            if (!baseReady && _renderingPages.Add(idx))
            {
                try
                {
                    // Oversample small/normal zooms (effectiveBaseDpi >= 1.5x) so 100% text on 1080p/2K/4K is razor sharp
                    uint targetPx = (uint)Math.Clamp(Math.Round(slot.Meta.WidthDip * _zoom * effectiveBaseDpi), 360, 3600);
                    var bmp = await _session.RenderPageAsync(idx, targetPx, ct);
                    if (!ct.IsCancellationRequested && !_disposed)
                    {
                        slot.Image.Source = bmp;
                        slot.RenderedZoom = _zoom;
                    }
                }
                catch (OperationCanceledException)
                {
                    break;
                }
                catch (ObjectDisposedException)
                {
                    break;
                }
                catch (Exception ex)
                {
                    AppLogger.Instance.Warn(nameof(PdfViewerControl), $"Render page {idx + 1} warning: {ex.Message}");
                }
                finally
                {
                    _renderingPages.Remove(idx);
                }
            }

            // High-DPI Viewport Tile Rendering: if virtual zoomed width exceeds base cap (or unrotated high zoom >= 1.85x),
            // render ONLY the visible cropped region directly from PDF vectors at exact screen resolution!
            double desiredFullPx = slot.Meta.WidthDip * _zoom * dpiScale;
            if ((_rotationDegrees % 360) == 0 && (desiredFullPx > 2600 || _zoom >= 1.9))
            {
                await RenderViewportTileForSlotAsync(slot, desiredFullPx, ct);
            }
            else if (slot.TileImage.Visibility == Visibility.Visible)
            {
                slot.TileImage.Visibility = Visibility.Collapsed;
                slot.TileImage.Source = null;
                slot.RenderedTileKey = null;
            }
        }
    }

    private async Task RenderViewportTileForSlotAsync(PageSlot slot, double desiredFullPx, CancellationToken ct)
    {
        if (_session == null || _disposed || MainScrollViewer.ActualWidth <= 1 || MainScrollViewer.ActualHeight <= 1)
            return;

        try
        {
            var topLeft = slot.Border.TranslatePoint(new Point(0, 0), MainScrollViewer);
            double slotW = slot.Border.Width;
            double slotH = slot.Border.Height;
            if (slotW <= 1 || slotH <= 1) return;

            double vpW = MainScrollViewer.ViewportWidth > 0 ? MainScrollViewer.ViewportWidth : MainScrollViewer.ActualWidth;
            double vpH = MainScrollViewer.ViewportHeight > 0 ? MainScrollViewer.ViewportHeight : MainScrollViewer.ActualHeight;

            double visLeft = Math.Max(0, -topLeft.X);
            double visTop = Math.Max(0, -topLeft.Y);
            double visRight = Math.Min(slotW, vpW - topLeft.X);
            double visBottom = Math.Min(slotH, vpH - topLeft.Y);

            if (visRight - visLeft < 24 || visBottom - visTop < 24)
            {
                slot.TileImage.Visibility = Visibility.Collapsed;
                return;
            }

            double pad = 0.04;
            double nl = Math.Clamp((visLeft / slotW) - pad, 0.0, 0.94);
            double nt = Math.Clamp((visTop / slotH) - pad, 0.0, 0.94);
            double nr = Math.Clamp((visRight / slotW) + pad, nl + 0.06, 1.0);
            double nb = Math.Clamp((visBottom / slotH) + pad, nt + 0.06, 1.0);
            var normRect = new Rect(nl, nt, nr - nl, nb - nt);

            string tileKey = $"{_zoom:F2}_{nl:F2}_{nt:F2}_{nr:F2}_{nb:F2}";
            if (string.Equals(slot.RenderedTileKey, tileKey, StringComparison.Ordinal) && slot.TileImage.Source != null)
                return;

            uint tileDestW = (uint)Math.Clamp(Math.Round(desiredFullPx * normRect.Width * 1.15), 256, 2400);
            var tileBmp = await _session.RenderPageRegionAsync(slot.Meta.PageIndex, normRect, tileDestW, ct);
            if (!ct.IsCancellationRequested && !_disposed)
            {
                slot.TileImage.Source = tileBmp;
                slot.TileImage.Width = normRect.Width * slotW;
                slot.TileImage.Height = normRect.Height * slotH;
                Canvas.SetLeft(slot.TileImage, normRect.X * slotW);
                Canvas.SetTop(slot.TileImage, normRect.Y * slotH);
                slot.TileImage.Visibility = Visibility.Visible;
                slot.RenderedTileKey = tileKey;
            }
        }
        catch (OperationCanceledException) { }
        catch (ObjectDisposedException) { }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfViewerControl), $"Tile render warning: {ex.Message}");
        }
    }

    private void CheckAndShowOcrBannerIfNeeded(int pageIndex)
    {
        if (_session == null || pageIndex < 0 || pageIndex >= _session.PageCount)
        {
            ScannedOcrBanner.Visibility = Visibility.Collapsed;
            return;
        }
        // Only show banner automatically when user is using Edit Text / Highlight / Select on a scanned page
        if (_activeTool is PdfToolMode.EditText or PdfToolMode.Highlight or PdfToolMode.Underline or PdfToolMode.Strikethrough)
        {
            if (_session.IsPageScannedOrImageOnly(pageIndex))
                ScannedOcrBanner.Visibility = Visibility.Visible;
        }
    }

    private void DismissOcrBanner_Click(object sender, RoutedEventArgs e) => ScannedOcrBanner.Visibility = Visibility.Collapsed;

    public void ZoomIn() => SetZoomPercent(ZoomPercent * 1.15);
    public void ZoomOut() => SetZoomPercent(ZoomPercent / 1.15);

    public void FitWidth()
    {
        if (_session == null || _pageSlots.Count == 0) return;
        double available = Math.Max(300, MainScrollViewer.ActualWidth - 72);
        bool twoCol = _pageLayout is PdfPageLayoutMode.TwoPage or PdfPageLayoutMode.TwoPageContinuous;
        if (twoCol) available = Math.Max(200, (available - 16) / 2.0);
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        double maxPageW = _pageSlots.Max(s => rotatedQuarter ? s.Meta.HeightDip : s.Meta.WidthDip);
        SetZoomPercent((available / Math.Max(1, maxPageW)) * 100.0);
    }

    public void FitPage()
    {
        if (_session == null || _pageSlots.Count == 0) return;
        double availW = Math.Max(300, MainScrollViewer.ActualWidth - 72);
        double availH = Math.Max(300, MainScrollViewer.ActualHeight - 48);
        bool twoCol = _pageLayout is PdfPageLayoutMode.TwoPage or PdfPageLayoutMode.TwoPageContinuous;
        if (twoCol) availW = Math.Max(200, (availW - 16) / 2.0);
        bool rotatedQuarter = (_rotationDegrees % 180) != 0;
        var current = _pageSlots[Math.Clamp(_currentPageNumber - 1, 0, _pageSlots.Count - 1)].Meta;
        double pw = rotatedQuarter ? current.HeightDip : current.WidthDip;
        double ph = rotatedQuarter ? current.WidthDip : current.HeightDip;
        double scale = Math.Min(availW / Math.Max(1, pw), availH / Math.Max(1, ph));
        SetZoomPercent(scale * 100.0);
    }

    public void SetZoomPercent(double percent) => SetZoomPercentAnchored(percent, null);

    private void SetZoomPercentAnchored(double percent, Point? cursorInViewport)
    {
        double clamped = Math.Clamp(percent, 25, 400);
        double oldZoom = _zoom;
        double newZoom = clamped / 100.0;

        double relX = cursorInViewport.HasValue ? cursorInViewport.Value.X : MainScrollViewer.ViewportWidth * 0.5;
        double relY = cursorInViewport.HasValue ? cursorInViewport.Value.Y : MainScrollViewer.ViewportHeight * 0.5;
        double absX = MainScrollViewer.HorizontalOffset + relX;
        double absY = MainScrollViewer.VerticalOffset + relY;
        double scaleRatio = oldZoom > 0 ? newZoom / oldZoom : 1.0;

        _zoom = newZoom;
        ApplyZoomToSlots();
        MainScrollViewer.UpdateLayout();

        if (MainScrollViewer.ScrollableWidth > 0)
            MainScrollViewer.ScrollToHorizontalOffset(Math.Clamp(absX * scaleRatio - relX, 0, MainScrollViewer.ScrollableWidth));
        if (MainScrollViewer.ScrollableHeight > 0)
            MainScrollViewer.ScrollToVerticalOffset(Math.Clamp(absY * scaleRatio - relY, 0, MainScrollViewer.ScrollableHeight));

        RaiseStatusChanged();
    }

    public void FirstPage() => GoToPage(1);
    public void PreviousPage() => GoToPage(_currentPageNumber - (_pageLayout is PdfPageLayoutMode.TwoPage ? 2 : 1));
    public void NextPage() => GoToPage(_currentPageNumber + (_pageLayout is PdfPageLayoutMode.TwoPage ? 2 : 1));
    public void LastPage() => GoToPage(_session?.PageCount ?? 1);

    public void GoToPage(int pageNumber)
    {
        if (_session == null || _pageSlots.Count == 0) return;
        int clamped = Math.Clamp(pageNumber, 1, _session.PageCount);
        _currentPageNumber = clamped;

        if (_pageLayout is PdfPageLayoutMode.SinglePage or PdfPageLayoutMode.TwoPage)
        {
            RebuildLayoutArrangement();
            MainScrollViewer.ScrollToVerticalOffset(0);
            QueueVisibleRender(cancelExisting: true);
        }
        else
        {
            ScrollToPage(clamped - 1);
            QueueVisibleRender(cancelExisting: false);
        }

        CheckAndShowOcrBannerIfNeeded(_currentPageNumber - 1);
        RaiseStatusChanged();
    }

    public void RotateClockwise()
    {
        _rotationDegrees = (_rotationDegrees + 90) % 360;
        ApplyZoomToSlots();
        RaiseStatusChanged();
    }

    public void ShowFind()
    {
        if (FindRequested != null)
        {
            FindRequested.Invoke(this, EventArgs.Empty);
        }
        else
        {
            FindBar.Visibility = Visibility.Visible;
            FindTextBox.Focus();
            FindTextBox.SelectAll();
        }
    }

    public IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord)
    {
        if (_session == null || string.IsNullOrWhiteSpace(query))
        {
            _searchMatches = [];
            _activeMatchIndex = -1;
            RedrawAllOverlays();
            return [];
        }

        _searchMatches = _session.Search(query, new PdfSearchOptions(matchCase, wholeWord));
        _activeMatchIndex = _searchMatches.Count > 0 ? 0 : -1;
        RedrawAllOverlays();
        if (_activeMatchIndex >= 0)
            GoToPage(_searchMatches[_activeMatchIndex].PageNumber);

        var results = new List<ViewerSearchResult>(_searchMatches.Count);
        for (int i = 0; i < _searchMatches.Count; i++)
        {
            var m = _searchMatches[i];
            results.Add(new ViewerSearchResult(i, m.PageNumber, m.ContextSnippet, $"Page {m.PageNumber}"));
        }
        return results;
    }

    public int ActiveSearchIndex => _activeMatchIndex;

    public void NavigateSearchMatch(int delta)
    {
        if (_searchMatches.Count == 0) return;
        _activeMatchIndex = (_activeMatchIndex + delta + _searchMatches.Count) % _searchMatches.Count;
        RedrawAllOverlays();
        GoToPage(_searchMatches[_activeMatchIndex].PageNumber);
    }

    public void JumpToSearchMatch(int index)
    {
        if (index < 0 || index >= _searchMatches.Count) return;
        _activeMatchIndex = index;
        RedrawAllOverlays();
        GoToPage(_searchMatches[_activeMatchIndex].PageNumber);
    }

    public void ClearSearch()
    {
        _searchMatches = [];
        _activeMatchIndex = -1;
        RedrawAllOverlays();
    }

    public void Print()
    {
        if (_session == null) return;
        var dlg = new PrintDialog();
        if (dlg.ShowDialog() == true)
        {
            var paginator = _session.CreatePrintPaginator(new Size(dlg.PrintableAreaWidth, dlg.PrintableAreaHeight));
            dlg.PrintDocument(paginator, System.IO.Path.GetFileName(_session.FilePath));
        }
    }

    public void StartPresentation() { }

    private void MainScrollViewer_ScrollChanged(object sender, ScrollChangedEventArgs e)
    {
        QueueVisibleRender();
    }

    private void MainScrollViewer_PreviewMouseWheel(object sender, MouseWheelEventArgs e)
    {
        if ((Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
        {
            Point cursorPos = e.GetPosition(MainScrollViewer);
            double factor = e.Delta > 0 ? 1.15 : (1.0 / 1.15);
            SetZoomPercentAnchored(ZoomPercent * factor, cursorPos);
            e.Handled = true;
        }
    }

    private void MainScrollViewer_PreviewMouseDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton == MouseButton.Middle)
        {
            _isPanning = true;
            _panLastMousePos = e.GetPosition(MainScrollViewer);
            MainScrollViewer.Cursor = Cursors.ScrollAll;
            MainScrollViewer.CaptureMouse();
            e.Handled = true;
        }
    }

    private void MainScrollViewer_PreviewMouseMove(object sender, MouseEventArgs e)
    {
        if (!_isPanning) return;
        Point cur = e.GetPosition(MainScrollViewer);
        Vector delta = cur - _panLastMousePos;
        _panLastMousePos = cur;
        MainScrollViewer.ScrollToHorizontalOffset(MainScrollViewer.HorizontalOffset - delta.X);
        MainScrollViewer.ScrollToVerticalOffset(MainScrollViewer.VerticalOffset - delta.Y);
    }

    private void MainScrollViewer_PreviewMouseUp(object sender, MouseButtonEventArgs e)
    {
        if (_isPanning && e.ChangedButton == MouseButton.Middle)
        {
            _isPanning = false;
            MainScrollViewer.Cursor = null;
            if (MainScrollViewer.IsMouseCaptured)
                MainScrollViewer.ReleaseMouseCapture();
            e.Handled = true;
        }
    }

    private void FindTextBox_TextChanged(object sender, TextChangedEventArgs e) => ExecuteFallbackSearch();

    private void FindTextBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            NavigateMatch((Keyboard.Modifiers & ModifierKeys.Shift) == ModifierKeys.Shift ? -1 : 1);
            e.Handled = true;
        }
        else if (e.Key == Key.Escape)
        {
            CloseFindBar();
            e.Handled = true;
        }
    }

    private void ExecuteFallbackSearch()
    {
        if (_session == null) return;
        string q = FindTextBox.Text;
        _searchMatches = string.IsNullOrWhiteSpace(q) ? [] : _session.Search(q);
        _activeMatchIndex = _searchMatches.Count > 0 ? 0 : -1;
        UpdateFindUiAndScroll();
    }

    private void NavigateMatch(int delta)
    {
        if (_searchMatches.Count == 0) return;
        _activeMatchIndex = (_activeMatchIndex + delta + _searchMatches.Count) % _searchMatches.Count;
        UpdateFindUiAndScroll();
    }

    private void UpdateFindUiAndScroll()
    {
        FindCountText.Text = _searchMatches.Count == 0
            ? "0 / 0"
            : $"{_activeMatchIndex + 1} / {_searchMatches.Count}";

        RedrawAllOverlays();

        if (_activeMatchIndex >= 0 && _activeMatchIndex < _searchMatches.Count)
        {
            var match = _searchMatches[_activeMatchIndex];
            GoToPage(match.PageNumber);
        }
    }

    private void ScrollToPage(int pageIndex)
    {
        if (pageIndex < 0 || pageIndex >= _pageSlots.Count) return;
        double y = 0;
        int step = _pageLayout == PdfPageLayoutMode.TwoPageContinuous ? 2 : 1;
        for (int i = 0; i < pageIndex; i += step)
        {
            double rowH = _pageSlots[i].Border.Height + _pageSlots[i].Border.Margin.Bottom;
            if (step == 2 && i + 1 < _pageSlots.Count)
                rowH = Math.Max(rowH, _pageSlots[i + 1].Border.Height + _pageSlots[i + 1].Border.Margin.Bottom);
            y += rowH;
        }
        MainScrollViewer.ScrollToVerticalOffset(y);
    }

    private void CloseFindBar()
    {
        FindBar.Visibility = Visibility.Collapsed;
        ClearSearch();
    }

    private void FindPrev_Click(object sender, RoutedEventArgs e) => NavigateMatch(-1);
    private void FindNext_Click(object sender, RoutedEventArgs e) => NavigateMatch(1);
    private void FindClose_Click(object sender, RoutedEventArgs e) => CloseFindBar();

    private void OnCopyCanExecute(object sender, CanExecuteRoutedEventArgs e) => e.CanExecute = !string.IsNullOrEmpty(_selectedText);
    private void OnCopyExecuted(object sender, ExecutedRoutedEventArgs e) => CopySelectedText();
    private void OnFindExecuted(object sender, ExecutedRoutedEventArgs e) => ShowFind();
    private void OnPrintExecuted(object sender, ExecutedRoutedEventArgs e) => Print();

    private void CopyMenuItem_Click(object sender, RoutedEventArgs e) => CopySelectedText();
    private void ClearSelectionMenuItem_Click(object sender, RoutedEventArgs e) => ClearAllSelections();
    private void FindMenuItem_Click(object sender, RoutedEventArgs e) => ShowFind();
    private void PrintMenuItem_Click(object sender, RoutedEventArgs e) => Print();

    private void HighlightSelectionMenuItem_Click(object sender, RoutedEventArgs e) => ApplyMarkupToSelection(PdfAnnotationKind.Highlight);
    private void UnderlineSelectionMenuItem_Click(object sender, RoutedEventArgs e) => ApplyMarkupToSelection(PdfAnnotationKind.Underline);
    private void StrikethroughSelectionMenuItem_Click(object sender, RoutedEventArgs e) => ApplyMarkupToSelection(PdfAnnotationKind.Strikethrough);

    private void EditSelectionMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedPageIndex < 0 || _selectedNormRect.IsEmpty) return;
        var slot = _pageSlots[_selectedPageIndex];
        HandlePdfTextEditGesture(slot, new Point(0, 0), new Point(10, 10), 10, _selectedNormRect);
        ClearAllSelections();
    }

    private void ApplyMarkupToSelection(PdfAnnotationKind kind)
    {
        if (_selectedPageIndex < 0 || _selectedNormRect.IsEmpty) return;
        CreateTextMarkupAnnotation(_selectedPageIndex, _selectedNormRect, kind);
        ClearAllSelections();
    }

    private void CopySelectedText()
    {
        if (string.IsNullOrEmpty(_selectedText))
            return;

        try
        {
            Clipboard.SetDataObject(_selectedText, true);
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(PdfViewerControl), $"Clipboard copy failed: {ex.Message}");
        }
    }

    private static Color ParseColor(string? hex, Color fallback)
    {
        try
        {
            if (!string.IsNullOrWhiteSpace(hex) && ColorConverter.ConvertFromString(hex) is Color c)
                return c;
        }
        catch
        {
            // Fallback on parse error.
        }
        return fallback;
    }

    private void RaiseStatusChanged() => StatusChanged?.Invoke(this, EventArgs.Empty);

    private void UnloadSession()
    {
        _renderDirty = false;
        _isRenderLoopRunning = false;
        _renderCts?.Cancel();
        _renderCts?.Dispose();
        _renderCts = null;
        _renderingPages.Clear();

        foreach (var slot in _pageSlots)
        {
            if (slot.Overlay.IsMouseCaptured)
                slot.Overlay.ReleaseMouseCapture();
            slot.Image.Source = null;
            slot.TileImage.Source = null;
            slot.Overlay.Children.Clear();
        }

        _session?.Dispose();
        _session = null;
        _annotations.Clear();
        _textEdits.Clear();
        _selectedAnnotation = null;
        _selectedTextEdit = null;
        _searchMatches = [];
        _activeMatchIndex = -1;
        _selectedText = string.Empty;
        _selectedPageIndex = -1;
        _selectedNormRect = Rect.Empty;
        _pageSlots.Clear();
        PagesPanel.Children.Clear();
        ScannedOcrBanner.Visibility = Visibility.Collapsed;
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        SizeChanged -= OnControlSizeChanged;
        MainScrollViewer.PreviewMouseDown -= MainScrollViewer_PreviewMouseDown;
        MainScrollViewer.PreviewMouseMove -= MainScrollViewer_PreviewMouseMove;
        MainScrollViewer.PreviewMouseUp -= MainScrollViewer_PreviewMouseUp;
        UnloadSession();
    }

    private sealed class PageSlot(PdfPageMetadata meta, Border border, Image image, Canvas tileCanvas, Image tileImage, Canvas overlay)
    {
        public PdfPageMetadata Meta { get; } = meta;
        public Border Border { get; } = border;
        public Image Image { get; } = image;
        public Canvas TileCanvas { get; } = tileCanvas;
        public Image TileImage { get; } = tileImage;
        public Canvas Overlay { get; } = overlay;
        public double RenderedZoom { get; set; } = -1;
        public string? RenderedTileKey { get; set; }
        public Rect SelectionRect { get; set; } = Rect.Empty;
        public PdfToolMode? ActiveShapeToolPreview { get; set; }
        public Point ActiveDragStart { get; set; }
        public Point ActiveDragEnd { get; set; }
        public List<Point>? ActiveStrokePreview { get; set; }
    }
}
