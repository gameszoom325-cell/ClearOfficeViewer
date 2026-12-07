using System.IO;
using ClearOfficeViewer.SpreadsheetEngine;
using ClearOfficeViewer.UI.Controls;
using NPOI.HSSF.UserModel;
using NPOI.SS.UserModel;
using NPOI.XSSF.UserModel;
using SixLabors.ImageSharp;
using SixLabors.ImageSharp.PixelFormats;

namespace ClearOfficeViewer.Tests;

public class SpreadsheetAndImageTests
{
    [Fact]
    public void SpreadsheetLoader_LoadsCsvXlsxAndXlsWithSheetsAndFormatting()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_sheet_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string csvPath = Path.Combine(tempDir, "metrics.csv");
        string xlsxPath = Path.Combine(tempDir, "report.xlsx");
        string xlsPath = Path.Combine(tempDir, "legacy.xls");

        try
        {
            File.WriteAllText(csvPath, "Region,Revenue,\"Notes, Misc\"\nNorth,12500,\"On track\"\nSouth,9800,\"Q4 target\"");
            var csvWb = SpreadsheetLoader.Load(csvPath);
            Assert.Equal("CSV", csvWb.SourceFormatLabel);
            Assert.Single(csvWb.Sheets);
            Assert.Equal(3, csvWb.Sheets[0].RowCount);
            Assert.Equal("Notes, Misc", csvWb.Sheets[0].Rows[0][2].DisplayText);
            Assert.True(csvWb.Sheets[0].Rows[0][0].Bold);
            Assert.True(csvWb.Sheets[0].Rows[1][1].IsNumeric);

            // Create real multi-sheet XLSX with bold + fill color
            using (var xwb = new XSSFWorkbook())
            {
                var s1 = xwb.CreateSheet("Summary");
                var style = xwb.CreateCellStyle();
                var font = xwb.CreateFont();
                font.IsBold = true;
                style.SetFont(font);
                style.FillForegroundColor = IndexedColors.LightCornflowerBlue.Index;
                style.FillPattern = FillPattern.SolidForeground;

                var r0 = s1.CreateRow(0);
                var c0 = r0.CreateCell(0);
                c0.SetCellValue("Department");
                c0.CellStyle = style;
                r0.CreateCell(1).SetCellValue("Spend");

                var r1 = s1.CreateRow(1);
                r1.CreateCell(0).SetCellValue("Engineering");
                r1.CreateCell(1).SetCellValue(42000);

                var s2 = xwb.CreateSheet("Details");
                s2.CreateRow(0).CreateCell(0).SetCellValue("Item A");

                using var fs = File.Create(xlsxPath);
                xwb.Write(fs);
            }

            var xlsxParsed = SpreadsheetLoader.Load(xlsxPath);
            Assert.Equal("XLSX", xlsxParsed.SourceFormatLabel);
            Assert.Equal(2, xlsxParsed.Sheets.Count);
            Assert.Equal("Summary", xlsxParsed.Sheets[0].Name);
            Assert.Equal("Details", xlsxParsed.Sheets[1].Name);
            Assert.True(xlsxParsed.Sheets[0].Rows[0][0].Bold);
            Assert.Equal("Engineering", xlsxParsed.Sheets[0].Rows[1][0].DisplayText);

            // Create real XLS (BIFF8)
            using (var hwb = new HSSFWorkbook())
            {
                var hs = hwb.CreateSheet("LegacySheet");
                hs.CreateRow(0).CreateCell(0).SetCellValue("Legacy XLS Value");
                using var fs = File.Create(xlsPath);
                hwb.Write(fs);
            }

            var xlsParsed = SpreadsheetLoader.Load(xlsPath);
            Assert.Equal("XLS", xlsParsed.SourceFormatLabel);
            Assert.Single(xlsParsed.Sheets);
            Assert.Equal("Legacy XLS Value", xlsParsed.Sheets[0].Rows[0][0].DisplayText);
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }

    [Fact]
    public void ImageViewerControl_DecodesPngJpgBmpGifAndWebp()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_img_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string[] exts = [".png", ".jpg", ".bmp", ".gif", ".webp"];

        try
        {
            foreach (string ext in exts)
            {
                string file = Path.Combine(tempDir, $"sample{ext}");
                using (var img = new Image<Rgba32>(16, 12, new Rgba32(53, 106, 195, 255)))
                {
                    img.Save(file);
                }

                Exception? ex = null;
                int w = 0, h = 0;
                var t = new Thread(() =>
                {
                    try
                    {
                        var bmp = ImageViewerControl.DecodeImage(file);
                        w = bmp.PixelWidth;
                        h = bmp.PixelHeight;
                    }
                    catch (Exception e)
                    {
                        ex = e;
                    }
                });
                t.SetApartmentState(ApartmentState.STA);
                t.Start();
                t.Join();

                Assert.Null(ex);
                Assert.Equal(16, w);
                Assert.Equal(12, h);
            }
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }
}
