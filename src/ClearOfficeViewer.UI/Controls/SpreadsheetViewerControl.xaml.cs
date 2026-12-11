using System.Collections.ObjectModel;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.SpreadsheetEngine;

namespace ClearOfficeViewer.UI.Controls;

public partial class SpreadsheetViewerControl : UserControl, IViewerControl
{
    private ParsedWorkbook? _workbook;
    private int _activeSheetIndex;
    private double _zoom = 1.0;
    private readonly List<SpreadsheetSearchHit> _searchHits = [];
    private int _activeSearchIndex = -1;
    private bool _disposed;

    public event EventHandler? StatusChanged;

    public string StatusPrimaryText
    {
        get
        {
            if (_workbook == null || _workbook.Sheets.Count == 0)
                return "No spreadsheet loaded";
            var ws = _workbook.Sheets[_activeSheetIndex];
            return $"{ws.Name}  ·  {ws.RowCount:N0} rows × {ws.ColumnCount} cols";
        }
    }

    public double ZoomPercent => Math.Round(_zoom * 100.0);
    public int CurrentPageNumber => _activeSheetIndex + 1;
    public int TotalPagesOrSlides => _workbook?.Sheets.Count ?? 0;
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

    public SpreadsheetViewerControl()
    {
        InitializeComponent();
    }

    public async Task LoadAsync(string filePath, DefaultZoomBehavior defaultZoom, CancellationToken ct = default)
    {
        var wb = await Task.Run(() => SpreadsheetLoader.Load(filePath), ct);
        if (_disposed || ct.IsCancellationRequested)
            return;

        _workbook = wb;
        _activeSheetIndex = 0;
        _searchHits.Clear();
        _activeSearchIndex = -1;

        BuildSheetTabs();
        DisplaySheet(0);
        SetZoomPercent(defaultZoom == DefaultZoomBehavior.ActualSize ? 100 : 100);
        RaiseStatusChanged();
    }

    private void BuildSheetTabs()
    {
        SheetTabsPanel.Children.Clear();
        if (_workbook == null) return;

        for (int i = 0; i < _workbook.Sheets.Count; i++)
        {
            int idx = i;
            var ws = _workbook.Sheets[i];
            var btn = new Button
            {
                Content = ws.Name,
                Tag = idx,
                Padding = new Thickness(10, 4, 10, 4),
                Margin = new Thickness(0, 0, 4, 0),
                FontSize = 12,
                Cursor = Cursors.Hand,
                BorderThickness = new Thickness(1),
                ClickMode = ClickMode.Release
            };
            btn.Click += (_, _) => DisplaySheet(idx);
            SheetTabsPanel.Children.Add(btn);
        }
        UpdateSheetTabStyles();
    }

    private void UpdateSheetTabStyles()
    {
        foreach (var child in SheetTabsPanel.Children.OfType<Button>())
        {
            bool active = child.Tag is int idx && idx == _activeSheetIndex;
            child.SetResourceReference(BackgroundProperty, active ? "PrimaryContainerBrush" : "SurfaceBrush");
            child.SetResourceReference(ForegroundProperty, active ? "OnPrimaryContainerBrush" : "OnSurfaceBrush");
            child.SetResourceReference(BorderBrushProperty, active ? "PrimaryBrush" : "BorderBrush");
            child.FontWeight = active ? FontWeights.SemiBold : FontWeights.Normal;
        }
    }

    public void DisplaySheet(int sheetIndex)
    {
        if (_workbook == null || _workbook.Sheets.Count == 0) return;
        _activeSheetIndex = Math.Clamp(sheetIndex, 0, _workbook.Sheets.Count - 1);
        var ws = _workbook.Sheets[_activeSheetIndex];

        SheetGrid.Columns.Clear();
        int colCount = Math.Max(1, ws.ColumnCount);

        for (int c = 0; c < colCount; c++)
        {
            double width = c < ws.ColumnWidthsPx.Count ? ws.ColumnWidthsPx[c] : 100;
            var col = new DataGridTemplateColumn
            {
                Header = SpreadsheetLoader.GetColumnLetter(c),
                Width = new DataGridLength(width),
                CellTemplate = CreateCellTemplate(c)
            };
            SheetGrid.Columns.Add(col);
        }

        var rows = new ObservableCollection<SheetRowVm>();
        for (int r = 0; r < ws.Rows.Count; r++)
        {
            rows.Add(new SheetRowVm(r + 1, ws.Rows[r]));
        }

        SheetGrid.LoadingRow -= SheetGrid_LoadingRow;
        SheetGrid.LoadingRow += SheetGrid_LoadingRow;
        SheetGrid.ItemsSource = rows;

        SheetStatsText.Text = $"{ws.RowCount:N0} rows · {ws.ColumnCount} columns";
        CellAddressText.Text = "A1";
        FormulaPreviewBox.Text = ws.Rows.Count > 0 && ws.Rows[0].Count > 0 ? ws.Rows[0][0].DisplayText : string.Empty;
        UpdateSheetTabStyles();
        RaiseStatusChanged();
    }

    private static void SheetGrid_LoadingRow(object? sender, DataGridRowEventArgs e)
    {
        if (e.Row.Item is SheetRowVm vm)
            e.Row.Header = vm.RowNumber.ToString();
    }

    private static DataTemplate CreateCellTemplate(int colIndex)
    {
        var template = new DataTemplate();

        var borderFactory = new FrameworkElementFactory(typeof(Border));
        borderFactory.SetBinding(Border.BackgroundProperty, new Binding($"[{colIndex}].BackgroundBrush"));
        borderFactory.SetValue(Border.PaddingProperty, new Thickness(6, 3, 6, 3));

        var textFactory = new FrameworkElementFactory(typeof(TextBlock));
        textFactory.SetBinding(TextBlock.TextProperty, new Binding($"[{colIndex}].Text"));
        textFactory.SetBinding(TextBlock.FontWeightProperty, new Binding($"[{colIndex}].FontWeight"));
        textFactory.SetBinding(TextBlock.FontStyleProperty, new Binding($"[{colIndex}].FontStyle"));
        textFactory.SetBinding(TextBlock.TextDecorationsProperty, new Binding($"[{colIndex}].Decorations"));
        textFactory.SetBinding(TextBlock.ForegroundProperty, new Binding($"[{colIndex}].ForegroundBrush"));
        textFactory.SetBinding(TextBlock.HorizontalAlignmentProperty, new Binding($"[{colIndex}].HAlign"));
        textFactory.SetValue(TextBlock.VerticalAlignmentProperty, VerticalAlignment.Center);
        textFactory.SetValue(TextBlock.TextTrimmingProperty, TextTrimming.CharacterEllipsis);

        borderFactory.AppendChild(textFactory);
        template.VisualTree = borderFactory;
        return template;
    }

    private void SheetGrid_SelectedCellsChanged(object sender, SelectedCellsChangedEventArgs e)
    {
        if (SheetGrid.SelectedCells.Count == 0) return;
        var cellInfo = SheetGrid.SelectedCells[0];
        if (cellInfo.Item is SheetRowVm row && cellInfo.Column != null)
        {
            int colIdx = cellInfo.Column.DisplayIndex;
            string addr = $"{SpreadsheetLoader.GetColumnLetter(colIdx)}{row.RowNumber}";
            CellAddressText.Text = addr;
            var vm = row[colIdx];
            FormulaPreviewBox.Text = !string.IsNullOrEmpty(vm.Formula) ? vm.Formula : vm.Text;
        }
    }

    private void SheetGrid_PreviewMouseWheel(object sender, MouseWheelEventArgs e)
    {
        if ((Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
        {
            if (e.Delta > 0) ZoomIn();
            else ZoomOut();
            e.Handled = true;
        }
    }

    public void ZoomIn() => SetZoomPercent(ZoomPercent * 1.15);
    public void ZoomOut() => SetZoomPercent(ZoomPercent / 1.15);

    public void FitWidth()
    {
        if (_workbook == null || _workbook.Sheets.Count == 0)
        {
            SetZoomPercent(100);
            return;
        }
        var ws = _workbook.Sheets[_activeSheetIndex];
        double totalColsWidth = SheetGrid.RowHeaderWidth + ws.ColumnWidthsPx.Sum();
        double availW = Math.Max(300, SheetGrid.ActualWidth - 28);
        if (totalColsWidth > 1 && availW > 100)
        {
            double targetPct = Math.Clamp((availW / totalColsWidth) * 100.0, 50, 200);
            SetZoomPercent(targetPct);
        }
        else
        {
            SetZoomPercent(100);
        }
    }

    public void FitPage() => SetZoomPercent(100);

    public void SetZoomPercent(double percent)
    {
        double clamped = Math.Clamp(percent, 50, 250);
        _zoom = clamped / 100.0;
        GridScale.ScaleX = _zoom;
        GridScale.ScaleY = _zoom;
        RaiseStatusChanged();
    }

    public void ShowFind() { }

    public void FirstPage() => DisplaySheet(0);
    public void PreviousPage() => DisplaySheet(_activeSheetIndex - 1);
    public void NextPage() => DisplaySheet(_activeSheetIndex + 1);
    public void LastPage() => DisplaySheet((_workbook?.Sheets.Count ?? 1) - 1);
    public void GoToPage(int pageNumber) => DisplaySheet(pageNumber - 1);
    public void RotateClockwise() { }
    public Task SaveAsync(string? outputPath = null, CancellationToken ct = default) => Task.CompletedTask;

    public ViewerDocumentInfo GetDocumentInfo()
    {
        if (_workbook == null)
            return new ViewerDocumentInfo("XLSX", "—", "—", 0, 0);

        long size = 0;
        try { if (File.Exists(_workbook.FilePath)) size = new FileInfo(_workbook.FilePath).Length; } catch { }
        var ws = _workbook.Sheets[_activeSheetIndex];
        return new ViewerDocumentInfo(
            _workbook.SourceFormatLabel,
            $"{ws.RowCount:N0} rows × {ws.ColumnCount} cols",
            $"{_workbook.Sheets.Count} worksheet(s)",
            size,
            _workbook.Sheets.Count);
    }

    public IReadOnlyList<ViewerSearchResult> ExecuteSearch(string query, bool matchCase, bool wholeWord)
    {
        _searchHits.Clear();
        _activeSearchIndex = -1;
        if (_workbook == null || string.IsNullOrWhiteSpace(query))
            return [];

        var cmp = matchCase ? StringComparison.Ordinal : StringComparison.OrdinalIgnoreCase;
        var results = new List<ViewerSearchResult>();

        for (int s = 0; s < _workbook.Sheets.Count; s++)
        {
            var ws = _workbook.Sheets[s];
            for (int r = 0; r < ws.Rows.Count; r++)
            {
                var row = ws.Rows[r];
                for (int c = 0; c < row.Count; c++)
                {
                    string text = row[c].DisplayText;
                    if (string.IsNullOrEmpty(text)) continue;

                    bool matched = wholeWord
                        ? string.Equals(text.Trim(), query.Trim(), cmp)
                        : text.Contains(query, cmp);

                    if (matched)
                    {
                        string addr = $"{SpreadsheetLoader.GetColumnLetter(c)}{r + 1}";
                        _searchHits.Add(new SpreadsheetSearchHit(s, r, c));
                        results.Add(new ViewerSearchResult(results.Count, s + 1, $"{addr}: {text}", ws.Name));
                    }
                }
            }
        }

        if (_searchHits.Count > 0)
            JumpToSearchMatch(0);

        return results;
    }

    public int ActiveSearchIndex => _activeSearchIndex;

    public void NavigateSearchMatch(int delta)
    {
        if (_searchHits.Count == 0) return;
        JumpToSearchMatch((_activeSearchIndex + delta + _searchHits.Count) % _searchHits.Count);
    }

    public void JumpToSearchMatch(int index)
    {
        if (index < 0 || index >= _searchHits.Count) return;
        _activeSearchIndex = index;
        var hit = _searchHits[index];
        if (hit.SheetIndex != _activeSheetIndex)
            DisplaySheet(hit.SheetIndex);

        if (SheetGrid.ItemsSource is ObservableCollection<SheetRowVm> rows && hit.RowIndex < rows.Count && hit.ColIndex < SheetGrid.Columns.Count)
        {
            var rowItem = rows[hit.RowIndex];
            var col = SheetGrid.Columns[hit.ColIndex];
            SheetGrid.ScrollIntoView(rowItem, col);
            SheetGrid.SelectedCells.Clear();
            SheetGrid.SelectedCells.Add(new DataGridCellInfo(rowItem, col));
        }
    }

    public void ClearSearch()
    {
        _searchHits.Clear();
        _activeSearchIndex = -1;
    }

    public void Print()
    {
        if (_workbook == null || _workbook.Sheets.Count == 0) return;
        var ws = _workbook.Sheets[_activeSheetIndex];
        var dlg = new PrintDialog();
        if (dlg.ShowDialog() != true) return;

        var flow = new FlowDocument
        {
            PageWidth = dlg.PrintableAreaWidth,
            PageHeight = dlg.PrintableAreaHeight,
            PagePadding = new Thickness(32),
            FontFamily = new FontFamily("Segoe UI"),
            FontSize = 10.5
        };
        flow.Blocks.Add(new Paragraph(new Run($"{_workbook.Title} — {ws.Name}")) { FontSize = 14, FontWeight = FontWeights.Bold });

        var tbl = new Table { CellSpacing = 0, BorderBrush = Brushes.Gray, BorderThickness = new Thickness(0.5) };
        int maxCols = Math.Min(ws.ColumnCount, 12);
        for (int c = 0; c < maxCols; c++) tbl.Columns.Add(new TableColumn());

        var rg = new TableRowGroup();
        foreach (var srcRow in ws.Rows.Take(500))
        {
            var tr = new TableRow();
            for (int c = 0; c < maxCols; c++)
            {
                string txt = c < srcRow.Count ? srcRow[c].DisplayText : string.Empty;
                tr.Cells.Add(new TableCell(new Paragraph(new Run(txt)) { Margin = new Thickness(0) })
                {
                    BorderBrush = Brushes.LightGray,
                    BorderThickness = new Thickness(0.5),
                    Padding = new Thickness(4, 2, 4, 2)
                });
            }
            rg.Rows.Add(tr);
        }
        tbl.RowGroups.Add(rg);
        flow.Blocks.Add(tbl);

        dlg.PrintDocument(((IDocumentPaginatorSource)flow).DocumentPaginator, $"{_workbook.Title} - {ws.Name}");
    }

    public void StartPresentation() { }
    private void RaiseStatusChanged() => StatusChanged?.Invoke(this, EventArgs.Empty);

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        SheetGrid.ItemsSource = null;
        _workbook = null;
    }

    private sealed record SpreadsheetSearchHit(int SheetIndex, int RowIndex, int ColIndex);

    private sealed class SheetRowVm
    {
        private static readonly SheetCellVm EmptyCell = new(new ParsedCell());
        private readonly List<SheetCellVm> _cells;

        public int RowNumber { get; }

        public SheetRowVm(int rowNumber, List<ParsedCell> cells)
        {
            RowNumber = rowNumber;
            _cells = cells.Select(c => new SheetCellVm(c)).ToList();
        }

        public SheetCellVm this[int colIndex] =>
            colIndex >= 0 && colIndex < _cells.Count ? _cells[colIndex] : EmptyCell;
    }

    private sealed class SheetCellVm
    {
        private static readonly Brush DefaultBg = Brushes.Transparent;
        private static readonly Brush DefaultFg = CreateFrozenBrush(Color.FromRgb(32, 33, 36));

        public string Text { get; }
        public string? Formula { get; }
        public FontWeight FontWeight { get; }
        public FontStyle FontStyle { get; }
        public TextDecorationCollection? Decorations { get; }
        public Brush BackgroundBrush { get; }
        public Brush ForegroundBrush { get; }
        public HorizontalAlignment HAlign { get; }

        public SheetCellVm(ParsedCell cell)
        {
            Text = cell.DisplayText;
            Formula = cell.Formula;
            FontWeight = cell.Bold ? FontWeights.Bold : FontWeights.Normal;
            FontStyle = cell.Italic ? FontStyles.Italic : FontStyles.Normal;
            Decorations = cell.Underline ? TextDecorations.Underline : null;
            BackgroundBrush = TryParseBrush(cell.BackgroundHex) ?? DefaultBg;
            ForegroundBrush = TryParseBrush(cell.FontColorHex) ?? DefaultFg;
            HAlign = cell.Alignment switch
            {
                CellHorizontalAlign.Center => HorizontalAlignment.Center,
                CellHorizontalAlign.Right => HorizontalAlignment.Right,
                _ => HorizontalAlignment.Left
            };
        }

        private static Brush? TryParseBrush(string? hex)
        {
            if (string.IsNullOrWhiteSpace(hex)) return null;
            try
            {
                if (ColorConverter.ConvertFromString(hex) is Color c)
                    return CreateFrozenBrush(c);
            }
            catch
            {
                // Ignore invalid color.
            }
            return null;
        }

        private static Brush CreateFrozenBrush(Color c)
        {
            var b = new SolidColorBrush(c);
            b.Freeze();
            return b;
        }
    }
}
