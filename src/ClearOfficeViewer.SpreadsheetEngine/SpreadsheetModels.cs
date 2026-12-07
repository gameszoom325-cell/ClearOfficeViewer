namespace ClearOfficeViewer.SpreadsheetEngine;

public enum CellHorizontalAlign
{
    Left,
    Center,
    Right
}

public sealed class ParsedWorkbook
{
    public string FilePath { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string SourceFormatLabel { get; set; } = "XLSX";
    public List<ParsedWorksheet> Sheets { get; } = [];
}

public sealed class ParsedWorksheet
{
    public string Name { get; set; } = "Sheet1";
    public int ColumnCount { get; set; }
    public int RowCount => Rows.Count;
    public List<double> ColumnWidthsPx { get; } = [];
    public List<List<ParsedCell>> Rows { get; } = [];
    public List<CellMergeRange> MergedRanges { get; } = [];
}

public sealed record CellMergeRange(int FirstRow, int LastRow, int FirstColumn, int LastColumn);

public sealed class ParsedCell
{
    public string DisplayText { get; set; } = string.Empty;
    public string? Formula { get; set; }
    public bool Bold { get; set; }
    public bool Italic { get; set; }
    public bool Underline { get; set; }
    public string? FontColorHex { get; set; }
    public string? BackgroundHex { get; set; }
    public double FontSizePt { get; set; } = 11;
    public CellHorizontalAlign Alignment { get; set; } = CellHorizontalAlign.Left;
    public bool IsNumeric { get; set; }
}
