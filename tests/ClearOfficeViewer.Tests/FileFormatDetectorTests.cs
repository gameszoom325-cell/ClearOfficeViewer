using System.IO;
using ClearOfficeViewer.Core.Models;

namespace ClearOfficeViewer.Tests;

public class FileFormatDetectorTests
{
    [Theory]
    [InlineData("report.pdf", SupportedFileKind.Pdf)]
    [InlineData("letter.doc", SupportedFileKind.WordLegacy)]
    [InlineData("spec.docx", SupportedFileKind.WordOpenXml)]
    [InlineData("deck.ppt", SupportedFileKind.PowerPointLegacy)]
    [InlineData("slides.pptx", SupportedFileKind.PowerPointOpenXml)]
    [InlineData("book.xls", SupportedFileKind.SpreadsheetLegacy)]
    [InlineData("sheet.xlsx", SupportedFileKind.SpreadsheetOpenXml)]
    [InlineData("data.csv", SupportedFileKind.Csv)]
    [InlineData("config.xml", SupportedFileKind.Xml)]
    [InlineData("photo.png", SupportedFileKind.Image)]
    [InlineData("photo.jpg", SupportedFileKind.Image)]
    [InlineData("photo.webp", SupportedFileKind.Image)]
    [InlineData("photo.bmp", SupportedFileKind.Image)]
    [InlineData("anim.gif", SupportedFileKind.Image)]
    [InlineData("index.html", SupportedFileKind.Html)]
    [InlineData("page.htm", SupportedFileKind.Html)]
    [InlineData("archive.zip", SupportedFileKind.Unknown)]
    public void DetectByExtension_ClassifiesSupportedFormats(string fileName, SupportedFileKind expected)
    {
        Assert.Equal(expected, FileFormatDetector.DetectByExtension(fileName));
    }

    [Fact]
    public void DetectFromFile_IdentifiesPdfByMagicHeader()
    {
        string tempFile = Path.Combine(Path.GetTempPath(), $"magic_{Guid.NewGuid():N}.tmp");
        try
        {
            File.WriteAllText(tempFile, "%PDF-1.4\n%test");
            Assert.Equal(SupportedFileKind.Pdf, FileFormatDetector.DetectFromFile(tempFile));
        }
        finally
        {
            File.Delete(tempFile);
        }
    }
}
