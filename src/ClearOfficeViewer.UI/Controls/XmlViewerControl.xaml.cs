using System.Globalization;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using ClearOfficeViewer.DocumentEngine;

namespace ClearOfficeViewer.UI.Controls;

public partial class XmlViewerControl : UserControl, IViewerControl
{
    private ParsedXmlDocument? _doc;
    private double _zoom = 1.0;
    private readonly List<TextRange> _searchHits = [];
    private int _activeHitIndex = -1;
    private bool _wordWrap;
    private bool _disposed;

    private static readonly SolidColorBrush BracketBrush = Freeze(88, 96, 105);
    private static readonly SolidColorBrush TagNameBrush = Freeze(29, 78, 216);
    private static readonly SolidColorBrush AttrNameBrush = Freeze(14, 116, 144);
    private static readonly SolidColorBrush AttrValueBrush = Freeze(180, 83, 9);
    private static readonly SolidColorBrush CommentBrush = Freeze(107, 114, 128);
    private static readonly SolidColorBrush ContentBrush = Freeze(31, 41, 55);
    private static readonly SolidColorBrush LineNumberBrush = Freeze(148, 163, 184);

    public event EventHandler? StatusChanged;

    public string StatusPrimaryText => _doc == null
        ? "No XML loaded"
        : $"<{_doc.RootElementName}> · {_doc.Lines.Count:N0} lines";

    public double ZoomPercent => Math.Round(_zoom * 100.0);
    public int CurrentPageNumber => 1;
    public int TotalPagesOrSlides => 1;
    public bool SupportsFind => true;
    public bool SupportsPrint => _doc != null;
    public bool SupportsPresentation => false;
    public bool SupportsSave => false;
    public bool SupportsRotate => false;
    public bool SupportsPageLayout => false;
    public bool SupportsAnnotations => false;
    public bool HasUnsavedChanges => false;
    public int UnsavedChangeCount => 0;
    public PdfPageLayoutMode PageLayout { get; set; } = PdfPageLayoutMode.Continuous;

    public XmlViewerControl()
    {
        InitializeComponent();
        SizeChanged += OnControlSizeChanged;
    }

    private void OnControlSizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (!_disposed) ApplyLayoutSizing();
    }

    public async Task LoadAsync(string filePath, DefaultZoomBehavior defaultZoom, CancellationToken ct = default)
    {
        var parsed = await Task.Run(() => XmlDocumentParser.Load(filePath), ct);
        if (_disposed || ct.IsCancellationRequested)
            return;

        _doc = parsed;
        string statusFlag = parsed.IsWellFormed ? "Well-formed" : "Formatted (raw fallback)";
        string truncFlag = parsed.IsTruncated ? " · Truncated" : string.Empty;
        XmlSummaryText.Text = $"Root: <{parsed.RootElementName}> · {parsed.Lines.Count:N0} lines · {parsed.ElementCount:N0} tags · {statusFlag}{truncFlag}";

        RenderXmlFlowDocument();
        SetZoomPercent(defaultZoom == DefaultZoomBehavior.ActualSize ? 100 : 100);
        RaiseStatusChanged();
    }

    private void RenderXmlFlowDocument()
    {
        if (_doc == null) return;
        int gutterChars = Math.Max(3, _doc.Lines.Count.ToString(CultureInfo.InvariantCulture).Length);

        var flow = new FlowDocument
        {
            FontFamily = new FontFamily("Consolas, Cascadia Mono, Courier New"),
            FontSize = 13.5 * _zoom,
            Background = Brushes.White,
            Foreground = ContentBrush,
            PagePadding = new Thickness(0),
            ColumnWidth = double.PositiveInfinity
        };

        var para = new Paragraph
        {
            Margin = new Thickness(0),
            LineHeight = 20.5 * _zoom
        };

        for (int i = 0; i < _doc.Lines.Count; i++)
        {
            string lineNum = (i + 1).ToString(CultureInfo.InvariantCulture).PadLeft(gutterChars) + "  ";
            para.Inlines.Add(new Run(lineNum) { Foreground = LineNumberBrush });
            AppendHighlightedXmlLine(para.Inlines, _doc.Lines[i]);
            if (i < _doc.Lines.Count - 1)
                para.Inlines.Add(new LineBreak());
        }

        flow.Blocks.Add(para);
        XmlRichTextBox.Document = flow;
        ApplyLayoutSizing();
    }

    private void ApplyLayoutSizing()
    {
        double viewportW = Math.Max(680, XmlScrollViewer.ActualWidth - 56);
        if (_wordWrap)
        {
            XmlPaperBorder.Width = viewportW;
            XmlRichTextBox.Document.PageWidth = Math.Max(300, viewportW - 40);
        }
        else
        {
            XmlPaperBorder.Width = double.NaN;
            XmlPaperBorder.MinWidth = viewportW;
            int maxLineLen = _doc?.Lines.Max(l => l.Length) ?? 80;
            double charWidth = 8.2 * _zoom;
            XmlRichTextBox.Document.PageWidth = Math.Max(viewportW - 40, (maxLineLen + 10) * charWidth);
        }
    }

    private static void AppendHighlightedXmlLine(InlineCollection inlines, string line)
    {
        int i = 0;
        while (i < line.Length)
        {
            if (line.AsSpan(i).StartsWith("<!--", StringComparison.Ordinal))
            {
                int end = line.IndexOf("-->", i + 4, StringComparison.Ordinal);
                int stop = end < 0 ? line.Length : end + 3;
                inlines.Add(new Run(line[i..stop]) { Foreground = CommentBrush });
                i = stop;
                continue;
            }

            int lt = line.IndexOf('<', i);
            if (lt < 0)
            {
                inlines.Add(new Run(line[i..]) { Foreground = ContentBrush });
                break;
            }

            if (lt > i)
                inlines.Add(new Run(line[i..lt]) { Foreground = ContentBrush });

            int gt = line.IndexOf('>', lt + 1);
            if (gt < 0)
            {
                inlines.Add(new Run(line[lt..]) { Foreground = TagNameBrush });
                break;
            }

            AppendTagTokens(inlines, line[lt..(gt + 1)]);
            i = gt + 1;
        }
    }

    private static void AppendTagTokens(InlineCollection inlines, string token)
    {
        string prefix = token.StartsWith("</", StringComparison.Ordinal) ? "</"
            : token.StartsWith("<?", StringComparison.Ordinal) ? "<?"
            : token.StartsWith("<!", StringComparison.Ordinal) ? "<!"
            : "<";
        string suffix = token.EndsWith("/>", StringComparison.Ordinal) ? "/>"
            : token.EndsWith("?>", StringComparison.Ordinal) ? "?>"
            : ">";

        inlines.Add(new Run(prefix) { Foreground = BracketBrush });
        int idx = prefix.Length;
        int innerEnd = Math.Max(idx, token.Length - suffix.Length);

        int nameEnd = idx;
        while (nameEnd < innerEnd && !char.IsWhiteSpace(token[nameEnd]))
            nameEnd++;
        if (nameEnd > idx)
            inlines.Add(new Run(token[idx..nameEnd]) { Foreground = TagNameBrush, FontWeight = FontWeights.SemiBold });
        idx = nameEnd;

        while (idx < innerEnd)
        {
            char ch = token[idx];
            if (char.IsWhiteSpace(ch) || ch == '=')
            {
                inlines.Add(new Run(ch.ToString()) { Foreground = BracketBrush });
                idx++;
            }
            else if (ch == '"' || ch == '\'')
            {
                int close = token.IndexOf(ch, idx + 1);
                int end = close > idx && close < innerEnd ? close + 1 : innerEnd;
                inlines.Add(new Run(token[idx..end]) { Foreground = AttrValueBrush });
                idx = end;
            }
            else
            {
                int attrEnd = idx;
                while (attrEnd < innerEnd && !char.IsWhiteSpace(token[attrEnd]) && token[attrEnd] != '=' && token[attrEnd] != '"' && token[attrEnd] != '\'')
                    attrEnd++;
                inlines.Add(new Run(token[idx..attrEnd]) { Foreground = AttrNameBrush });
                idx = attrEnd;
            }
        }

        inlines.Add(new Run(suffix) { Foreground = BracketBrush });
    }

    public void ZoomIn() => SetZoomPercent(ZoomPercent * 1.15);
    public void ZoomOut() => SetZoomPercent(ZoomPercent / 1.15);
    public void FitWidth() => SetZoomPercent(100);
    public void FitPage() => SetZoomPercent(100);

    public void SetZoomPercent(double percent)
    {
        double prevH = XmlScrollViewer.ScrollableHeight;
        double prevV = XmlScrollViewer.VerticalOffset;
        double ratio = prevH > 0 ? prevV / prevH : 0;

        _zoom = Math.Clamp(percent, 50, 350) / 100.0;
        if (XmlRichTextBox.Document != null)
        {
            XmlRichTextBox.Document.FontSize = 13.5 * _zoom;
            foreach (var b in XmlRichTextBox.Document.Blocks.OfType<Paragraph>())
                b.LineHeight = 20.5 * _zoom;
            ApplyLayoutSizing();
        }

        XmlScrollViewer.UpdateLayout();
        if (XmlScrollViewer.ScrollableHeight > 0)
            XmlScrollViewer.ScrollToVerticalOffset(ratio * XmlScrollViewer.ScrollableHeight);

        RaiseStatusChanged();
    }

    private void XmlScrollViewer_PreviewMouseWheel(object sender, MouseWheelEventArgs e)
    {
        if ((Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
        {
            if (e.Delta > 0) ZoomIn();
            else ZoomOut();
            e.Handled = true;
        }
    }

    private void WordWrapCheckBox_Changed(object sender, RoutedEventArgs e)
    {
        _wordWrap = WordWrapCheckBox.IsChecked == true;
        ApplyLayoutSizing();
    }

    private void CopyXml_Click(object sender, RoutedEventArgs e)
    {
        if (_doc == null || string.IsNullOrEmpty(_doc.FormattedText)) return;
        try { Clipboard.SetDataObject(_doc.FormattedText, true); }
        catch (Exception ex) { AppLogger.Instance.Warn(nameof(XmlViewerControl), $"Copy failed: {ex.Message}"); }
    }

    public IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord)
    {
        ClearSearch();
        if (string.IsNullOrWhiteSpace(query) || XmlRichTextBox.Document == null)
            return [];

        var cmp = matchCase ? StringComparison.Ordinal : StringComparison.OrdinalIgnoreCase;
        var results = new List<ViewerSearchResult>();

        TextPointer? pos = XmlRichTextBox.Document.ContentStart;
        while (pos != null && pos.CompareTo(XmlRichTextBox.Document.ContentEnd) < 0)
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
                            results.Add(new ViewerSearchResult(results.Count, 1, runText.Trim(), $"Match {results.Count + 1}"));
                        }
                    }
                    idx = found + query.Length;
                }
            }
            pos = pos.GetNextContextPosition(LogicalDirection.Forward);
        }

        if (_searchHits.Count > 0)
            JumpToSearchMatch(0);
        return results;
    }

    public int ActiveSearchIndex => _activeHitIndex;
    public void NavigateSearchMatch(int delta)
    {
        if (_searchHits.Count == 0) return;
        JumpToSearchMatch((_activeHitIndex + delta + _searchHits.Count) % _searchHits.Count);
    }

    public void JumpToSearchMatch(int index)
    {
        if (index < 0 || index >= _searchHits.Count) return;
        _activeHitIndex = index;
        for (int i = 0; i < _searchHits.Count; i++)
        {
            var b = i == _activeHitIndex
                ? new SolidColorBrush(Color.FromArgb(190, 234, 88, 12))
                : new SolidColorBrush(Color.FromArgb(140, 250, 204, 21));
            _searchHits[i].ApplyPropertyValue(TextElement.BackgroundProperty, b);
        }
        var hit = _searchHits[_activeHitIndex];
        var rect = hit.Start.GetCharacterRect(LogicalDirection.Forward);
        XmlScrollViewer.ScrollToVerticalOffset(Math.Max(0, rect.Top - 120));
    }

    public void ClearSearch()
    {
        foreach (var hit in _searchHits)
            hit.ApplyPropertyValue(TextElement.BackgroundProperty, DependencyProperty.UnsetValue);
        _searchHits.Clear();
        _activeHitIndex = -1;
    }

    public void ShowFind() { }
    public void Print()
    {
        if (_doc == null || XmlRichTextBox.Document == null) return;
        var dlg = new PrintDialog();
        if (dlg.ShowDialog() == true)
        {
            var paginator = ((IDocumentPaginatorSource)XmlRichTextBox.Document).DocumentPaginator;
            dlg.PrintDocument(paginator, _doc.FileName);
        }
    }

    public void StartPresentation() { }
    public void FirstPage() => XmlScrollViewer.ScrollToHome();
    public void PreviousPage() => XmlScrollViewer.PageUp();
    public void NextPage() => XmlScrollViewer.PageDown();
    public void LastPage() => XmlScrollViewer.ScrollToEnd();
    public void GoToPage(int pageNumber) { }
    public void RotateClockwise() { }
    public Task SaveAsync(string? outputPath = null, CancellationToken ct = default) => Task.CompletedTask;

    public ViewerDocumentInfo GetDocumentInfo()
    {
        if (_doc == null) return new ViewerDocumentInfo("XML", "—", "—", 0, 0);
        return new ViewerDocumentInfo(
            "XML",
            $"{_doc.Lines.Count:N0} lines",
            $"<{_doc.RootElementName}> · {_doc.ElementCount:N0} tags",
            _doc.FileSizeBytes,
            1);
    }

    private void RaiseStatusChanged() => StatusChanged?.Invoke(this, EventArgs.Empty);

    private static SolidColorBrush Freeze(byte r, byte g, byte b)
    {
        var brush = new SolidColorBrush(Color.FromRgb(r, g, b));
        brush.Freeze();
        return brush;
    }

    private void OnFindExecuted(object sender, ExecutedRoutedEventArgs e) { }
    private void OnPrintExecuted(object sender, ExecutedRoutedEventArgs e) => Print();

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        SizeChanged -= OnControlSizeChanged;
        _doc = null;
        _searchHits.Clear();
    }
}
