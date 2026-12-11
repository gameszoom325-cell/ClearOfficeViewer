using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.DocumentEngine;

namespace ClearOfficeViewer.UI.Controls;

public partial class DocumentViewerControl : UserControl, IViewerControl
{
    private ParsedDocument? _parsed;
    private DefaultZoomBehavior? _pendingDefaultZoom;
    private double _zoom = 1.0;
    private int _totalPages = 1;
    private int _currentPage = 1;
    private readonly List<TextRange> _searchHits = [];
    private int _activeHitIndex = -1;
    private bool _isPanning;
    private Point _panLastPos;
    private bool _disposed;

    public event EventHandler? StatusChanged;
    public event EventHandler? FindRequested;

    public string StatusPrimaryText => _parsed == null
        ? "No document loaded"
        : $"Page {_currentPage} / {_totalPages}  ·  {_parsed.WordCount:N0} words";

    public double ZoomPercent => Math.Round(_zoom * 100.0);
    public int CurrentPageNumber => _currentPage;
    public int TotalPagesOrSlides => _totalPages;
    public bool SupportsFind => true;
    public bool SupportsPrint => true;
    public bool SupportsPresentation => false;
    public bool SupportsSave => false;
    public bool SupportsRotate => false;
    public bool SupportsPageLayout => false;
    public bool SupportsAnnotations => false;
    public bool HasUnsavedChanges => false;
    public int UnsavedChangeCount => 0;
    public PdfPageLayoutMode PageLayout { get; set; } = PdfPageLayoutMode.Continuous;

    public DocumentViewerControl()
    {
        InitializeComponent();
        SizeChanged += OnControlSizeChanged;
        OuterScrollViewer.PreviewMouseDown += OuterScrollViewer_PreviewMouseDown;
        OuterScrollViewer.PreviewMouseMove += OuterScrollViewer_PreviewMouseMove;
        OuterScrollViewer.PreviewMouseUp += OuterScrollViewer_PreviewMouseUp;
    }

    private void OnControlSizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (_disposed) return;
        if (_pendingDefaultZoom.HasValue && OuterScrollViewer.ActualWidth > 120)
        {
            var dz = _pendingDefaultZoom.Value;
            _pendingDefaultZoom = null;
            ApplyDefaultZoom(dz);
        }
    }

    public async Task LoadAsync(string filePath, DefaultZoomBehavior defaultZoom, CancellationToken ct = default)
    {
        var parsed = await Task.Run(() => DocumentLoader.Load(filePath), ct);
        if (_disposed || ct.IsCancellationRequested)
            return;
        _parsed = parsed;

        var flow = DocumentLoader.ToFlowDocument(parsed, forPrint: false);
        DocRichTextBox.Document = flow;
        DocRichTextBox.Width = parsed.PageWidthDip;
        PaperSheetBorder.Width = parsed.PageWidthDip + 2;
        PaperSheetBorder.MinHeight = parsed.PageHeightDip;

        // Compute deterministic page count via FlowDocument paginator
        var paginator = ((IDocumentPaginatorSource)flow).DocumentPaginator;
        paginator.PageSize = new Size(parsed.PageWidthDip, parsed.PageHeightDip);
        paginator.ComputePageCount();
        _totalPages = Math.Max(1, paginator.PageCount);
        _currentPage = 1;

        _searchHits.Clear();
        _activeHitIndex = -1;

        if (OuterScrollViewer.ActualWidth > 120)
        {
            _pendingDefaultZoom = null;
            ApplyDefaultZoom(defaultZoom);
        }
        else
        {
            _pendingDefaultZoom = defaultZoom;
            SetZoomPercent(100);
        }

        RaiseStatusChanged();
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

    public void ZoomIn() => SetZoomPercent(ZoomPercent * 1.15);
    public void ZoomOut() => SetZoomPercent(ZoomPercent / 1.15);

    public void FitWidth()
    {
        if (_parsed == null) return;
        double avail = Math.Max(300, OuterScrollViewer.ActualWidth - 72);
        double target = Math.Clamp((avail / Math.Max(1, _parsed.PageWidthDip)) * 100.0, 50, 350);
        SetZoomPercent(target);
    }

    public void FitPage()
    {
        if (_parsed == null) return;
        double availW = Math.Max(300, OuterScrollViewer.ActualWidth - 72);
        double availH = Math.Max(300, OuterScrollViewer.ActualHeight - 48);
        double scale = Math.Min(availW / Math.Max(1, _parsed.PageWidthDip), availH / Math.Max(1, _parsed.PageHeightDip));
        SetZoomPercent(scale * 100.0);
    }

    public void SetZoomPercent(double percent) => SetZoomPercentAnchored(percent, null);

    private void SetZoomPercentAnchored(double percent, Point? cursorInViewport)
    {
        double clamped = Math.Clamp(percent, 25, 350);
        double oldZoom = _zoom;
        double newZoom = clamped / 100.0;
        double scaleRatio = oldZoom > 0 ? newZoom / oldZoom : 1.0;

        double relX = cursorInViewport?.X ?? OuterScrollViewer.ViewportWidth * 0.5;
        double relY = cursorInViewport?.Y ?? OuterScrollViewer.ViewportHeight * 0.5;
        double absX = OuterScrollViewer.HorizontalOffset + relX;
        double absY = OuterScrollViewer.VerticalOffset + relY;

        _zoom = newZoom;
        PaperScale.ScaleX = _zoom;
        PaperScale.ScaleY = _zoom;

        OuterScrollViewer.UpdateLayout();
        if (OuterScrollViewer.ScrollableWidth > 0)
            OuterScrollViewer.ScrollToHorizontalOffset(Math.Clamp(absX * scaleRatio - relX, 0, OuterScrollViewer.ScrollableWidth));
        if (OuterScrollViewer.ScrollableHeight > 0)
            OuterScrollViewer.ScrollToVerticalOffset(Math.Clamp(absY * scaleRatio - relY, 0, OuterScrollViewer.ScrollableHeight));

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

    public void FirstPage() => GoToPage(1);
    public void PreviousPage() => GoToPage(_currentPage - 1);
    public void NextPage() => GoToPage(_currentPage + 1);
    public void LastPage() => GoToPage(_totalPages);

    public void GoToPage(int pageNumber)
    {
        if (_parsed == null || _totalPages <= 1)
        {
            _currentPage = 1;
            return;
        }
        int target = Math.Clamp(pageNumber, 1, _totalPages);
        _currentPage = target;
        double ratio = (target - 1) / (double)(_totalPages - 1);
        OuterScrollViewer.ScrollToVerticalOffset(ratio * OuterScrollViewer.ScrollableHeight);
        RaiseStatusChanged();
    }

    public void RotateClockwise() { }
    public Task SaveAsync(string? outputPath = null, CancellationToken ct = default) => Task.CompletedTask;

    public ViewerDocumentInfo GetDocumentInfo()
    {
        if (_parsed == null)
            return new ViewerDocumentInfo("DOCX", "—", "—", 0, 0);

        long size = 0;
        try { if (System.IO.File.Exists(_parsed.FilePath)) size = new System.IO.FileInfo(_parsed.FilePath).Length; } catch { }
        double wIn = _parsed.PageWidthDip / 96.0;
        double hIn = _parsed.PageHeightDip / 96.0;
        return new ViewerDocumentInfo(
            _parsed.SourceFormatLabel,
            $"{wIn:0.0} × {hIn:0.0} in",
            $"{_parsed.WordCount:N0} words",
            size,
            _totalPages);
    }

    public IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord)
    {
        ClearSearchHighlights();
        if (string.IsNullOrWhiteSpace(query) || DocRichTextBox.Document == null)
            return [];

        var cmp = matchCase ? StringComparison.Ordinal : StringComparison.OrdinalIgnoreCase;
        var results = new List<ViewerSearchResult>();

        TextPointer? pos = DocRichTextBox.Document.ContentStart;
        while (pos != null && pos.CompareTo(DocRichTextBox.Document.ContentEnd) < 0)
        {
            if (pos.GetPointerContext(LogicalDirection.Forward) == TextPointerContext.Text)
            {
                string runText = pos.GetTextInRun(LogicalDirection.Forward);
                int idx = 0;
                while (idx < runText.Length)
                {
                    int found = runText.IndexOf(query, idx, cmp);
                    if (found < 0) break;

                    bool ok = true;
                    if (wholeWord)
                    {
                        bool leftOk = found == 0 || !char.IsLetterOrDigit(runText[found - 1]);
                        int endPos = found + query.Length;
                        bool rightOk = endPos >= runText.Length || !char.IsLetterOrDigit(runText[endPos]);
                        ok = leftOk && rightOk;
                    }

                    if (ok)
                    {
                        var start = pos.GetPositionAtOffset(found);
                        var end = pos.GetPositionAtOffset(found + query.Length);
                        if (start != null && end != null)
                        {
                            var range = new TextRange(start, end);
                            range.ApplyPropertyValue(TextElement.BackgroundProperty, new SolidColorBrush(Color.FromArgb(140, 250, 204, 21)));
                            _searchHits.Add(range);

                            int sCtx = Math.Max(0, found - 24);
                            int eCtx = Math.Min(runText.Length, found + query.Length + 24);
                            string snippet = runText[sCtx..eCtx].Trim();
                            results.Add(new ViewerSearchResult(results.Count, 1, snippet, $"Match {results.Count + 1}"));
                        }
                    }
                    idx = found + query.Length;
                }
            }
            pos = pos.GetNextContextPosition(LogicalDirection.Forward);
        }

        _activeHitIndex = _searchHits.Count > 0 ? 0 : -1;
        UpdateActiveHit();
        return results;
    }

    public int ActiveSearchIndex => _activeHitIndex;
    public void NavigateSearchMatch(int delta) => NavigateHit(delta);
    public void JumpToSearchMatch(int index)
    {
        if (index < 0 || index >= _searchHits.Count) return;
        _activeHitIndex = index;
        UpdateActiveHit();
    }
    public void ClearSearch() => ClearSearchHighlights();

    public void Print()
    {
        if (_parsed == null) return;
        var dlg = new PrintDialog();
        if (dlg.ShowDialog() == true)
        {
            var printDoc = DocumentLoader.ToFlowDocument(_parsed, forPrint: true);
            printDoc.PageWidth = dlg.PrintableAreaWidth;
            printDoc.PageHeight = dlg.PrintableAreaHeight;
            var paginator = ((IDocumentPaginatorSource)printDoc).DocumentPaginator;
            dlg.PrintDocument(paginator, System.IO.Path.GetFileName(_parsed.FilePath));
        }
    }

    public void StartPresentation() { }

    private void OuterScrollViewer_ScrollChanged(object sender, ScrollChangedEventArgs e)
    {
        if (_parsed == null || _totalPages <= 1) return;
        double maxScroll = Math.Max(1, OuterScrollViewer.ScrollableHeight);
        double progress = OuterScrollViewer.VerticalOffset / maxScroll;
        int estimatedPage = Math.Clamp((int)Math.Floor(progress * (_totalPages - 1)) + 1, 1, _totalPages);
        if (estimatedPage != _currentPage)
        {
            _currentPage = estimatedPage;
            RaiseStatusChanged();
        }
    }

    private void OuterScrollViewer_PreviewMouseWheel(object sender, MouseWheelEventArgs e)
    {
        if ((Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
        {
            Point cursorPos = e.GetPosition(OuterScrollViewer);
            double factor = e.Delta > 0 ? 1.15 : (1.0 / 1.15);
            SetZoomPercentAnchored(ZoomPercent * factor, cursorPos);
            e.Handled = true;
        }
    }

    private void OuterScrollViewer_PreviewMouseDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton == MouseButton.Middle)
        {
            _isPanning = true;
            _panLastPos = e.GetPosition(OuterScrollViewer);
            OuterScrollViewer.Cursor = Cursors.ScrollAll;
            OuterScrollViewer.CaptureMouse();
            e.Handled = true;
        }
    }

    private void OuterScrollViewer_PreviewMouseMove(object sender, MouseEventArgs e)
    {
        if (!_isPanning) return;
        Point cur = e.GetPosition(OuterScrollViewer);
        Vector delta = cur - _panLastPos;
        _panLastPos = cur;
        OuterScrollViewer.ScrollToHorizontalOffset(OuterScrollViewer.HorizontalOffset - delta.X);
        OuterScrollViewer.ScrollToVerticalOffset(OuterScrollViewer.VerticalOffset - delta.Y);
    }

    private void OuterScrollViewer_PreviewMouseUp(object sender, MouseButtonEventArgs e)
    {
        if (_isPanning && e.ChangedButton == MouseButton.Middle)
        {
            _isPanning = false;
            OuterScrollViewer.Cursor = null;
            if (OuterScrollViewer.IsMouseCaptured) OuterScrollViewer.ReleaseMouseCapture();
            e.Handled = true;
        }
    }

    private void FindTextBox_TextChanged(object sender, TextChangedEventArgs e) => ExecuteFind();

    private void FindTextBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter)
        {
            NavigateHit((Keyboard.Modifiers & ModifierKeys.Shift) == ModifierKeys.Shift ? -1 : 1);
            e.Handled = true;
        }
        else if (e.Key == Key.Escape)
        {
            CloseFindBar();
            e.Handled = true;
        }
    }

    private void ExecuteFind()
    {
        ClearSearchHighlights();
        string query = FindTextBox.Text;
        if (string.IsNullOrWhiteSpace(query) || DocRichTextBox.Document == null)
        {
            FindCountText.Text = "0 / 0";
            return;
        }

        TextPointer? pos = DocRichTextBox.Document.ContentStart;
        while (pos != null && pos.CompareTo(DocRichTextBox.Document.ContentEnd) < 0)
        {
            if (pos.GetPointerContext(LogicalDirection.Forward) == TextPointerContext.Text)
            {
                string runText = pos.GetTextInRun(LogicalDirection.Forward);
                int idx = 0;
                while (idx < runText.Length)
                {
                    int found = runText.IndexOf(query, idx, StringComparison.OrdinalIgnoreCase);
                    if (found < 0) break;

                    var start = pos.GetPositionAtOffset(found);
                    var end = pos.GetPositionAtOffset(found + query.Length);
                    if (start != null && end != null)
                    {
                        var range = new TextRange(start, end);
                        range.ApplyPropertyValue(TextElement.BackgroundProperty, new SolidColorBrush(Color.FromArgb(140, 250, 204, 21)));
                        _searchHits.Add(range);
                    }
                    idx = found + query.Length;
                }
            }
            pos = pos.GetNextContextPosition(LogicalDirection.Forward);
        }

        _activeHitIndex = _searchHits.Count > 0 ? 0 : -1;
        UpdateActiveHit();
    }

    private void NavigateHit(int delta)
    {
        if (_searchHits.Count == 0) return;
        _activeHitIndex = (_activeHitIndex + delta + _searchHits.Count) % _searchHits.Count;
        UpdateActiveHit();
    }

    private void UpdateActiveHit()
    {
        FindCountText.Text = _searchHits.Count == 0 ? "0 / 0" : $"{_activeHitIndex + 1} / {_searchHits.Count}";
        for (int i = 0; i < _searchHits.Count; i++)
        {
            var brush = i == _activeHitIndex
                ? new SolidColorBrush(Color.FromArgb(180, 234, 88, 12))
                : new SolidColorBrush(Color.FromArgb(140, 250, 204, 21));
            _searchHits[i].ApplyPropertyValue(TextElement.BackgroundProperty, brush);
        }

        if (_activeHitIndex >= 0 && _activeHitIndex < _searchHits.Count)
        {
            var hit = _searchHits[_activeHitIndex];
            DocRichTextBox.Selection.Select(hit.Start, hit.End);
            var rect = hit.Start.GetCharacterRect(LogicalDirection.Forward);
            double targetY = rect.Top * _zoom;
            OuterScrollViewer.ScrollToVerticalOffset(Math.Max(0, targetY - 120));
        }
    }

    private void ClearSearchHighlights()
    {
        foreach (var hit in _searchHits)
            hit.ApplyPropertyValue(TextElement.BackgroundProperty, DependencyProperty.UnsetValue);
        _searchHits.Clear();
        _activeHitIndex = -1;
    }

    private void CloseFindBar()
    {
        FindBar.Visibility = Visibility.Collapsed;
        ClearSearchHighlights();
    }

    private void FindPrev_Click(object sender, RoutedEventArgs e) => NavigateHit(-1);
    private void FindNext_Click(object sender, RoutedEventArgs e) => NavigateHit(1);
    private void FindClose_Click(object sender, RoutedEventArgs e) => CloseFindBar();
    private void OnFindExecuted(object sender, ExecutedRoutedEventArgs e) => ShowFind();
    private void OnPrintExecuted(object sender, ExecutedRoutedEventArgs e) => Print();

    private void RaiseStatusChanged() => StatusChanged?.Invoke(this, EventArgs.Empty);

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        SizeChanged -= OnControlSizeChanged;
        OuterScrollViewer.PreviewMouseDown -= OuterScrollViewer_PreviewMouseDown;
        OuterScrollViewer.PreviewMouseMove -= OuterScrollViewer_PreviewMouseMove;
        OuterScrollViewer.PreviewMouseUp -= OuterScrollViewer_PreviewMouseUp;
        _parsed = null;
        _searchHits.Clear();
        DocRichTextBox.Document = new FlowDocument();
    }
}
