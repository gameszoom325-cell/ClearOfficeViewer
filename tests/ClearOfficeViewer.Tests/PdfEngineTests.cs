using System.IO;
using System.Text;
using System.Windows;
using ClearOfficeViewer.PdfEngine;

namespace ClearOfficeViewer.Tests;

public class PdfEngineTests
{
    [Fact]
    public async Task PdfDocumentSession_LoadsRendersSearchesAndExtractsText()
    {
        string pdfPath = Path.Combine(Path.GetTempPath(), $"sample_{Guid.NewGuid():N}.pdf");
        try
        {
            CreateTwoPagePdf(pdfPath);
            using var session = await PdfDocumentSession.OpenAsync(pdfPath);

            Assert.Equal(2, session.PageCount);

            var bmp = await session.RenderPageAsync(0, 400);
            Assert.True(bmp.PixelWidth >= 300);
            Assert.True(bmp.PixelHeight >= 300);

            var page1Words = session.GetPageWords(0);
            Assert.NotEmpty(page1Words);

            var matches = session.Search("Quarterly");
            Assert.Single(matches);
            Assert.Equal(2, matches[0].PageNumber);

            string selected = session.GetSelectedText(0, new Rect(0, 0, 1, 1));
            Assert.Contains("ClearOffice", selected);

            var paginator = session.CreatePrintPaginator(new Size(816, 1056));
            Assert.Equal(2, paginator.PageCount);
            using var page0 = paginator.GetPage(0);
            Assert.NotNull(page0.Visual);
        }
        finally
        {
            if (File.Exists(pdfPath)) File.Delete(pdfPath);
        }
    }

    [Fact]
    public async Task PdfDocumentSession_SavesAndReloadsAnnotationsAndTextEdits()
    {
        string pdfPath = Path.Combine(Path.GetTempPath(), $"edit_{Guid.NewGuid():N}.pdf");
        string outPath = Path.Combine(Path.GetTempPath(), $"edited_{Guid.NewGuid():N}.pdf");
        try
        {
            CreateWelcomePdf(pdfPath);
            using (var session = await PdfDocumentSession.OpenAsync(pdfPath))
            {
                var words = session.GetPageWords(0);
                Assert.Contains(words, w => w.Text.Contains("ClearOfficeViewer"));

                double minX = words.Min(w => w.NormX);
                double minY = words.Min(w => w.NormY);
                double maxX = words.Max(w => w.NormX + w.NormWidth);
                double maxY = words.Max(w => w.NormY + w.NormHeight);
                var phraseRect = new Rect(minX, minY, maxX - minX, maxY - minY);

                var annotations = new List<PdfAnnotationModel>
                {
                    new()
                    {
                        PageIndex = 0,
                        Kind = PdfAnnotationKind.Highlight,
                        ColorHex = "#FDE047",
                        Opacity = 0.85,
                        Author = "QA",
                        Contents = "Verified highlight",
                        QuotedText = "Welcome to ClearOfficeViewer",
                        NormalizedRects = [phraseRect]
                    },
                    new()
                    {
                        PageIndex = 0,
                        Kind = PdfAnnotationKind.StickyNote,
                        ColorHex = "#FDBA74",
                        Author = "QA",
                        Contents = "Check replacement text",
                        NormalizedRects = [new Rect(0.75, 0.2, 0.04, 0.04)]
                    }
                };

                var edits = new List<PdfTextEditModel>
                {
                    new()
                    {
                        PageIndex = 0,
                        NormalizedBounds = phraseRect,
                        OriginalText = "Welcome to ClearOfficeViewer",
                        NewText = "Welcome to the new ClearOfficeViewer",
                        FontSizePt = 16,
                        ColorHex = "#191C1E",
                        BackgroundHex = "#FFFFFF",
                        IsReplacement = true,
                        Author = "QA"
                    }
                };

                await session.SaveEditedPdfAsync(outPath, annotations, edits);
            }

            Assert.True(File.Exists(outPath));

            using var reopened = await PdfDocumentSession.OpenAsync(outPath);
            Assert.Equal(1, reopened.PageCount);

            var loadedAnnos = reopened.LoadAnnotations();
            Assert.Equal(2, loadedAnnos.Count);
            Assert.Contains(loadedAnnos, a => a.Kind == PdfAnnotationKind.Highlight && a.Contents == "Verified highlight");
            Assert.Contains(loadedAnnos, a => a.Kind == PdfAnnotationKind.StickyNote && a.Contents == "Check replacement text");

            var newWords = reopened.GetPageWords(0);
            string fullText = string.Join(' ', newWords.Select(w => w.Text));
            Assert.Contains("Welcome to the new ClearOfficeViewer", fullText);

            var matchCaseHits = reopened.Search("ClearOfficeViewer", new PdfSearchOptions(MatchCase: true, WholeWord: true));
            Assert.Single(matchCaseHits);

            var bmp = await reopened.RenderPageAsync(0, 600);
            Assert.True(bmp.PixelWidth >= 500);
        }
        finally
        {
            if (File.Exists(pdfPath)) File.Delete(pdfPath);
            if (File.Exists(outPath)) File.Delete(outPath);
        }
    }

    internal static void CreateWelcomePdf(string path)
    {
        var sb = new StringBuilder();
        var offsets = new List<int>();
        void AppendObj(string body)
        {
            offsets.Add(Encoding.ASCII.GetByteCount(sb.ToString()));
            sb.Append(body);
        }

        sb.Append("%PDF-1.4\n");
        AppendObj("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        AppendObj("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        AppendObj("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n");

        string p1Stream = "BT /F1 18 Tf 72 700 Td (Welcome to ClearOfficeViewer) Tj ET";
        AppendObj($"4 0 obj\n<< /Length {Encoding.ASCII.GetByteCount(p1Stream)} >>\nstream\n{p1Stream}\nendstream\nendobj\n");
        AppendObj("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");

        int xrefOffset = Encoding.ASCII.GetByteCount(sb.ToString());
        sb.Append("xref\n0 6\n0000000000 65535 f \n");
        foreach (int off in offsets)
            sb.Append(off.ToString("D10")).Append(" 00000 n \n");
        sb.Append("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n").Append(xrefOffset).Append("\n%%EOF\n");

        File.WriteAllText(path, sb.ToString(), Encoding.ASCII);
    }

    internal static void CreateTwoPagePdf(string path)
    {
        var sb = new StringBuilder();
        var offsets = new List<int>();

        void AppendObj(string body)
        {
            offsets.Add(Encoding.ASCII.GetByteCount(sb.ToString()));
            sb.Append(body);
        }

        sb.Append("%PDF-1.4\n");
        AppendObj("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        AppendObj("2 0 obj\n<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>\nendobj\n");
        AppendObj("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 5 0 R /Resources << /Font << /F1 7 0 R >> >> >>\nendobj\n");
        AppendObj("4 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 6 0 R /Resources << /Font << /F1 7 0 R >> >> >>\nendobj\n");

        string p1Stream = "BT /F1 20 Tf 72 720 Td (ClearOffice Viewer Report) Tj 0 -32 Td /F1 12 Tf (Lightweight native PDF rendering and search.) Tj ET";
        AppendObj($"5 0 obj\n<< /Length {Encoding.ASCII.GetByteCount(p1Stream)} >>\nstream\n{p1Stream}\nendstream\nendobj\n");

        string p2Stream = "BT /F1 18 Tf 72 720 Td (Quarterly Financial Summary) Tj 0 -28 Td /F1 12 Tf (All local files are processed securely offline.) Tj ET";
        AppendObj($"6 0 obj\n<< /Length {Encoding.ASCII.GetByteCount(p2Stream)} >>\nstream\n{p2Stream}\nendstream\nendobj\n");

        AppendObj("7 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");

        int xrefOffset = Encoding.ASCII.GetByteCount(sb.ToString());
        sb.Append("xref\n0 8\n0000000000 65535 f \n");
        foreach (int off in offsets)
        {
            sb.Append(off.ToString("D10")).Append(" 00000 n \n");
        }
        sb.Append("trailer\n<< /Size 8 /Root 1 0 R >>\nstartxref\n").Append(xrefOffset).Append("\n%%EOF\n");

        File.WriteAllText(path, sb.ToString(), Encoding.ASCII);
    }
}
