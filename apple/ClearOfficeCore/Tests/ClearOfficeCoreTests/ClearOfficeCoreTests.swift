import XCTest
import PDFKit
@testable import ClearOfficeCore

final class ClearOfficeCoreTests: XCTestCase {

    func testDocumentKindDetection() {
        XCTAssertEqual(DocumentKind.detect(fileName: "report.pdf"), .pdf)
        XCTAssertEqual(DocumentKind.detect(fileName: "brief.docx"), .word)
        XCTAssertEqual(DocumentKind.detect(fileName: "legacy.doc"), .word)
        XCTAssertEqual(DocumentKind.detect(fileName: "slides.pptx"), .powerpoint)
        XCTAssertEqual(DocumentKind.detect(fileName: "deck.ppt"), .powerpoint)
        XCTAssertEqual(DocumentKind.detect(fileName: "sheet.xlsx"), .excel)
        XCTAssertEqual(DocumentKind.detect(fileName: "book.xls"), .excel)
        XCTAssertEqual(DocumentKind.detect(fileName: "audit.csv"), .excel)
        XCTAssertEqual(DocumentKind.detect(fileName: "photo.webp"), .image)
    }

    func testSQLiteHistoryDeduplicationAndPersistence() throws {
        let tempDB = FileManager.default.temporaryDirectory
            .appendingPathComponent("cov_test_\(UUID().uuidString).db")
        defer { try? FileManager.default.removeItem(at: tempDB) }

        do {
            let store = HistoryStore(databaseURL: tempDB)
            store.recordOpen(
                documentKey: "/docs/sample.pdf",
                filePath: "/docs/sample.pdf",
                displayName: "sample.pdf",
                fileExtension: "pdf",
                kind: .pdf,
                sizeBytes: 2048,
                totalPagesOrSlides: 12
            )
            store.recordOpen(
                documentKey: "/docs/sample.pdf",
                filePath: "/docs/sample.pdf",
                displayName: "sample.pdf",
                fileExtension: "pdf",
                kind: .pdf,
                sizeBytes: 2048,
                totalPagesOrSlides: 12
            )
            store.updateProgress(documentKey: "/docs/sample.pdf", lastPageOrSlide: 5, totalPagesOrSlides: 12)
        }

        // Reopen DB from disk to verify persistence
        let reopened = HistoryStore(databaseURL: tempDB)
        let rows = reopened.fetchSnapshotSync()
        XCTAssertEqual(rows.count, 1)
        XCTAssertEqual(rows[0].openCount, 2)
        XCTAssertEqual(rows[0].lastPageOrSlide, 5)
        XCTAssertEqual(rows[0].totalPagesOrSlides, 12)

        reopened.removeEntry(documentKey: "/docs/sample.pdf")
        XCTAssertEqual(reopened.fetchSnapshotSync().count, 0)
    }

    func testCsvSpreadsheetParsing() throws {
        let tempCSV = FileManager.default.temporaryDirectory
            .appendingPathComponent("test_\(UUID().uuidString).csv")
        defer { try? FileManager.default.removeItem(at: tempCSV) }
        try "Region,Q4\nNorth America,18.42\nEMEA,9.85\n".write(to: tempCSV, atomically: true, encoding: .utf8)

        let wb = SpreadsheetEngine.load(url: tempCSV, displayName: "test.csv")
        XCTAssertEqual(wb.sheets.count, 1)
        XCTAssertEqual(wb.sheets[0].cellAt(row: 1, col: 0)?.displayValue, "North America")
        XCTAssertEqual(wb.sheets[0].cellAt(row: 1, col: 1)?.numericValue, 18.42)
    }

    func testPdfSaveAnnotationsAndTextReplacement() throws {
        let srcURL = FileManager.default.temporaryDirectory.appendingPathComponent("pdf_src_\(UUID().uuidString).pdf")
        let outURL = FileManager.default.temporaryDirectory.appendingPathComponent("pdf_out_\(UUID().uuidString).pdf")
        defer {
            try? FileManager.default.removeItem(at: srcURL)
            try? FileManager.default.removeItem(at: outURL)
        }

        // Create minimal PDF using CoreGraphics
        var media = CGRect(x: 0, y: 0, width: 612, height: 792)
        let data = NSMutableData()
        guard let consumer = CGDataConsumer(data: data as CFMutableData),
              let ctx = CGContext(consumer: consumer, mediaBox: &media, nil) else {
            XCTFail("Unable to allocate CGPDFContext")
            return
        }
        ctx.beginPDFPage(nil)
        let str = NSAttributedString(string: "Welcome to ClearOfficeViewer")
        let line = CTLineCreateWithAttributedString(str)
        ctx.textPosition = CGPoint(x: 60, y: 700)
        CTLineDraw(line, ctx)
        ctx.endPDFPage()
        ctx.closePDF()
        try (data as Data).write(to: srcURL)

        let engine = ApplePdfEngine()
        let anno = PdfAnnotationItem(
            pageIndex: 0,
            tool: .highlight,
            rect: NormRect(left: 0.1, top: 0.1, right: 0.5, bottom: 0.14),
            colorHex: 0xFFFDE047,
            textContent: "Key heading"
        )
        let edit = PdfTextEditItem(
            pageIndex: 0,
            kind: .replace,
            targetLineId: nil,
            originalRect: NormRect(left: 0.08, top: 0.09, right: 0.55, bottom: 0.14),
            currentRect: NormRect(left: 0.08, top: 0.09, right: 0.55, bottom: 0.14),
            originalText: "Welcome to ClearOfficeViewer",
            editedText: "Updated Heading Text",
            fontSizePt: 14,
            colorHex: 0xFF202124
        )
        XCTAssertTrue(engine.saveModifiedPdf(sourceURL: srcURL, destinationURL: outURL, annotations: [anno], textEdits: [edit]))

        let savedDoc = PDFDocument(url: outURL)
        XCTAssertNotNil(savedDoc)
        XCTAssertEqual(savedDoc?.page(at: 0)?.annotations.count, 1)
    }
}
