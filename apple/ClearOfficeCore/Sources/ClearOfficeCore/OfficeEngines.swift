import Foundation
import CoreGraphics
import ImageIO

// MARK: - Word (.docx, .doc)

public enum WordBlock: Identifiable, Hashable {
    case heading(id: String, level: Int, text: String)
    case paragraph(id: String, text: String, isBold: Bool, isItalic: Bool, isBullet: Bool)
    case table(id: String, headers: [String], rows: [[String]])
    case image(id: String, name: String, data: Data)

    public var id: String {
        switch self {
        case .heading(let id, _, _): return id
        case .paragraph(let id, _, _, _, _): return id
        case .table(let id, _, _): return id
        case .image(let id, _, _): return id
        }
    }
}

public struct WordDocumentModel: Sendable {
    public let title: String
    public let formatLabel: String
    public let pages: [[WordBlock]]
    public let plainTextForSearch: String
    public var pageCount: Int { max(1, pages.count) }
}

public enum WordEngine {
    public static func load(url: URL, displayName: String) -> WordDocumentModel {
        let ext = url.pathExtension.lowercased()
        let rawBlocks: [WordBlock]
        if ext == "docx" || isZipFile(url), let zip = try? ZipArchiveReader(url: url),
           let docXml = zip.readEntry(named: "word/document.xml") {
            let rels = parseRelsXml(zip.readEntry(named: "word/_rels/document.xml.rels"))
            var media: [String: Data] = [:]
            for name in zip.allEntryNames where name.hasPrefix("word/media/") {
                if let d = zip.readEntry(named: name) {
                    media[String(name.dropFirst("word/".count))] = d
                }
            }
            rawBlocks = DocxXmlDelegate.parse(xmlData: docXml, rels: rels, media: media)
        } else if isRtfFile(url), let txt = try? String(contentsOf: url, encoding: .utf8) {
            rawBlocks = parseRtfText(txt)
        } else {
            rawBlocks = parseLegacyBinaryStrings(url)
        }

        let blocks = rawBlocks.isEmpty
            ? [WordBlock.paragraph(id: "empty_0", text: "(No extractable text found in \(displayName))", isBold: false, isItalic: false, isBullet: false)]
            : rawBlocks
        let pages = paginate(blocks)
        let plain = blocks.map { blk -> String in
            switch blk {
            case .heading(_, _, let t): return t
            case .paragraph(_, let t, _, _, _): return t
            case .table(_, let h, let r): return ([h] + r).flatMap { $0 }.joined(separator: " ")
            case .image(_, let n, _): return n
            }
        }.joined(separator: "\n")

        return WordDocumentModel(
            title: displayName,
            formatLabel: ext == "doc" ? "DOC" : "DOCX",
            pages: pages,
            plainTextForSearch: plain
        )
    }

    private static func paginate(_ blocks: [WordBlock]) -> [[WordBlock]] {
        var result: [[WordBlock]] = []
        var current: [WordBlock] = []
        var weight = 0
        for blk in blocks {
            let w: Int
            switch blk {
            case .heading: w = 3
            case .paragraph(_, let t, _, _, _): w = max(1, t.count / 95) + 1
            case .table(_, _, let rows): w = min(10, rows.count + 2)
            case .image: w = 8
            }
            if weight + w > 22 && !current.isEmpty {
                result.append(current)
                current = []
                weight = 0
            }
            current.append(blk)
            weight += w
        }
        if !current.isEmpty { result.append(current) }
        if result.isEmpty { result.append([]) }
        return result
    }

    private static func parseRtfText(_ raw: String) -> [WordBlock] {
        var out: [WordBlock] = []
        let stripped = raw
            .replacingOccurrences(of: #"\{\\\*\\[^}]+\}"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: #"\\par[d]?\b"#, with: "\n", options: .regularExpression)
            .replacingOccurrences(of: #"\\[a-zA-Z]+-?\d* ?"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: "{", with: "")
            .replacingOccurrences(of: "}", with: "")
        for (i, line) in stripped.components(separatedBy: .newlines).enumerated() {
            let t = line.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !t.isEmpty else { continue }
            if i == 0 && t.count < 72 {
                out.append(.heading(id: "rtf_h_\(i)", level: 1, text: t))
            } else {
                out.append(.paragraph(id: "rtf_p_\(i)", text: t, isBold: false, isItalic: false, isBullet: false))
            }
        }
        return out
    }

    private static func parseLegacyBinaryStrings(_ url: URL) -> [WordBlock] {
        guard let data = try? Data(contentsOf: url) else { return [] }
        var runs: [String] = []
        var cur = ""
        for byte in data {
            if (byte >= 32 && byte <= 126) || byte == 10 || byte == 13 {
                cur.append(Character(UnicodeScalar(byte)))
            } else {
                let t = cur.trimmingCharacters(in: .whitespacesAndNewlines)
                if t.count >= 12, t.filter({ $0.isLetter || $0.isNumber }).count >= 6 {
                    runs.append(t)
                }
                cur = ""
            }
        }
        return Array(NSOrderedSet(array: runs).array.compactMap { $0 as? String }.prefix(180)).enumerated().map { idx, text in
            if idx == 0 && text.count < 72 {
                return .heading(id: "doc_h_\(idx)", level: 1, text: text)
            }
            return .paragraph(id: "doc_p_\(idx)", text: text, isBold: false, isItalic: false, isBullet: false)
        }
    }
}

private final class DocxXmlDelegate: NSObject, XMLParserDelegate {
    private var blocks: [WordBlock] = []
    private let rels: [String: String]
    private let media: [String: Data]

    private var counter = 0
    private var inParagraph = false
    private var inTable = false
    private var tableRows: [[String]] = []
    private var currentRow: [String] = []
    private var inCell = false
    private var cellBuffer = ""

    private var paraBuffer = ""
    private var paraStyle = ""
    private var isBullet = false
    private var isBold = false
    private var isItalic = false
    private var captureText = false

    private init(rels: [String: String], media: [String: Data]) {
        self.rels = rels
        self.media = media
    }

    static func parse(xmlData: Data, rels: [String: String], media: [String: Data]) -> [WordBlock] {
        let del = DocxXmlDelegate(rels: rels, media: media)
        let parser = XMLParser(data: xmlData)
        parser.delegate = del
        parser.parse()
        return del.blocks
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "tbl":
            inTable = true
            tableRows = []
        case "tr":
            if inTable { currentRow = [] }
        case "tc":
            if inTable { inCell = true; cellBuffer = "" }
        case "p":
            if inCell {
                if !cellBuffer.isEmpty { cellBuffer += " " }
            } else {
                inParagraph = true
                paraBuffer = ""
                paraStyle = ""
                isBullet = false
                isBold = false
                isItalic = false
            }
        case "pStyle":
            if inParagraph {
                paraStyle = attr(attributeDict, key: "val") ?? ""
            }
        case "numPr":
            if inParagraph { isBullet = true }
        case "b":
            if inParagraph && attr(attributeDict, key: "val") != "0" { isBold = true }
        case "i":
            if inParagraph && attr(attributeDict, key: "val") != "0" { isItalic = true }
        case "t":
            captureText = true
        case "tab":
            if inCell { cellBuffer += "  " } else if inParagraph { paraBuffer += "    " }
        case "br":
            if attr(attributeDict, key: "type") != "page" {
                if inCell { cellBuffer += " " } else if inParagraph { paraBuffer += "\n" }
            }
        case "blip":
            if let rId = attr(attributeDict, key: "embed"),
               let relTarget = rels[rId] {
                let key = relTarget.trimmingCharacters(in: CharacterSet(charactersIn: "/")).replacingOccurrences(of: "word/", with: "")
                if let imgData = media[key] {
                    counter += 1
                    blocks.append(.image(id: "img_\(counter)", name: (key as NSString).lastPathComponent, data: imgData))
                }
            }
        default:
            break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        guard captureText else { return }
        if inCell {
            cellBuffer += string
        } else if inParagraph {
            paraBuffer += string
        }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "t":
            captureText = false
        case "p":
            if !inCell && inParagraph {
                inParagraph = false
                let text = paraBuffer.trimmingCharacters(in: .whitespacesAndNewlines)
                if !text.isEmpty {
                    counter += 1
                    let s = paraStyle.lowercased()
                    if s == "title" || s == "heading1" || s == "1" {
                        blocks.append(.heading(id: "b_\(counter)", level: 1, text: text))
                    } else if s == "heading2" || s == "2" {
                        blocks.append(.heading(id: "b_\(counter)", level: 2, text: text))
                    } else if s == "heading3" || s == "subtitle" || s == "3" {
                        blocks.append(.heading(id: "b_\(counter)", level: 3, text: text))
                    } else {
                        blocks.append(.paragraph(id: "b_\(counter)", text: text, isBold: isBold, isItalic: isItalic, isBullet: isBullet))
                    }
                }
            }
        case "tc":
            if inCell {
                inCell = false
                currentRow.append(cellBuffer.trimmingCharacters(in: .whitespacesAndNewlines))
            }
        case "tr":
            if inTable && currentRow.contains(where: { !$0.isEmpty }) {
                tableRows.append(currentRow)
            }
        case "tbl":
            if inTable && !tableRows.isEmpty {
                counter += 1
                blocks.append(.table(id: "tbl_\(counter)", headers: tableRows[0], rows: Array(tableRows.dropFirst())))
            }
            inTable = false
        default:
            break
        }
    }
}

// MARK: - PowerPoint (.pptx, .ppt)

public struct SlideTableData: Hashable, Sendable {
    public let headers: [String]
    public let rows: [[String]]
}

public struct SlidePageModel: Identifiable, Hashable, Sendable {
    public var id: Int { slideNumber }
    public let slideNumber: Int
    public let headerLabel: String
    public let title: String
    public let bodyParagraphs: [String]
    public let calloutValue: String?
    public let calloutCaption: String?
    public let tables: [SlideTableData]
    public let images: [Data]
    public let notes: String
}

public struct PresentationModel: Sendable {
    public let fileName: String
    public let formatLabel: String
    public let slides: [SlidePageModel]
    public var slideCount: Int { max(1, slides.count) }
}

public enum PowerPointEngine {
    public static func load(url: URL, displayName: String) -> PresentationModel {
        let ext = url.pathExtension.lowercased()
        var slides: [SlidePageModel] = []

        if (ext == "pptx" || isZipFile(url)), let zip = try? ZipArchiveReader(url: url) {
            var media: [String: Data] = [:]
            var slidePaths: [String] = []
            for entryName in zip.allEntryNames {
                if entryName.hasPrefix("ppt/media/"), let d = zip.readEntry(named: entryName) {
                    media[String(entryName.dropFirst("ppt/".count))] = d
                } else if entryName.range(of: #"^ppt/slides/slide\d+\.xml$"#, options: .regularExpression) != nil {
                    slidePaths.append(entryName)
                }
            }

            slidePaths.sort { a, b in
                extractSlideIndex(a) < extractSlideIndex(b)
            }

            for (idx, sp) in slidePaths.enumerated() {
                guard let slideData = zip.readEntry(named: sp) else { continue }
                let slideFile = (sp as NSString).lastPathComponent
                let rels = parseRelsXml(zip.readEntry(named: "ppt/slides/_rels/\(slideFile).rels"))
                let parsed = PptxSlideXmlDelegate.parse(xmlData: slideData, slideNumber: idx + 1, rels: rels, media: media)

                var notesText = ""
                if let notesRel = rels.values.first(where: { $0.lowercased().contains("notesslide") }) {
                    let norm = notesRel.hasPrefix("../")
                        ? "ppt/\(notesRel.dropFirst(3))"
                        : (notesRel.hasPrefix("ppt/") ? notesRel : "ppt/slides/\(notesRel)")
                    if let nd = zip.readEntry(named: norm) {
                        notesText = PlainTextXmlDelegate.extractText(xmlData: nd)
                    }
                }
                slides.append(
                    SlidePageModel(
                        slideNumber: parsed.slideNumber,
                        headerLabel: parsed.headerLabel,
                        title: parsed.title,
                        bodyParagraphs: parsed.bodyParagraphs,
                        calloutValue: parsed.calloutValue,
                        calloutCaption: parsed.calloutCaption,
                        tables: parsed.tables,
                        images: parsed.images,
                        notes: notesText
                    )
                )
            }
        } else {
            // Legacy .ppt fallback extraction
            if let data = try? Data(contentsOf: url) {
                let strings = extractPrintableRuns(data)
                if !strings.isEmpty {
                    let chunked = stride(from: 0, to: strings.count, by: 6).map { i in
                        Array(strings[i..<min(i + 6, strings.count)])
                    }
                    slides = chunked.enumerated().map { idx, lines in
                        SlidePageModel(
                            slideNumber: idx + 1,
                            headerLabel: "PowerPoint 97-2003",
                            title: lines.first ?? "Slide \(idx + 1)",
                            bodyParagraphs: Array(lines.dropFirst()),
                            calloutValue: nil,
                            calloutCaption: nil,
                            tables: [],
                            images: [],
                            notes: ""
                        )
                    }
                }
            }
        }

        if slides.isEmpty {
            slides = [
                SlidePageModel(
                    slideNumber: 1,
                    headerLabel: displayName,
                    title: displayName,
                    bodyParagraphs: ["No extractable slide elements found in this deck."],
                    calloutValue: nil,
                    calloutCaption: nil,
                    tables: [],
                    images: [],
                    notes: ""
                )
            ]
        }

        return PresentationModel(
            fileName: displayName,
            formatLabel: ext == "ppt" ? "PPT" : "PPTX",
            slides: slides
        )
    }

    private static func extractSlideIndex(_ path: String) -> Int {
        let base = (path as NSString).lastPathComponent
        let digits = base.filter { $0.isNumber }
        return Int(digits) ?? 0
    }
}

private final class PptxSlideXmlDelegate: NSObject, XMLParserDelegate {
    private let slideNumber: Int
    private let rels: [String: String]
    private let media: [String: Data]

    private var runs: [String] = []
    private var images: [Data] = []
    private var tables: [SlideTableData] = []

    private var inTable = false
    private var tableRows: [[String]] = []
    private var currentRow: [String] = []
    private var inCell = false
    private var cellBuffer = ""
    private var inParagraph = false
    private var paraBuffer = ""
    private var captureText = false

    private init(slideNumber: Int, rels: [String: String], media: [String: Data]) {
        self.slideNumber = slideNumber
        self.rels = rels
        self.media = media
    }

    static func parse(xmlData: Data, slideNumber: Int, rels: [String: String], media: [String: Data]) -> SlidePageModel {
        let del = PptxSlideXmlDelegate(slideNumber: slideNumber, rels: rels, media: media)
        let parser = XMLParser(data: xmlData)
        parser.delegate = del
        parser.parse()

        var seen = Set<String>()
        let uniqueRuns = del.runs.filter { !$0.isEmpty && seen.insert($0).inserted }
        let title = uniqueRuns.first ?? "Slide \(slideNumber)"
        let rest = Array(uniqueRuns.dropFirst())

        var kpiIdx: Int?
        for (i, r) in rest.enumerated() where r.count <= 16 && r.contains(where: { $0.isNumber }) && !r.hasSuffix(".") {
            if rest.count >= 2 { kpiIdx = i; break }
        }
        let calloutVal = kpiIdx.map { rest[$0] }
        let calloutCap = kpiIdx.flatMap { i -> String? in
            (i + 1 < rest.count && rest[i + 1].count <= 28) ? rest[i + 1] : nil
        }
        let body = rest.enumerated().compactMap { i, v -> String? in
            if i == kpiIdx { return nil }
            if calloutCap != nil, let k = kpiIdx, i == k + 1 { return nil }
            return v
        }

        return SlidePageModel(
            slideNumber: slideNumber,
            headerLabel: slideNumber == 1 ? "Presentation Overview" : "Slide Deck",
            title: title,
            bodyParagraphs: body,
            calloutValue: calloutVal,
            calloutCaption: calloutCap,
            tables: del.tables,
            images: del.images,
            notes: ""
        )
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "tbl": inTable = true; tableRows = []
        case "tr": if inTable { currentRow = [] }
        case "tc": if inTable { inCell = true; cellBuffer = "" }
        case "p": inParagraph = true; paraBuffer = ""
        case "t": captureText = true
        case "blip":
            if let embed = attr(attributeDict, key: "embed"), let target = rels[embed] {
                let norm = target.replacingOccurrences(of: "../", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                if let d = media[norm] { images.append(d) }
            }
        default: break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        guard captureText else { return }
        if inCell { cellBuffer += string }
        else if inParagraph { paraBuffer += string }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "t": captureText = false
        case "p":
            let txt = paraBuffer.trimmingCharacters(in: .whitespacesAndNewlines)
            if inCell {
                if !txt.isEmpty && !cellBuffer.isEmpty { cellBuffer += " " }
            } else if !txt.isEmpty {
                runs.append(txt)
            }
            inParagraph = false
        case "tc":
            if inCell { inCell = false; currentRow.append(cellBuffer.trimmingCharacters(in: .whitespacesAndNewlines)) }
        case "tr":
            if inTable && !currentRow.isEmpty { tableRows.append(currentRow) }
        case "tbl":
            if inTable && !tableRows.isEmpty {
                tables.append(SlideTableData(headers: tableRows[0], rows: Array(tableRows.dropFirst())))
            }
            inTable = false
        default: break
        }
    }
}

// MARK: - Spreadsheets (.xlsx, .xls, .csv)

public struct CellCoordinate: Hashable, Sendable {
    public let row: Int
    public let col: Int
    public init(_ row: Int, _ col: Int) { self.row = row; self.col = col }
}

public struct SpreadsheetCell: Hashable, Sendable {
    public let rowIndex: Int
    public let colIndex: Int
    public let ref: String
    public let displayValue: String
    public let formula: String?
    public let numericValue: Double?
    public let isNumeric: Bool
}

public struct WorksheetModel: Identifiable, Sendable {
    public var id: String { name }
    public let name: String
    public let rowCount: Int
    public let colCount: Int
    public let cells: [CellCoordinate: SpreadsheetCell]

    public func cellAt(row: Int, col: Int) -> SpreadsheetCell? {
        cells[CellCoordinate(row, col)]
    }
}

public struct WorkbookModel: Sendable {
    public let fileName: String
    public let formatLabel: String
    public let sheets: [WorksheetModel]
}

public enum SpreadsheetEngine {
    public static func load(url: URL, displayName: String) -> WorkbookModel {
        let ext = url.pathExtension.lowercased()
        let sheets: [WorksheetModel]
        if ext == "csv" {
            sheets = [parseCsv(url: url)]
        } else if (ext == "xlsx" || isZipFile(url)), let zip = try? ZipArchiveReader(url: url) {
            sheets = parseXlsx(zip: zip)
        } else {
            sheets = parseLegacyXlsFallback(url: url)
        }

        let finalSheets = sheets.isEmpty ? [WorksheetModel(name: "Sheet1", rowCount: 1, colCount: 1, cells: [:])] : sheets
        return WorkbookModel(
            fileName: displayName,
            formatLabel: ext.isEmpty ? "XLSX" : ext.uppercased(),
            sheets: finalSheets
        )
    }

    public static func columnLabel(for index: Int) -> String {
        var n = index + 1
        var out = ""
        while n > 0 {
            let rem = (n - 1) % 26
            out.append(Character(UnicodeScalar(65 + rem)!))
            n = (n - 1) / 26
        }
        return String(out.reversed())
    }

    public static func parseCellRef(_ ref: String) -> (Int, Int)? {
        let up = ref.uppercased()
        var letters = ""
        var digits = ""
        for ch in up {
            if ch.isLetter && digits.isEmpty { letters.append(ch) }
            else if ch.isNumber { digits.append(ch) }
            else { return nil }
        }
        guard !letters.isEmpty, let rowNum = Int(digits), rowNum > 0 else { return nil }
        var col = 0
        for ch in letters.utf8 {
            col = col * 26 + Int(ch - 65 + 1)
        }
        return (rowNum - 1, col - 1)
    }

    private static func parseCsv(url: URL) -> WorksheetModel {
        let text = (try? String(contentsOf: url, encoding: .utf8))
            ?? (try? String(contentsOf: url, encoding: .isoLatin1))
            ?? ""
        var rows: [[String]] = []
        var curRow: [String] = []
        var field = ""
        var inQuotes = false
        let chars = Array(text)
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if inQuotes {
                if ch == "\"" {
                    if i + 1 < chars.count && chars[i + 1] == "\"" {
                        field.append("\"")
                        i += 1
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else if ch == "\"" {
                inQuotes = true
            } else if ch == "," {
                curRow.append(field)
                field = ""
            } else if ch == "\r" || ch == "\n" {
                if ch == "\r" && i + 1 < chars.count && chars[i + 1] == "\n" { i += 1 }
                curRow.append(field)
                field = ""
                rows.append(curRow)
                curRow = []
            } else {
                field.append(ch)
            }
            i += 1
        }
        if !field.isEmpty || !curRow.isEmpty {
            curRow.append(field)
            rows.append(curRow)
        }

        var map: [CellCoordinate: SpreadsheetCell] = [:]
        var maxCols = 1
        for (r, cols) in rows.enumerated() {
            maxCols = max(maxCols, cols.count)
            for (c, raw) in cols.enumerated() {
                let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                let num = parseNumeric(trimmed)
                map[CellCoordinate(r, c)] = SpreadsheetCell(
                    rowIndex: r,
                    colIndex: c,
                    ref: "\(columnLabel(for: c))\(r + 1)",
                    displayValue: trimmed,
                    formula: nil,
                    numericValue: num,
                    isNumeric: num != nullCheck(num)
                )
            }
        }
        return WorksheetModel(name: "CSV", rowCount: max(1, rows.count), colCount: maxCols, cells: map)
    }

    private static func nullCheck(_ d: Double?) -> Bool { d != nil }

    private static func parseXlsx(zip: ZipArchiveReader) -> [WorksheetModel] {
        let sharedStrings = zip.readEntry(named: "xl/sharedStrings.xml").map { XlsxSharedStringsDelegate.parse($0) } ?? []
        let rels = parseRelsXml(zip.readEntry(named: "xl/_rels/workbook.xml.rels"))
        let sheetDefs = zip.readEntry(named: "xl/workbook.xml").map { XlsxWorkbookDelegate.parse($0, rels: rels) } ?? []

        var out: [WorksheetModel] = []
        for (name, path) in sheetDefs {
            guard let data = zip.readEntry(named: path) else { continue }
            out.append(XlsxSheetDelegate.parse(name: name, xmlData: data, sharedStrings: sharedStrings))
        }
        return out
    }

    private static func parseLegacyXlsFallback(url: URL) -> [WorksheetModel] {
        guard let data = try? Data(contentsOf: url) else { return [] }
        let strings = extractPrintableRuns(data)
        var map: [CellCoordinate: SpreadsheetCell] = [:]
        for (idx, s) in strings.prefix(200).enumerated() {
            let num = parseNumeric(s)
            map[CellCoordinate(idx, 0)] = SpreadsheetCell(
                rowIndex: idx,
                colIndex: 0,
                ref: "A\(idx + 1)",
                displayValue: s,
                formula: nil,
                numericValue: num,
                isNumeric: num != nil
            )
        }
        return [WorksheetModel(name: "Sheet1", rowCount: max(1, strings.prefix(200).count), colCount: 2, cells: map)]
    }

    static func parseNumeric(_ raw: String) -> Double? {
        let cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "$", with: "")
            .replacingOccurrences(of: ",", with: "")
            .replacingOccurrences(of: "%", with: "")
            .replacingOccurrences(of: "+", with: "")
        return Double(cleaned)
    }
}

private final class XlsxSharedStringsDelegate: NSObject, XMLParserDelegate {
    private var list: [String] = []
    private var inSi = false
    private var captureT = false
    private var buf = ""

    static func parse(_ data: Data) -> [String] {
        let del = XlsxSharedStringsDelegate()
        let p = XMLParser(data: data)
        p.delegate = del
        p.parse()
        return del.list
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        if local == "si" { inSi = true; buf = "" }
        else if local == "t" && inSi { captureT = true }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if captureT { buf += string }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        if local == "t" { captureT = false }
        else if local == "si" { list.append(buf); inSi = false }
    }
}

private final class XlsxWorkbookDelegate: NSObject, XMLParserDelegate {
    private let rels: [String: String]
    private var sheets: [(String, String)] = []
    private var idx = 1

    private init(rels: [String: String]) { self.rels = rels }

    static func parse(_ data: Data, rels: [String: String]) -> [(String, String)] {
        let del = XlsxWorkbookDelegate(rels: rels)
        let p = XMLParser(data: data)
        p.delegate = del
        p.parse()
        return del.sheets
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        guard local == "sheet" else { return }
        let name = attributeDict["name"] ?? "Sheet\(idx)"
        let rId = attr(attributeDict, key: "id")
        let rawTarget = rId.flatMap { rels[$0] }?.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let normalized: String
        if let t = rawTarget {
            normalized = t.hasPrefix("xl/") ? t : "xl/\(t)"
        } else {
            normalized = "xl/worksheets/sheet\(idx).xml"
        }
        sheets.append((name, normalized))
        idx += 1
    }
}

private final class XlsxSheetDelegate: NSObject, XMLParserDelegate {
    private let sharedStrings: [String]
    private var cells: [CellCoordinate: SpreadsheetCell] = [:]
    private var maxRow = 1
    private var maxCol = 1

    private var inCell = false
    private var curRef = ""
    private var curType = ""
    private var captureF = false
    private var captureV = false
    private var captureT = false
    private var fBuf = ""
    private var vBuf = ""

    private init(sharedStrings: [String]) { self.sharedStrings = sharedStrings }

    static func parse(name: String, xmlData: Data, sharedStrings: [String]) -> WorksheetModel {
        let del = XlsxSheetDelegate(sharedStrings: sharedStrings)
        let p = XMLParser(data: xmlData)
        p.delegate = del
        p.parse()
        return WorksheetModel(name: name, rowCount: del.maxRow, colCount: del.maxCol, cells: del.cells)
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "c":
            inCell = true
            curRef = attributeDict["r"] ?? ""
            curType = attributeDict["t"] ?? ""
            fBuf = ""
            vBuf = ""
        case "f": if inCell { captureF = true }
        case "v": if inCell { captureV = true }
        case "t": if inCell && curType == "inlineStr" { captureT = true }
        default: break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if captureF { fBuf += string }
        else if captureV || captureT { vBuf += string }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        switch local {
        case "f": captureF = false
        case "v": captureV = false
        case "t": captureT = false
        case "c":
            inCell = false
            guard let (r, c) = SpreadsheetEngine.parseCellRef(curRef) else { return }
            maxRow = max(maxRow, r + 1)
            maxCol = max(maxCol, c + 1)

            let resolved: String
            switch curType {
            case "s":
                if let idx = Int(vBuf), idx >= 0, idx < sharedStrings.count { resolved = sharedStrings[idx] }
                else { resolved = vBuf }
            case "b":
                resolved = vBuf == "1" ? "TRUE" : "FALSE"
            default:
                resolved = formatNumericString(vBuf)
            }
            let isStringType = (curType == "s" || curType == "inlineStr" || curType == "b" || curType == "str")
            let num: Double? = isStringType ? nil : (SpreadsheetEngine.parseNumeric(resolved) ?? Double(vBuf))
            let formula = fBuf.isEmpty ? nil : "=\(fBuf)"
            if !resolved.isEmpty || formula != nil {
                cells[CellCoordinate(r, c)] = SpreadsheetCell(
                    rowIndex: r,
                    colIndex: c,
                    ref: curRef,
                    displayValue: resolved,
                    formula: formula,
                    numericValue: num,
                    isNumeric: num != nil
                )
            }
        default: break
        }
    }

    private func formatNumericString(_ raw: String) -> String {
        guard !raw.isEmpty, let d = Double(raw) else { return raw }
        if d.truncatingRemainder(dividingBy: 1.0) == 0 && abs(d) < 1e12 {
            return String(Int64(d))
        }
        return String(format: "%.2f", d)
            .replacingOccurrences(of: #"\.?0+$"#, with: "", options: .regularExpression)
    }
}

// MARK: - Images (.png, .jpg, .jpeg, .webp, .bmp, .gif)

public struct LoadedImageModel: Sendable {
    public let cgImage: CGImage
    public let widthPx: Int
    public let heightPx: Int
    public let sizeBytes: Int64
    public let formatLabel: String
    public let cameraDescription: String?
}

public enum ImageEngine {
    public static func load(url: URL) -> LoadedImageModel? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let cg = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
            return nil
        }
        let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
        let tiff = props?[kCGImagePropertyTIFFDictionary] as? [CFString: Any]
        let make = tiff?[kCGImagePropertyTIFFMake] as? String
        let model = tiff?[kCGImagePropertyTIFFModel] as? String
        let cam = [make, model].compactMap { $0 }.joined(separator: " ").trimmingCharacters(in: .whitespaces)
        let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.int64Value ?? 0
        return LoadedImageModel(
            cgImage: cg,
            widthPx: cg.width,
            heightPx: cg.height,
            sizeBytes: size,
            formatLabel: url.pathExtension.uppercased(),
            cameraDescription: cam.isEmpty ? nil : cam
        )
    }
}

// MARK: - Shared XML / File Signature Helpers

private func attr(_ dict: [String: String], key: String) -> String? {
    if let exact = dict[key] { return exact }
    return dict.first(where: { $0.key.components(separatedBy: ":").last == key })?.value
}

private func isZipFile(_ url: URL) -> Bool {
    guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
    defer { try? handle.close() }
    let header = handle.readData(ofLength: 2)
    return header.count == 2 && header[0] == 0x50 && header[1] == 0x4B
}

private func isRtfFile(_ url: URL) -> Bool {
    guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
    defer { try? handle.close() }
    let header = handle.readData(ofLength: 5)
    return String(data: header, encoding: .ascii)?.hasPrefix("{\\rtf") == true
}

private func parseRelsXml(_ data: Data?) -> [String: String] {
    guard let data else { return [:] }
    return RelsXmlDelegate.parse(data)
}

private final class RelsXmlDelegate: NSObject, XMLParserDelegate {
    private var map: [String: String] = [:]
    static func parse(_ data: Data) -> [String: String] {
        let del = RelsXmlDelegate()
        let p = XMLParser(data: data)
        p.delegate = del
        p.parse()
        return del.map
    }
    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        let local = elementName.components(separatedBy: ":").last ?? elementName
        if local == "Relationship", let id = attributeDict["Id"], let target = attributeDict["Target"] {
            map[id] = target
        }
    }
}

private final class PlainTextXmlDelegate: NSObject, XMLParserDelegate {
    private var out: [String] = []
    private var capture = false
    private var buf = ""
    static func extractText(xmlData: Data) -> String {
        let del = PlainTextXmlDelegate()
        let p = XMLParser(data: xmlData)
        p.delegate = del
        p.parse()
        return del.out.joined(separator: " ")
    }
    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes attributeDict: [String: String]) {
        if (elementName.components(separatedBy: ":").last ?? elementName) == "t" {
            capture = true; buf = ""
        }
    }
    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if capture { buf += string }
    }
    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName: String?) {
        if (elementName.components(separatedBy: ":").last ?? elementName) == "t" {
            capture = false
            let t = buf.trimmingCharacters(in: .whitespacesAndNewlines)
            if !t.isEmpty { out.append(t) }
        }
    }
}

private func extractPrintableRuns(_ data: Data) -> [String] {
    var runs: [String] = []
    var cur = ""
    for byte in data {
        if (byte >= 32 && byte <= 126) || byte == 10 || byte == 13 {
            cur.append(Character(UnicodeScalar(byte)))
        } else {
            let t = cur.trimmingCharacters(in: .whitespacesAndNewlines)
            if t.count >= 8 && t.filter({ $0.isLetter || $0.isNumber }).count >= 4 {
                runs.append(t)
            }
            cur = ""
        }
    }
    return Array(NSOrderedSet(array: runs).array.compactMap { $0 as? String })
}
