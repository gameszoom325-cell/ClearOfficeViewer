import Foundation
import SwiftUI
import ClearOfficeCore

public enum MobileTab: Hashable {
    case home, files, history, settings
}

public enum DesktopWorkspaceTab: String, CaseIterable {
    case reader = "Reader"
    case library = "Library"
    case history = "History"
    case settings = "Settings"
}

public struct OpenDocumentTab: Identifiable, Hashable {
    public var id: String { doc.documentKey }
    public var doc: OpenedDocument
    public var initialPage: Int
}

@MainActor
public final class ClearOfficeWorkspaceModel: ObservableObject {
    public let historyStore = HistoryStore()
    public let settingsStore = SettingsStore()
    public let pdfEngine = ApplePdfEngine()

    @Published public var history: [HistoryRecord] = []
    @Published public var deviceDocuments: [DeviceFileItem] = []
    @Published public var storageLocations: [StorageLocationSummary] = []

    // Multi-tab document state (used by iPad and macOS!)
    @Published public var openTabs: [OpenDocumentTab] = []
    @Published public var activeTabId: String?

    // Mobile & iPad single-active-viewer route state
    @Published public var mobileTab: MobileTab = .home
    @Published public var desktopWorkspaceTab: DesktopWorkspaceTab = .library
    @Published public var showRecentAllSheet: Bool = false
    @Published public var recentInitialFilter: DocumentKind? = nil

    @Published public var currentBrowserDirectory: URL? = nil
    @Published public var browserFiles: [DeviceFileItem] = []
    @Published public var errorAlertMessage: String? = nil

    public var activeTab: OpenDocumentTab? {
        openTabs.first(where: { $0.id == activeTabId })
    }

    public init() {
        historyStore.$entries
            .receive(on: DispatchQueue.main)
            .assign(to: &$history)
        refreshStorage()
    }

    public func refreshStorage() {
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let locs = AppleFileScanner.getStorageLocations()
            let docs = AppleFileScanner.scanKnownLocalDocuments()
            let curDir = self?.currentBrowserDirectory
                ?? locs.first(where: { $0.id == "documents" })?.directoryURL
            let dirFiles = curDir.map { AppleFileScanner.listDirectory($0) } ?? []

            DispatchQueue.main.async {
                self?.storageLocations = locs
                self?.deviceDocuments = docs
                if self?.currentBrowserDirectory != nil || !dirFiles.isEmpty {
                    self?.browserFiles = dirFiles
                }
            }
        }
    }

    public func browseDirectory(_ url: URL?) {
        currentBrowserDirectory = url
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let target = url ?? AppleFileScanner.getStorageLocations().first(where: { $0.id == "documents" })?.directoryURL
            let files = target.map { AppleFileScanner.listDirectory($0) } ?? []
            DispatchQueue.main.async {
                self?.browserFiles = files
            }
        }
    }

    public func openURL(_ url: URL, importCopy: Bool = false) {
        guard let opened = AppleFileScanner.prepareDocument(from: url, importCopy: importCopy) else {
            errorAlertMessage = "Unable to access \(url.lastPathComponent)."
            return
        }
        activateOpenedDocument(opened)
    }

    public func openMultipleURLs(_ urls: [URL], importCopy: Bool = true) {
        for (idx, u) in urls.enumerated() {
            if let opened = AppleFileScanner.prepareDocument(from: u, importCopy: importCopy) {
                if idx == urls.count - 1 {
                    activateOpenedDocument(opened)
                } else {
                    ensureTabAdded(opened, makeActive: false)
                }
            }
        }
        refreshStorage()
    }

    public func openHistoryEntry(_ record: HistoryRecord) {
        let targetURL: URL
        if let bm = record.bookmarkData, let resolved = AppleFileScanner.resolveBookmark(bm) {
            targetURL = resolved
        } else {
            targetURL = URL(fileURLWithPath: record.filePath)
        }
        guard FileManager.default.fileExists(atPath: targetURL.path) || record.bookmarkData != nil else {
            errorAlertMessage = "File is no longer accessible: \(record.displayName)"
            return
        }
        if let opened = AppleFileScanner.prepareDocument(from: targetURL, importCopy: false) {
            activateOpenedDocument(opened)
        }
    }

    public func closeTab(_ id: String) {
        openTabs.removeAll { $0.id == id }
        if activeTabId == id {
            activeTabId = openTabs.last?.id
        }
        if openTabs.isEmpty && desktopWorkspaceTab == .reader {
            desktopWorkspaceTab = .library
        }
    }

    public func closeActiveDocument() {
        if let activeId = activeTabId {
            closeTab(activeId)
        }
    }

    public func updateProgress(documentKey: String, pageOrSlide: Int, total: Int, extra: String = "") {
        historyStore.updateProgress(documentKey: documentKey, lastPageOrSlide: pageOrSlide, totalPagesOrSlides: total, extraSummary: extra)
        if let idx = openTabs.firstIndex(where: { $0.id == documentKey }) {
            openTabs[idx].initialPage = pageOrSlide
        }
    }

    public func togglePin(_ key: String) {
        historyStore.togglePin(documentKey: key)
    }

    public func removeHistory(_ key: String) {
        historyStore.removeEntry(documentKey: key)
    }

    public func clearAllHistory() {
        historyStore.clearAll()
    }

    private func activateOpenedDocument(_ opened: OpenedDocument) {
        let prev = historyStore.record(for: opened.documentKey)
        let startPage = settingsStore.settings.rememberLastPage ? max(1, prev?.lastPageOrSlide ?? 1) : 1

        if settingsStore.settings.trackRecentDocuments {
            historyStore.recordOpen(
                documentKey: opened.documentKey,
                filePath: opened.workingURL.path,
                displayName: opened.displayName,
                fileExtension: opened.fileExtension,
                kind: opened.kind,
                sizeBytes: opened.sizeBytes,
                totalPagesOrSlides: prev?.totalPagesOrSlides ?? 1,
                extraSummary: prev?.extraSummary ?? "",
                bookmarkData: opened.bookmarkData
            )
        }

        ensureTabAdded(opened, startPage: startPage, makeActive: true)
        desktopWorkspaceTab = .reader
        showRecentAllSheet = false
    }

    private func ensureTabAdded(_ opened: OpenedDocument, startPage: Int = 1, makeActive: Bool) {
        if let idx = openTabs.firstIndex(where: { $0.id == opened.documentKey }) {
            openTabs[idx].doc = opened
        } else {
            openTabs.append(OpenDocumentTab(doc: opened, initialPage: startPage))
        }
        if makeActive {
            activeTabId = opened.documentKey
        }
    }
}
