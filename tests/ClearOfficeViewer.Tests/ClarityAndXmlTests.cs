using System.IO;
using System.Windows;
using ClearOfficeViewer.DocumentEngine;
using ClearOfficeViewer.PdfEngine;
using ClearOfficeViewer.SpreadsheetEngine;
using ClearOfficeViewer.UI.Controls;
using NPOI.XSSF.UserModel;
using PdfSharp.Drawing;
using SixLabors.ImageSharp;
using SixLabors.ImageSharp.PixelFormats;

namespace ClearOfficeViewer.Tests;

public class ClarityAndXmlTests
{
    [Fact]
    public async Task PdfDocumentSession_HighResAndRegionTileRenderingStayCrispAndProportional()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_pdfhd_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string pdfPath = Path.Combine(tempDir, "diagram_and_dense_text.pdf");

        try
        {
            using (var doc = new PdfSharp.Pdf.PdfDocument())
            {
                for (int p = 0; p < 55; p++)
                {
                    var page = doc.AddPage();
                    page.Width = XUnit.FromPoint(612);
                    page.Height = XUnit.FromPoint(792);
                    using var gfx = XGraphics.FromPdfPage(page);
                    var titleFont = new XFont("Arial", 16);
                    var bodyFont = new XFont("Arial", 9.5);
                    gfx.DrawString($"ClearOffice Section {p + 1}: Technical Architecture & Diagram", titleFont, XBrushes.Black, 50, 60);
                    gfx.DrawString("Fine 9.5pt typography clarity check at 100%, 200%, and 400% zoom with SourceRect tiling.", bodyFont, XBrushes.DarkSlateGray, 50, 95);
                    gfx.DrawRectangle(new XPen(XColors.SteelBlue, 2.0), new XRect(60, 140, 220, 110));
                    gfx.DrawEllipse(new XPen(XColors.Crimson, 1.5), new XRect(310, 140, 160, 110));
                    gfx.DrawString("Diagram Node A -> Node B", bodyFont, XBrushes.Black, 85, 195);
                }
                doc.Save(pdfPath);
            }

            using var session = await PdfDocumentSession.OpenAsync(pdfPath);
            Assert.Equal(55, session.PageCount);

            // Base oversampled full-page render (Windows.Data.Pdf renders at >= requested pixels on High-DPI displays)
            var fullBmp = await session.RenderPageAsync(0, 1800);
            Assert.True(fullBmp.PixelWidth >= 1800, $"Expected >= 1800 px wide, got {fullBmp.PixelWidth}");
            Assert.True(fullBmp.PixelHeight >= 2200, $"Expected >= 2200 px tall, got {fullBmp.PixelHeight}");

            // Zoomed-in region tile render (SourceRect)
            var tileBmp = await session.RenderPageRegionAsync(0, new Rect(0.08, 0.12, 0.45, 0.30), 1600);
            Assert.True(tileBmp.PixelWidth >= 1600, $"Expected tile >= 1600 px wide, got {tileBmp.PixelWidth}");
            Assert.True(tileBmp.PixelHeight >= 500);

            // Verify multi-page search works across large document
            var hits = session.Search("Section 50:");
            Assert.Single(hits);
            Assert.Equal(50, hits[0].PageNumber);
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }

    [Fact]
    public void XmlDocumentParser_FormatsWellFormedAndHandlesMalformedFallback()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_xml_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string validPath = Path.Combine(tempDir, "manifest.xml");
        string brokenPath = Path.Combine(tempDir, "partial.xml");

        try
        {
            File.WriteAllText(validPath, "<?xml version=\"1.0\" encoding=\"UTF-8\"?><catalog><book id=\"1\"><title>ClearOffice Manual</title><pages>420</pages></book></catalog>");
            var parsed = XmlDocumentParser.Load(validPath);
            Assert.True(parsed.IsWellFormed);
            Assert.Equal("catalog", parsed.RootElementName);
            Assert.True(parsed.Lines.Count >= 6);
            Assert.Contains(parsed.Lines, l => l.StartsWith("  <book id=\"1\">"));

            File.WriteAllText(brokenPath, "<root><child>unclosed");
            var fallback = XmlDocumentParser.Load(brokenPath);
            Assert.False(fallback.IsWellFormed);
            Assert.Equal("root", fallback.RootElementName);
            Assert.NotEmpty(fallback.Lines);
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }

    [Fact]
    public void SpreadsheetLoader_AutoSizesColumnsAndImageDecoderPreservesFullHighRes()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_xls_img_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string xlsxPath = Path.Combine(tempDir, "wide.xlsx");
        string imgPath = Path.Combine(tempDir, "highres_3200x2400.png");

        try
        {
            using (var wb = new XSSFWorkbook())
            {
                var sheet = wb.CreateSheet("Metrics");
                var row = sheet.CreateRow(0);
                row.CreateCell(0).SetCellValue("Quarterly Regional Performance Overview Header");
                row.CreateCell(1).SetCellValue(98765.43);
                using var fs = File.Create(xlsxPath);
                wb.Write(fs);
            }

            var loadedWb = SpreadsheetLoader.Load(xlsxPath);
            Assert.Single(loadedWb.Sheets);
            Assert.True(loadedWb.Sheets[0].ColumnWidthsPx[0] > 180, $"Expected auto-sized wide column > 180, got {loadedWb.Sheets[0].ColumnWidthsPx[0]}");

            using (var hiRes = new Image<Rgba32>(3200, 2400, new Rgba32(25, 118, 210, 255)))
            {
                hiRes.Save(imgPath);
            }

            Exception? ex = null;
            int decodedW = 0, decodedH = 0;
            var thread = new Thread(() =>
            {
                try
                {
                    var bmp = ImageViewerControl.DecodeImage(imgPath);
                    decodedW = bmp.PixelWidth;
                    decodedH = bmp.PixelHeight;
                }
                catch (Exception e) { ex = e; }
            });
            thread.SetApartmentState(ApartmentState.STA);
            thread.Start();
            thread.Join();

            Assert.Null(ex);
            Assert.Equal(3200, decodedW);
            Assert.Equal(2400, decodedH);
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }
}
