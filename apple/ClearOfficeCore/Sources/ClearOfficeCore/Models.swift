import Foundation
import CoreGraphics

public enum DocumentKind: String, Codable, CaseIterable, Sendable {
    case pdf
    case word
    case powerpoint
    case excel
    case image
    case html
    case unknown

    public var shortLabel: String {
        switch self {
        case .pdf: return "PDF"
        case .word: return "DOCX"
        case .powerpoint: return "PPTX"
        case .excel: return "XLSX"
        case .image: return "IMG"
        case .html: return "HTML"
        case .unknown: return "FILE"
        }
    }

    public var displayFilterName: String {
        switch self {
        case .pdf: return "PDF"
        case .word: return "Word"
        case .powerpoint: return "PowerPoint"
        case .excel: return "Excel"
        case .image: return "Images"
        case .html: return "HTML"
        case .unknown: return "Other"
        }
    }

    public static let supportedExtensions: Set<String> = [
        "pdf",
        "doc", "docx",
        "ppt", "pptx",
        "xls", "xlsx", "csv",
        "png", "jpg", "jpeg", "webp", "bmp", "gif",
        "htm", "html"
    ]

    public static let imageExtensions: Set<String> = ["png", "jpg", "jpeg", "webp", "bmp", "gif"]

    public static func detect(fileName: String) -> DocumentKind {
        let ext = (fileName as NSString).pathExtension.lowercased()
        switch ext {
        case "pdf": return .pdf
        case "doc", "docx": return .word
        case "ppt", "pptx": return .powerpoint
        case "xls", "xlsx", "csv": return .excel
        case "png", "jpg", "jpeg", "webp", "bmp", "gif": return .image
        case "htm", "html": return .html
        default: return .unknown
        }
    }

    public static func isSupported(fileName: String) -> Bool {
        let ext = (fileName as NSString).pathExtension.lowercased()
        return supportedExtensions.contains(ext)
    }
}

public enum SortOrder: String, CaseIterable, Sendable {
    case lastOpened = "Last Opened"
    case nameAsc = "Name A–Z"
    case sizeDesc = "File Size"
    case type = "Type"
}

public struct HistoryRecord: Identifiable, Hashable, Sendable {
    public var id: String { documentKey }
    public let rowId: Int64
    public let documentKey: String
    public let filePath: String
    public let displayName: String
    public let fileExtension: String
    public let kind: DocumentKind
    public let sizeBytes: Int64
    public let lastOpenedTimestamp: TimeInterval
    public let openCount: Int
    public let lastPageOrSlide: Int
    public let totalPagesOrSlides: Int
    public let extraSummary: String
    public let pinned: Bool
    public let bookmarkData: Data?

    public init(
        rowId: Int64 = 0,
        documentKey: String,
        filePath: String,
        displayName: String,
        fileExtension: String,
        kind: DocumentKind,
        sizeBytes: Int64,
        lastOpenedTimestamp: TimeInterval,
        openCount: Int,
        lastPageOrSlide: Int,
        totalPagesOrSlides: Int,
        extraSummary: String = "",
        pinned: Bool = false,
        bookmarkData: Data? = nil
    ) {
        self.rowId = rowId
        self.documentKey = documentKey
        self.filePath = filePath
        self.displayName = displayName
        self.fileExtension = fileExtension
        self.kind = kind
        self.sizeBytes = sizeBytes
        self.lastOpenedTimestamp = lastOpenedTimestamp
        self.openCount = openCount
        self.lastPageOrSlide = lastPageOrSlide
        self.totalPagesOrSlides = totalPagesOrSlides
        self.extraSummary = extraSummary
        self.pinned = pinned
        self.bookmarkData = bookmarkData
    }
}

public struct DeviceFileItem: Identifiable, Hashable, Sendable {
    public let id: String
    public let url: URL
    public let displayName: String
    public let fileExtension: String
    public let kind: DocumentKind
    public let sizeBytes: Int64
    public let lastModified: Date
    public let isDirectory: Bool
    public let sourceLabel: String

    public init(
        id: String,
        url: URL,
        displayName: String,
        fileExtension: String,
        kind: DocumentKind,
        sizeBytes: Int64,
        lastModified: Date,
        isDirectory: Bool = false,
        sourceLabel: String = ""
    ) {
        self.id = id
        self.url = url
        self.displayName = displayName
        self.fileExtension = fileExtension
        self.kind = kind
        self.sizeBytes = sizeBytes
        self.lastModified = lastModified
        self.isDirectory = isDirectory
        self.sourceLabel = sourceLabel
    }
}

public struct OpenedDocument: Identifiable, Hashable, Sendable {
    public var id: String { documentKey }
    public let documentKey: String
    public let url: URL
    public let workingURL: URL
    public let displayName: String
    public let fileExtension: String
    public let kind: DocumentKind
    public let sizeBytes: Int64
    public let bookmarkData: Data?

    public init(
        documentKey: String,
        url: URL,
        workingURL: URL,
        displayName: String,
        fileExtension: String,
        kind: DocumentKind,
        sizeBytes: Int64,
        bookmarkData: Data? = nil
    ) {
        self.documentKey = documentKey
        self.url = url
        self.workingURL = workingURL
        self.displayName = displayName
        self.fileExtension = fileExtension
        self.kind = kind
        self.sizeBytes = sizeBytes
        self.bookmarkData = bookmarkData
    }
}

public enum ThemeMode: String, CaseIterable, Codable, Sendable {
    case light = "Light"
    case dark = "Dark"
    case system = "System"
}

public enum PdfLayoutMode: String, CaseIterable, Codable, Sendable {
    case singlePage = "Single Page"
    case continuous = "Continuous Scrolling"
    case twoPage = "Two-Page View"
    case twoPageContinuous = "Two-Page Continuous"
}

public enum DefaultZoomMode: String, CaseIterable, Codable, Sendable {
    case fitWidth = "Fit Width"
    case fitPage = "Fit Page"
    case zoom100 = "100%"
    case zoom115 = "115%"
    case zoom125 = "125%"
    case zoom150 = "150%"

    public var numericScale: CGFloat {
        switch self {
        case .fitWidth, .fitPage, .zoom100: return 1.0
        case .zoom115: return 1.15
        case .zoom125: return 1.25
        case .zoom150: return 1.50
        }
    }
}

public enum SaveBehaviorMode: String, CaseIterable, Codable, Sendable {
    case prompt = "Prompt before overwriting original"
    case overwrite = "Overwrite original when possible"
    case saveAsCopy = "Always save as copy"
}

public struct AppSettings: Codable, Equatable, Sendable {
    public var themeMode: ThemeMode = .light
    public var defaultZoomMode: DefaultZoomMode = .fitWidth
    public var defaultPdfLayout: PdfLayoutMode = .continuous
    public var rememberLastPage: Bool = true
    public var restorePreviousSession: Bool = true
    public var confirmBeforeClosingUnsaved: Bool = true
    public var trackRecentDocuments: Bool = true
    public var saveBehavior: SaveBehaviorMode = .prompt
    public var defaultAuthorName: String = "ClearOffice User"
    public var autoRunOcrOnScannedPdf: Bool = false

    public init() {}
}

public enum FormatHelpers {
    public static func formatSize(_ bytes: Int64) -> String {
        if bytes <= 0 { return "0 B" }
        let kb = Double(bytes) / 1024.0
        let mb = kb / 1024.0
        if mb >= 1.0 {
            return String(format: "%.1f MB", mb)
        } else if kb >= 1.0 {
            return String(format: "%.0f KB", kb)
        }
        return "\(bytes) B"
    }

    public static func formatRelativeDate(_ timestamp: TimeInterval) -> String {
        if timestamp <= 0 { return "Recently" }
        let date = Date(timeIntervalSince1970: timestamp)
        let cal = Calendar.current
        let timeFormatter = DateFormatter()
        timeFormatter.dateFormat = "h:mm a"
        let fullFormatter = DateFormatter()
        fullFormatter.dateFormat = "MMM d, yyyy"

        if cal.isDateInToday(date) {
            return "Today, \(timeFormatter.string(from: date))"
        } else if cal.isDateInYesterday(date) {
            return "Yesterday, \(timeFormatter.string(from: date))"
        } else {
            return fullFormatter.string(from: date)
        }
    }

    public static func historyGroupTitle(_ timestamp: TimeInterval) -> String {
        let date = Date(timeIntervalSince1970: timestamp)
        let cal = Calendar.current
        if cal.isDateInToday(date) { return "Today" }
        if cal.isDateInYesterday(date) { return "Yesterday" }
        if let sevenDays = cal.date(byAdding: .day, value: -7, to: Date()), date >= sevenDays {
            return "Previous 7 days"
        }
        return "Earlier"
    }
}
