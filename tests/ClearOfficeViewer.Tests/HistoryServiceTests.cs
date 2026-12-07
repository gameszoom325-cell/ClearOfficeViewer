using System.IO;
using ClearOfficeViewer.Core.Models;
using ClearOfficeViewer.Core.Services;

namespace ClearOfficeViewer.Tests;

public class HistoryServiceTests
{
    [Fact]
    public void HistoryService_RecordsDeduplicatesPersistsSearchesSortsAndClears()
    {
        string tempDir = Path.Combine(Path.GetTempPath(), $"cov_hist_{Guid.NewGuid():N}");
        Directory.CreateDirectory(tempDir);
        string dbPath = Path.Combine(tempDir, "history.db");
        string pdfFile = Path.Combine(tempDir, "Quarterly_Report.pdf");
        string xlsxFile = Path.Combine(tempDir, "Budget_2026.xlsx");
        File.WriteAllText(pdfFile, "%PDF-1.4\ntest");
        File.WriteAllText(xlsxFile, "dummy");

        try
        {
            var svc = new HistoryService(dbPath);
            var e1 = svc.RecordOpened(pdfFile, SupportedFileKind.Pdf, 2048, totalPagesOrSlides: 12);
            Assert.Equal(1, e1.OpenCount);
            Assert.Equal(12, e1.TotalPagesOrSlides);

            // Opening same document again updates existing entry rather than duplicating
            var e1Again = svc.RecordOpened(pdfFile, SupportedFileKind.Pdf, 2048, totalPagesOrSlides: 12);
            Assert.Equal(2, e1Again.OpenCount);
            svc.UpdateLastPosition(pdfFile, pageOrSlide: 5, totalPagesOrSlides: 12);

            svc.RecordOpened(xlsxFile, SupportedFileKind.SpreadsheetOpenXml, 4096, totalPagesOrSlides: 3);

            // Simulate app restart with a brand new HistoryService instance reading the same SQLite DB
            var reopened = new HistoryService(dbPath);
            var all = reopened.Query(sortBy: HistorySortBy.LastOpenedDesc);
            Assert.Equal(2, all.Count);

            var pdfReloaded = reopened.GetByPath(pdfFile);
            Assert.NotNull(pdfReloaded);
            Assert.Equal(2, pdfReloaded!.OpenCount);
            Assert.Equal(5, pdfReloaded.LastPageOrSlide);
            Assert.Equal(12, pdfReloaded.TotalPagesOrSlides);

            var searchHits = reopened.Query("Budget", HistorySortBy.NameAsc);
            Assert.Single(searchHits);
            Assert.Equal("Budget_2026.xlsx", searchHits[0].FileName);

            var sortedByOpens = reopened.Query(sortBy: HistorySortBy.OpenCountDesc);
            Assert.Equal("Quarterly_Report.pdf", sortedByOpens[0].FileName);

            Assert.True(reopened.RemoveEntry(xlsxFile));
            Assert.Single(reopened.Query());

            reopened.ClearAll();
            Assert.Empty(reopened.Query());
        }
        finally
        {
            Directory.Delete(tempDir, recursive: true);
        }
    }
}
