using System.IO;
using System.Text;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;
using NPOI.HSSF.UserModel;
using NPOI.HSSF.Util;
using NPOI.SS.UserModel;
using NPOI.XSSF.UserModel;

namespace ClearOfficeViewer.SpreadsheetEngine;

public static class SpreadsheetLoader
{
    private const int MaxDisplayRowsPerSheet = 25000;
    private const int MaxDisplayColsPerSheet = 256;

    public static ParsedWorkbook Load(string filePath)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("Spreadsheet file not found.", filePath);

        string fullPath = Path.GetFullPath(filePath);
        var kind = FileFormatDetector.DetectFromFile(fullPath);

        return kind switch
        {
            SupportedFileKind.Csv => LoadCsv(fullPath),
            SupportedFileKind.SpreadsheetLegacy => LoadExcel(fullPath, "XLS"),
            SupportedFileKind.SpreadsheetOpenXml => LoadExcel(fullPath, "XLSX"),
            _ => Path.GetExtension(fullPath).Equals(".csv", StringComparison.OrdinalIgnoreCase)
                ? LoadCsv(fullPath)
                : LoadExcel(fullPath, Path.GetExtension(fullPath).TrimStart('.').ToUpperInvariant())
        };
    }

    public static ParsedWorkbook LoadCsv(string filePath)
    {
        var wb = new ParsedWorkbook
        {
            FilePath = filePath,
            Title = Path.GetFileNameWithoutExtension(filePath),
            SourceFormatLabel = "CSV"
        };

        var sheet = new ParsedWorksheet { Name = Path.GetFileNameWithoutExtension(filePath) };
        string content = File.ReadAllText(filePath, Encoding.UTF8);
        char delimiter = DetectCsvDelimiter(content);

        var parsedRows = ParseCsvRows(content, delimiter, MaxDisplayRowsPerSheet);
        int maxCols = 1;
        foreach (var r in parsedRows)
            if (r.Count > maxCols) maxCols = Math.Min(r.Count, MaxDisplayColsPerSheet);

        sheet.ColumnCount = maxCols;
        double[] widths = new double[maxCols];
        Array.Fill(widths, 90.0);

        for (int rIdx = 0; rIdx < parsedRows.Count; rIdx++)
        {
            var srcRow = parsedRows[rIdx];
            var outRow = new List<ParsedCell>(maxCols);
            for (int cIdx = 0; cIdx < maxCols; cIdx++)
            {
                string val = cIdx < srcRow.Count ? srcRow[cIdx] : string.Empty;
                bool isNum = double.TryParse(val, out _);
                bool isHeader = rIdx == 0;
                widths[cIdx] = Math.Clamp(Math.Max(widths[cIdx], val.Length * 7.5 + 22), 70, 320);

                outRow.Add(new ParsedCell
                {
                    DisplayText = val,
                    Bold = isHeader,
                    BackgroundHex = isHeader ? "#F3F4F6" : null,
                    Alignment = isNum && !isHeader ? CellHorizontalAlign.Right : CellHorizontalAlign.Left,
                    IsNumeric = isNum
                });
            }
            sheet.Rows.Add(outRow);
        }

        sheet.ColumnWidthsPx.AddRange(widths);
        wb.Sheets.Add(sheet);
        return wb;
    }

    private static ParsedWorkbook LoadExcel(string filePath, string label)
    {
        using var fs = new FileStream(filePath, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
        IWorkbook workbook = WorkbookFactory.Create(fs);
        var formatter = new DataFormatter();
        IFormulaEvaluator? evaluator = null;
        try
        {
            evaluator = workbook.GetCreationHelper().CreateFormulaEvaluator();
        }
        catch (Exception ex)
        {
            AppLogger.Instance.Warn(nameof(SpreadsheetLoader), $"Formula evaluator unavailable: {ex.Message}");
        }

        var parsed = new ParsedWorkbook
        {
            FilePath = filePath,
            Title = Path.GetFileNameWithoutExtension(filePath),
            SourceFormatLabel = string.IsNullOrWhiteSpace(label) ? "XLSX" : label
        };

        for (int s = 0; s < workbook.NumberOfSheets; s++)
        {
            ISheet srcSheet = workbook.GetSheetAt(s);
            if (srcSheet == null) continue;

            var ws = new ParsedWorksheet
            {
                Name = string.IsNullOrWhiteSpace(srcSheet.SheetName) ? $"Sheet {s + 1}" : srcSheet.SheetName
            };

            int lastRow = Math.Min(srcSheet.LastRowNum, MaxDisplayRowsPerSheet - 1);
            int maxCols = 0;
            for (int r = 0; r <= lastRow; r++)
            {
                IRow? row = srcSheet.GetRow(r);
                if (row != null && row.LastCellNum > maxCols)
                    maxCols = row.LastCellNum;
            }
            maxCols = Math.Clamp(maxCols, 1, MaxDisplayColsPerSheet);
            ws.ColumnCount = maxCols;

            double[] widths = new double[maxCols];
            for (int c = 0; c < maxCols; c++)
            {
                double px = 100;
                try
                {
                    double charWidth = srcSheet.GetColumnWidth(c) / 256.0;
                    if (charWidth > 0)
                        px = Math.Clamp(charWidth * 7.5 + 16, 48, 380);
                }
                catch
                {
                    // Fallback to default width.
                }
                widths[c] = px;
            }

            for (int m = 0; m < srcSheet.NumMergedRegions; m++)
            {
                var region = srcSheet.GetMergedRegion(m);
                if (region != null)
                    ws.MergedRanges.Add(new CellMergeRange(region.FirstRow, region.LastRow, region.FirstColumn, region.LastColumn));
            }

            for (int r = 0; r <= lastRow; r++)
            {
                IRow? srcRow = srcSheet.GetRow(r);
                var rowCells = new List<ParsedCell>(maxCols);

                for (int c = 0; c < maxCols; c++)
                {
                    ICell? cell = srcRow?.GetCell(c);
                    if (cell == null)
                    {
                        rowCells.Add(new ParsedCell());
                        continue;
                    }

                    string text = string.Empty;
                    string? formula = null;
                    bool isNumeric = cell.CellType == CellType.Numeric;
                    try
                    {
                        if (cell.CellType == CellType.Formula)
                        {
                            formula = "=" + cell.CellFormula;
                            text = evaluator != null
                                ? formatter.FormatCellValue(cell, evaluator)
                                : formatter.FormatCellValue(cell);
                            isNumeric = cell.CachedFormulaResultType == CellType.Numeric;
                        }
                        else
                        {
                            text = formatter.FormatCellValue(cell);
                        }
                    }
                    catch
                    {
                        text = cell.ToString() ?? string.Empty;
                    }

                    var parsedCell = new ParsedCell
                    {
                        DisplayText = text ?? string.Empty,
                        Formula = formula,
                        IsNumeric = isNumeric
                    };

                    if (r < 200 && !string.IsNullOrEmpty(parsedCell.DisplayText))
                    {
                        double contentPx = Math.Clamp(parsedCell.DisplayText.Length * 7.6 + 22, 56, 380);
                        if (contentPx > widths[c]) widths[c] = contentPx;
                    }

                    ApplyCellStyle(workbook, cell, parsedCell);
                    rowCells.Add(parsedCell);
                }

                ws.Rows.Add(rowCells);
            }

            ws.ColumnWidthsPx.AddRange(widths);
            parsed.Sheets.Add(ws);
        }

        if (parsed.Sheets.Count == 0)
            parsed.Sheets.Add(new ParsedWorksheet { Name = "Sheet1", ColumnCount = 1 });

        return parsed;
    }

    private static void ApplyCellStyle(IWorkbook workbook, ICell cell, ParsedCell target)
    {
        try
        {
            ICellStyle? style = cell.CellStyle;
            if (style == null) return;

            IFont? font = style.GetFont(workbook);
            if (font != null)
            {
                target.Bold = font.IsBold;
                target.Italic = font.IsItalic;
                target.Underline = font.Underline != FontUnderlineType.None;
                if (font.FontHeightInPoints > 0)
                    target.FontSizePt = Math.Clamp(font.FontHeightInPoints, 8, 36);

                if (font is XSSFFont xf)
                {
                    target.FontColorHex = TryGetXssfColorHex(xf.GetXSSFColor());
                }
                else if (font is HSSFFont hf && workbook is HSSFWorkbook hwb)
                {
                    var hColor = hf.GetHSSFColor(hwb);
                    target.FontColorHex = TryGetHssfColorHex(hColor);
                }
            }

            if (style.FillPattern == FillPattern.SolidForeground)
            {
                if (style is XSSFCellStyle xcs)
                {
                    target.BackgroundHex = TryGetXssfColorHex(xcs.FillForegroundColorColor as XSSFColor);
                }
                else if (style is HSSFCellStyle hcs && workbook is HSSFWorkbook hwb)
                {
                    var palette = hwb.GetCustomPalette();
                    var hColor = palette?.GetColor(hcs.FillForegroundColor);
                    target.BackgroundHex = TryGetHssfColorHex(hColor);
                }
            }

            target.Alignment = style.Alignment switch
            {
                HorizontalAlignment.Center or HorizontalAlignment.CenterSelection => CellHorizontalAlign.Center,
                HorizontalAlignment.Right => CellHorizontalAlign.Right,
                HorizontalAlignment.General when target.IsNumeric => CellHorizontalAlign.Right,
                _ => CellHorizontalAlign.Left
            };
        }
        catch
        {
            // Ignore malformed style attributes.
        }
    }

    private static string? TryGetXssfColorHex(XSSFColor? color)
    {
        if (color == null || color.IsAuto) return null;
        byte[]? rgb = color.GetRgbWithTint() ?? color.RGB;
        if (rgb == null || rgb.Length < 3) return null;
        return rgb.Length == 4
            ? $"#{rgb[1]:X2}{rgb[2]:X2}{rgb[3]:X2}"
            : $"#{rgb[0]:X2}{rgb[1]:X2}{rgb[2]:X2}";
    }

    private static string? TryGetHssfColorHex(HSSFColor? color)
    {
        if (color == null || color.Indexed == HSSFColor.Automatic.Index) return null;
        byte[]? rgb = color.RGB;
        if (rgb == null || rgb.Length < 3) return null;
        return $"#{rgb[0]:X2}{rgb[1]:X2}{rgb[2]:X2}";
    }

    private static char DetectCsvDelimiter(string content)
    {
        int firstLineEnd = content.IndexOfAny(['\r', '\n']);
        string line = firstLineEnd >= 0 ? content[..firstLineEnd] : content;
        int commas = line.Count(c => c == ',');
        int semis = line.Count(c => c == ';');
        int tabs = line.Count(c => c == '\t');
        if (tabs > commas && tabs > semis) return '\t';
        if (semis > commas && semis > tabs) return ';';
        return ',';
    }

    private static List<List<string>> ParseCsvRows(string text, char delimiter, int maxRows)
    {
        var rows = new List<List<string>>();
        var currentRow = new List<string>();
        var field = new StringBuilder();
        bool inQuotes = false;

        for (int i = 0; i < text.Length; i++)
        {
            char ch = text[i];
            if (inQuotes)
            {
                if (ch == '"')
                {
                    if (i + 1 < text.Length && text[i + 1] == '"')
                    {
                        field.Append('"');
                        i++;
                    }
                    else
                    {
                        inQuotes = false;
                    }
                }
                else
                {
                    field.Append(ch);
                }
            }
            else
            {
                if (ch == '"')
                {
                    inQuotes = true;
                }
                else if (ch == delimiter)
                {
                    currentRow.Add(field.ToString());
                    field.Clear();
                }
                else if (ch == '\r' || ch == '\n')
                {
                    if (ch == '\r' && i + 1 < text.Length && text[i + 1] == '\n')
                        i++;
                    currentRow.Add(field.ToString());
                    field.Clear();
                    rows.Add(currentRow);
                    currentRow = [];
                    if (rows.Count >= maxRows)
                        return rows;
                }
                else
                {
                    field.Append(ch);
                }
            }
        }

        if (field.Length > 0 || currentRow.Count > 0)
        {
            currentRow.Add(field.ToString());
            rows.Add(currentRow);
        }

        return rows;
    }

    public static string GetColumnLetter(int zeroBasedIndex)
    {
        int n = zeroBasedIndex + 1;
        var sb = new StringBuilder();
        while (n > 0)
        {
            n--;
            sb.Insert(0, (char)('A' + (n % 26)));
            n /= 26;
        }
        return sb.ToString();
    }
}
