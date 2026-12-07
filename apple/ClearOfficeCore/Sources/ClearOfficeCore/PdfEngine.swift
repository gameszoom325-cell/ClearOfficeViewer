import Foundation
import PDFKit
import Vision
import CoreGraphics
import CoreText

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

public enum AnnotationTool: String, CaseIterable, Identifiable, Sendable {
    public var id: String { rawValue }
    case select = "Select"
    case highlight = "Highlight"
    case underline = "Underline"
    case strikeout = "Strike"
    case freeText = "Add text"
    case note = "Note"
    case draw = "Draw"
    case rectangle = "Rect"
    case circle = "Circle"
    case arrow = "Arrow"
    case eraser = "Eraser"
}

public struct NormPoint: Hashable, Sendable {
    public let x: CGFloat
    public let y: CGFloat
    public init(x: CGFloat, y: CGFloat) { self.x = x; self.y = y }
}

public struct NormRect: Hashable, Sendable {
    public let left: CGFloat
    public let top: CGFloat
    public let right: CGFloat
    public let bottom: CGFloat

    public init(left: CGFloat, top: CGFloat, right: CGFloat, bottom: CGFloat) {
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
    }

    public var width: CGFloat { max(0.01, right - left) }
    public var height: CGFloat { max(0.01, bottom - top) }

    public func contains(x: CGFloat, y: CGFloat, pad: CGFloat = 0.015) -> Bool {
        x >= left - pad && x <= right + pad && y >= top - pad && y <= bottom + pad
    }
}

public struct PdfAnnotationItem: Identifiable, Hashable, Sendable {
    public let id: String
    public let pageIndex: Int
    public let tool: AnnotationTool
    public var rect: NormRect
    public var points: [NormPoint]
    public var colorHex: UInt32
    public var opacity: Double
    public var textContent: String
    public var author: String
    public var dateLabel: String

    public init(
        id: String = UUID().uuidString,
        pageIndex: Int,
        tool: AnnotationTool,
        rect: NormRect,
        points: [NormPoint] = [],
        colorHex: UInt32,
        opacity: Double = 0.85,
        textContent: String = "",
        author: String = "ClearOffice User",
        dateLabel: String = "Today"
    ) {
        self.id = id
        self.pageIndex = pageIndex
        self.tool = tool
        self.rect = rect
        self.points = points
        self.colorHex = colorHex
        self.opacity = opacity
        self.textContent = textContent
        self.author = author
        self.dateLabel = dateLabel
    }
}

public enum TextEditKind: String, Sendable {
    case replace
    case add
    case delete
    case move
}

public struct PdfTextEditItem: Identifiable, Hashable, Sendable {
    public let id: String
    public let pageIndex: Int
    public var kind: TextEditKind
    public let targetLineId: String?
    public let originalRect: NormRect
    public var currentRect: NormRect
    public let originalText: String
    public var editedText: String
    public var fontSizePt: CGFloat
    public var colorHex: UInt32
    public let isAddedAnnotationStyle: Bool

    public init(
        id: String = UUID().uuidString,
        pageIndex: Int,
        kind: TextEditKind,
        targetLineId: String?,
        originalRect: NormRect,
        currentRect: NormRect,
        originalText: String,
        editedText: String,
        fontSizePt: CGFloat,
        colorHex: UInt32,
        isAddedAnnotationStyle: Bool = false
    ) {
        self.id = id
        self.pageIndex = pageIndex
        self.kind = kind
        self.targetLineId = targetLineId
        self.originalRect = originalRect
        self.currentRect = currentRect
        self.originalText = originalText
        self.editedText = editedText
        self.fontSizePt = fontSizePt
        self.colorHex = colorHex
        self.isAddedAnnotationStyle = isAddedAnnotationStyle
    }
}

public struct PdfTextLine: Identifiable, Hashable, Sendable {
    public let id: String
    public let pageIndex: Int
    public let text: String
    public let rect: NormRect
    public let fontSizePt: CGFloat
    public let isFromOcr: Bool
}

public struct PdfOutlineNode: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let pageIndex: Int
    public let depth: Int
}

public struct PdfSearchMatch: Identifiable, Hashable, Sendable {
    public let id: String
    public let pageIndex: Int
    public let headingContext: String
    public let snippet: String
    public let queryRangeLower: Int
    public let queryRangeLength: Int
    public let rect: NormRect
}

public struct PdfPageAnalysis: Sendable {
    public let pageIndex: Int
    public let pageSizePt: CGSize
    public let lines: [PdfTextLine]
    public var isLikelyScanned: Bool { lines.isEmpty }
}

public enum PdfMutationAction: Sendable {
    case addAnnotation(PdfAnnotationItem)
    case removeAnnotation(PdfAnnotationItem)
    case upsertTextEdit(previous: PdfTextEditItem?, updated: PdfTextEditItem)
    case removeTextEdit(PdfTextEditItem)
}

/// Native Apple PDFKit + Vision OCR + CoreGraphics Vector Editing engine.
public final class ApplePdfEngine {

    public init() {}

    public func loadOutline(document: PDFDocument) -> [PdfOutlineNode] {
        guard let root = document.outlineRoot else { return [] }
        var out: [PdfOutlineNode] = []
        collectOutline(root, depth: 0, document: document, out: &out)
        return out
    }

    private func collectOutline(_ item: PDFOutline, depth: Int, document: PDFDocument, out: inout [PdfOutlineNode]) {
        for idx in 0..<item.numberOfChildren {
            guard let child = item.child(at: idx) else { continue }
            let label = child.label ?? "Section"
            let pageIdx: Int
            if let page = child.destination?.page {
                pageIdx = document.index(for: page)
            } else {
                pageIdx = 0
            }
            out.append(PdfOutlineNode(id: "\(idx)_\(depth)_\(label)", title: label, pageIndex: max(0, pageIdx), depth: depth))
            collectOutline(child, depth: depth + 1, document: document, out: &out)
        }
    }

    public func readExistingAnnotations(document: PDFDocument) -> [PdfAnnotationItem] {
        var result: [PdfAnnotationItem] = []
        let fmt = DateFormatter()
        fmt.dateFormat = "MMM d"
        let todayLabel = fmt.string(from: Date())

        for pageIdx in 0..<document.pageCount {
            guard let page = document.page(at: pageIdx) else { continue }
            let media = page.bounds(for: .mediaBox)
            let w = max(1.0, media.width)
            let h = max(1.0, media.height)

            for (aIdx, anno) in page.annotations.enumerated() {
                let sub = anno.type ?? ""
                let tool: AnnotationTool
                switch sub {
                case "Highlight": tool = .highlight
                case "Underline": tool = .underline
                case "StrikeOut": tool = .strikeout
                case "Text": tool = .note
                case "FreeText": tool = .freeText
                case "Ink": tool = .draw
                case "Square": tool = .rectangle
                case "Circle": tool = .circle
                case "Line": tool = .arrow
                default: continue
                }
                let b = anno.bounds
                let norm = fromPdfRect(b, media: media, w: w, h: h)
                let colorHex = platformColorToHex(anno.color)
                result.append(
                    PdfAnnotationItem(
                        id: "existing_\(pageIdx)_\(aIdx)",
                        pageIndex: pageIdx,
                        tool: tool,
                        rect: norm,
                        colorHex: colorHex,
                        opacity: 0.85,
                        textContent: anno.contents ?? "",
                        author: anno.userName ?? "PDF Author",
                        dateLabel: todayLabel
                    )
                )
            }
        }
        return result
    }

    public func analyzePage(document: PDFDocument, pageIndex: Int) -> PdfPageAnalysis {
        guard let page = document.page(at: pageIndex) else {
            return PdfPageAnalysis(pageIndex: pageIndex, pageSizePt: CGSize(width: 612, height: 792), lines: [])
        }
        let media = page.bounds(for: .mediaBox)
        let lines = extractNativeLines(page: page, pageIndex: pageIndex, media: media)
        return PdfPageAnalysis(pageIndex: pageIndex, pageSizePt: media.size, lines: lines)
    }

    /// Runs Vision OCR (`VNRecognizeTextRequest`) on scanned / image-only PDF pages to enable selection & search.
    public func recognizeTextWithVisionOCR(document: PDFDocument, pageIndex: Int) -> [PdfTextLine] {
        guard let page = document.page(at: pageIndex) else { return [] }
        let media = page.bounds(for: .mediaBox)
        let scale: CGFloat = 2.0
        let pixelSize = CGSize(width: media.width * scale, height: media.height * scale)

        #if canImport(UIKit)
        let img = page.thumbnail(of: pixelSize, for: .mediaBox)
        guard let cgImage = img.cgImage else { return [] }
        #elseif canImport(AppKit)
        let img = page.thumbnail(of: pixelSize, for: .mediaBox)
        var rect = CGRect(origin: .zero, size: pixelSize)
        guard let cgImage = img.cgImage(forProposedRect: &rect, context: nil, hints: nil) else { return [] }
        #endif

        var recognizedLines: [PdfTextLine] = []
        let request = VNRecognizeTextRequest { req, _ in
            guard let observations = req.results as? [VNRecognizedTextObservation] else { return }
            for (idx, obs) in observations.enumerated() {
                guard let topCandidate = obs.topCandidates(1).first else { continue }
                let bb = obs.boundingBox // Vision: normalized bottom-left origin
                let norm = NormRect(
                    left: bb.minX,
                    top: max(0, 1.0 - bb.maxY),
                    right: min(1, bb.maxX),
                    bottom: min(1, 1.0 - bb.minY)
                )
                recognizedLines.append(
                    PdfTextLine(
                        id: "ocr_\(pageIndex)_\(idx)",
                        pageIndex: pageIndex,
                        text: topCandidate.string,
                        rect: norm,
                        fontSizePt: max(9, norm.height * media.height * 0.72),
                        isFromOcr: true
                    )
                )
            }
        }
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true

        let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
        try? handler.perform([request])
        return recognizedLines.sorted { $0.rect.top < $1.rect.top }
    }

    public func search(document: PDFDocument, query: String, matchCase: Bool = false, wholeWord: Bool = false) -> [PdfSearchMatch] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }

        var options: NSString.CompareOptions = []
        if !matchCase { options.insert(.caseInsensitive) }

        let selections = document.findString(trimmed, withOptions: options)
        var matches: [PdfSearchMatch] = []

        for (idx, sel) in selections.enumerated() {
            guard let page = sel.pages.first else { continue }
            let pageIdx = document.index(for: page)
            let media = page.bounds(for: .mediaBox)
            let bounds = sel.bounds(for: page)
            let normRect = fromPdfRect(bounds, media: media, w: max(1, media.width), h: max(1, media.height))

            let fullPageText = (page.string ?? "") as NSString
            let selStr = sel.string ?? trimmed
            if wholeWord {
                // Verify word boundaries around matched text
                let r = fullPageText.range(of: selStr, options: options)
                if r.location != NSNotFound {
                    let beforeOk = r.location == 0 || !CharacterSet.alphanumerics.contains(UnicodeScalar(fullPageText.character(at: r.location - 1))!)
                    let afterIdx = r.location + r.length
                    let afterOk = afterIdx >= fullPageText.length || !CharacterSet.alphanumerics.contains(UnicodeScalar(fullPageText.character(at: afterIdx))!)
                    if !beforeOk || !afterOk { continue }
                }
            }

            let lineText = page.selectionForLine(at: CGPoint(x: bounds.midX, y: bounds.midY))?.string ?? selStr
            let cleanSnippet = lineText.trimmingCharacters(in: .whitespacesAndNewlines)
            let matchNs = (cleanSnippet as NSString).range(of: trimmed, options: options)
            let matchLoc = matchNs.location == NSNotFound ? 0 : matchNs.location
            let matchLen = matchNs.location == NSNotFound ? min(trimmed.count, cleanSnippet.count) : matchNs.length

            matches.append(
                PdfSearchMatch(
                    id: "search_\(pageIdx)_\(idx)",
                    pageIndex: pageIdx,
                    headingContext: "Page \(pageIdx + 1)",
                    snippet: cleanSnippet.isEmpty ? selStr : cleanSnippet,
                    queryRangeLower: matchLoc,
                    queryRangeLength: matchLen,
                    rect: normRect
                )
            )
        }
        return matches
    }

    /// Saves PDF annotations AND real in-place text edits cleanly into `destinationURL`.
    public func saveModifiedPdf(
        sourceURL: URL,
        destinationURL: URL,
        annotations: [PdfAnnotationItem],
        textEdits: [PdfTextEditItem]
    ) -> Bool {
        guard let document = PDFDocument(url: sourceURL) else { return false }

        // 1. Apply in-place text edits via CoreGraphics PDF vector page overlay
        let editsByPage = Dictionary(grouping: textEdits, by: { $0.pageIndex })
        for (pageIdx, pageEdits) in editsByPage where !pageEdits.isEmpty {
            guard let page = document.page(at: pageIdx) else { continue }
            if let editedPage = renderEditedPage(originalPage: page, edits: pageEdits) {
                document.removePage(at: pageIdx)
                document.insert(editedPage, at: pageIdx)
            }
        }

        // 2. Sync PDF annotations per page
        let annosByPage = Dictionary(grouping: annotations, by: { $0.pageIndex })
        for pageIdx in 0..<document.pageCount {
            guard let page = document.page(at: pageIdx) else { continue }
            // Remove existing managed annotations before writing current set
            for existing in page.annotations {
                if ["Highlight", "Underline", "StrikeOut", "Text", "FreeText", "Ink", "Square", "Circle", "Line"].contains(existing.type) {
                    page.removeAnnotation(existing)
                }
            }
            let media = page.bounds(for: .mediaBox)
            let w = max(1, media.width)
            let h = max(1, media.height)

            for item in annosByPage[pageIdx] ?? [] {
                let pdfRect = toPdfRect(item.rect, media: media, w: w, h: h)
                let color = hexToPlatformColor(item.colorHex, alpha: item.tool == .highlight ? min(0.45, item.opacity) : 1.0)
                let pdfAnno: PDFAnnotation

                switch item.tool {
                case .highlight:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .highlight, withProperties: nil)
                    pdfAnno.color = color
                case .underline:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .underline, withProperties: nil)
                    pdfAnno.color = color
                case .strikeout:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .strikeOut, withProperties: nil)
                    pdfAnno.color = color
                case .note:
                    let noteRect = CGRect(x: pdfRect.minX, y: pdfRect.maxY - 24, width: 24, height: 24)
                    pdfAnno = PDFAnnotation(bounds: noteRect, forType: .text, withProperties: nil)
                    pdfAnno.color = color
                    pdfAnno.contents = item.textContent
                    pdfAnno.userName = item.author
                case .freeText:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .freeText, withProperties: nil)
                    pdfAnno.color = hexToPlatformColor(0xFFFEF08A, alpha: 0.9)
                    pdfAnno.fontColor = hexToPlatformColor(item.colorHex, alpha: 1.0)
                    pdfAnno.contents = item.textContent
                case .rectangle:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .square, withProperties: nil)
                    pdfAnno.color = color
                case .circle:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .circle, withProperties: nil)
                    pdfAnno.color = color
                case .arrow:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .line, withProperties: nil)
                    let p1 = item.points.first ?? NormPoint(x: item.rect.left, y: item.rect.bottom)
                    let p2 = item.points.last ?? NormPoint(x: item.rect.right, y: item.rect.top)
                    pdfAnno.startPoint = CGPoint(x: media.minX + p1.x * w, y: media.minY + (1.0 - p1.y) * h)
                    pdfAnno.endPoint = CGPoint(x: media.minX + p2.x * w, y: media.minY + (1.0 - p2.y) * h)
                    pdfAnno.endLineStyle = .openArrow
                    pdfAnno.color = color
                case .draw:
                    pdfAnno = PDFAnnotation(bounds: pdfRect, forType: .ink, withProperties: nil)
                    pdfAnno.color = color
                    if item.points.count >= 2 {
                        #if canImport(UIKit)
                        let path = UIBezierPath()
                        path.move(to: CGPoint(x: media.minX + item.points[0].x * w, y: media.minY + (1.0 - item.points[0].y) * h))
                        for pt in item.points.dropFirst() {
                            path.addLine(to: CGPoint(x: media.minX + pt.x * w, y: media.minY + (1.0 - pt.y) * h))
                        }
                        pdfAnno.add(path)
                        #elseif canImport(AppKit)
                        let path = NSBezierPath()
                        path.move(to: CGPoint(x: media.minX + item.points[0].x * w, y: media.minY + (1.0 - item.points[0].y) * h))
                        for pt in item.points.dropFirst() {
                            path.line(to: CGPoint(x: media.minX + pt.x * w, y: media.minY + (1.0 - pt.y) * h))
                        }
                        pdfAnno.add(path)
                        #endif
                    }
                case .select, .eraser:
                    continue
                }
                page.addAnnotation(pdfAnno)
            }
        }

        let tempURL = destinationURL.deletingLastPathComponent().appendingPathComponent(".tmp_\(UUID().uuidString).pdf")
        if document.write(to: tempURL) {
            try? FileManager.default.removeItem(at: destinationURL)
            do {
                try FileManager.default.moveItem(at: tempURL, to: destinationURL)
                return true
            } catch {
                try? FileManager.default.removeItem(at: tempURL)
            }
        }
        return document.write(to: destinationURL)
    }

    private func renderEditedPage(originalPage: PDFPage, edits: [PdfTextEditItem]) -> PDFPage? {
        var media = originalPage.bounds(for: .mediaBox)
        let data = NSMutableData()
        guard let consumer = CGDataConsumer(data: data as CFMutableData),
              let ctx = CGContext(consumer: consumer, mediaBox: &media, nil) else {
            return nil
        }

        ctx.beginPDFPage(nil)
        originalPage.draw(with: .mediaBox, to: ctx)

        let w = media.width
        let h = media.height

        for edit in edits {
            if edit.kind == .replace || edit.kind == .delete || edit.kind == .move {
                let maskRect = CGRect(
                    x: media.minX + edit.originalRect.left * w - 2,
                    y: media.minY + (1.0 - edit.originalRect.bottom) * h - 2,
                    width: edit.originalRect.width * w + 4,
                    height: edit.originalRect.height * h + 4
                )
                ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
                ctx.fill(maskRect)
            }

            if edit.kind != .delete && !edit.editedText.isEmpty {
                let drawX = media.minX + edit.currentRect.left * w
                let baselineY = media.minY + (1.0 - edit.currentRect.top) * h - edit.fontSizePt

                if edit.isAddedAnnotationStyle {
                    let box = CGRect(
                        x: drawX - 3,
                        y: baselineY - 4,
                        width: max(90, edit.currentRect.width * w + 8),
                        height: edit.fontSizePt + 10
                    )
                    ctx.setFillColor(CGColor(red: 254/255.0, green: 240/255.0, blue: 138/255.0, alpha: 1))
                    ctx.fill(box)
                }

                let (r, g, b) = hexRgb(edit.colorHex)
                let font = CTFontCreateWithName("Helvetica" as CFString, edit.fontSizePt, nil)
                let fg = CGColor(red: r, green: g, blue: b, alpha: 1)
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: font,
                    .foregroundColor: fg
                ]
                let attrStr = NSAttributedString(string: edit.editedText, attributes: attrs)
                let line = CTLineCreateWithAttributedString(attrStr)
                ctx.textMatrix = .identity
                ctx.textPosition = CGPoint(x: drawX, y: baselineY)
                CTLineDraw(line, ctx)
            }
        }

        ctx.endPDFPage()
        ctx.closePDF()

        guard let singlePageDoc = PDFDocument(data: data as Data),
              let renderedPage = singlePageDoc.page(at: 0) else {
            return nil
        }
        return renderedPage
    }

    private func extractNativeLines(page: PDFPage, pageIndex: Int, media: CGRect) -> [PdfTextLine] {
        guard let fullString = page.string, !fullString.isEmpty else { return [] }
        let w = max(1, media.width)
        let h = max(1, media.height)
        var lines: [PdfTextLine] = []
        var lineCounter = 0

        let rawLines = fullString.components(separatedBy: .newlines)
        var searchCursor = 0
        let nsFull = fullString as NSString

        for raw in rawLines {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            let searchRange = NSRange(location: searchCursor, length: nsFull.length - searchCursor)
            let range = nsFull.range(of: trimmed, options: [], range: searchRange)
            guard range.location != NSNotFound else { continue }
            searchCursor = range.location + range.length

            if let sel = page.selection(for: range) {
                let bounds = sel.bounds(for: page)
                let norm = fromPdfRect(bounds, media: media, w: w, h: h)
                lines.append(
                    PdfTextLine(
                        id: "line_\(pageIndex)_\(lineCounter)",
                        pageIndex: pageIndex,
                        text: trimmed,
                        rect: norm,
                        fontSizePt: max(8, min(28, bounds.height * 0.78)),
                        isFromOcr: false
                    )
                )
                lineCounter += 1
            }
        }
        return lines
    }

    private func fromPdfRect(_ b: CGRect, media: CGRect, w: CGFloat, h: CGFloat) -> NormRect {
        let l = ((b.minX - media.minX) / w).clamped(to: 0...1)
        let r = ((b.maxX - media.minX) / w).clamped(to: 0...1)
        let t = (1.0 - (b.maxY - media.minY) / h).clamped(to: 0...1)
        let bot = (1.0 - (b.minY - media.minY) / h).clamped(to: 0...1)
        return NormRect(left: min(l, r), top: min(t, bot), right: max(l, r), bottom: max(t, bot))
    }

    private func toPdfRect(_ n: NormRect, media: CGRect, w: CGFloat, h: CGFloat) -> CGRect {
        let x1 = media.minX + n.left * w
        let x2 = media.minX + n.right * w
        let yBottom = media.minY + (1.0 - n.bottom) * h
        let yTop = media.minY + (1.0 - n.top) * h
        return CGRect(x: min(x1, x2), y: min(yBottom, yTop), width: max(8, abs(x2 - x1)), height: max(8, abs(yTop - yBottom)))
    }

    private func hexRgb(_ argb: UInt32) -> (CGFloat, CGFloat, CGFloat) {
        let r = CGFloat((argb >> 16) & 0xFF) / 255.0
        let g = CGFloat((argb >> 8) & 0xFF) / 255.0
        let b = CGFloat(argb & 0xFF) / 255.0
        return (r, g, b)
    }

    #if canImport(UIKit)
    private func hexToPlatformColor(_ argb: UInt32, alpha: Double) -> UIColor {
        let (r, g, b) = hexRgb(argb)
        return UIColor(red: r, green: g, blue: b, alpha: alpha)
    }
    private func platformColorToHex(_ c: UIColor?) -> UInt32 {
        guard let c else { return 0xFFFEF08A }
        var r: CGFloat = 1, g: CGFloat = 0.94, b: CGFloat = 0.54, a: CGFloat = 1
        c.getRed(&r, green: &g, blue: &b, alpha: &a)
        return 0xFF000000 | (UInt32(r * 255) << 16) | (UInt32(g * 255) << 8) | UInt32(b * 255)
    }
    #elseif canImport(AppKit)
    private func hexToPlatformColor(_ argb: UInt32, alpha: Double) -> NSColor {
        let (r, g, b) = hexRgb(argb)
        return NSColor(red: r, green: g, blue: b, alpha: alpha)
    }
    private func platformColorToHex(_ c: NSColor?) -> UInt32 {
        guard let rgb = c?.usingColorSpace(.sRGB) else { return 0xFFFEF08A }
        return 0xFF000000 | (UInt32(rgb.redComponent * 255) << 16) | (UInt32(rgb.greenComponent * 255) << 8) | UInt32(rgb.blueComponent * 255)
    }
    #endif
}

private extension Comparable {
    func clamped(to limits: ClosedRange<Self>) -> Self {
        min(max(self, limits.lowerBound), limits.upperBound)
    }
}
