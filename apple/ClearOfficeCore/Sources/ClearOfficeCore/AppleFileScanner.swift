import Foundation

public struct StorageLocationSummary: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let symbolName: String
    public let directoryURL: URL?
}

public enum AppleFileScanner {

    public static func importedDirectory() -> URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = docs.appendingPathComponent("Imported", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    public static func getStorageLocations() -> [StorageLocationSummary] {
        let fm = FileManager.default
        let docsDir = fm.urls(for: .documentDirectory, in: .userDomainMask).first
        let downloadsDir = fm.urls(for: .downloadsDirectory, in: .userDomainMask).first
        let importedDir = importedDirectory()

        var capacitySubtitle = "Local Storage"
        if let home = docsDir,
           let values = try? home.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeTotalCapacityKey]),
           let avail = values.volumeAvailableCapacityForImportantUsage,
           let total = values.volumeTotalCapacity {
            let freeGb = Double(avail) / 1_073_741_824.0
            let totGb = Double(total) / 1_073_741_824.0
            capacitySubtitle = String(format: "%.1f GB free of %.1f GB", freeGb, totGb)
        }

        let importedCount = countSupportedFiles(in: importedDir)
        let docsCount = docsDir.map { countSupportedFiles(in: $0) } ?? 0
        let dlCount = downloadsDir.map { countSupportedFiles(in: $0) } ?? 0

        var out: [StorageLocationSummary] = [
            StorageLocationSummary(
                id: "device",
                title: "On This Device",
                subtitle: capacitySubtitle,
                symbolName: "internaldrive",
                directoryURL: docsDir
            )
        ]
        if let dl = downloadsDir {
            out.append(
                StorageLocationSummary(
                    id: "downloads",
                    title: "Downloads",
                    subtitle: "\(dlCount) supported files",
                    symbolName: "arrow.down.circle",
                    directoryURL: dl
                )
            )
        }
        if let d = docsDir {
            out.append(
                StorageLocationSummary(
                    id: "documents",
                    title: "Documents",
                    subtitle: "\(docsCount) supported files",
                    symbolName: "folder",
                    directoryURL: d
                )
            )
        }
        out.append(
            StorageLocationSummary(
                id: "imported",
                title: "Imported Files",
                subtitle: "\(importedCount) files · Offline available",
                symbolName: "tray.and.arrow.down",
                directoryURL: importedDir
            )
        )
        return out
    }

    public static func listDirectory(_ url: URL, filterKind: DocumentKind? = nil) -> [DeviceFileItem] {
        let fm = FileManager.default
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }

        guard let children = try? fm.contentsOfDirectory(
            at: url,
            includingPropertiesForKeys: [.isDirectoryKey, .fileSizeKey, .contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else {
            return []
        }

        var items: [DeviceFileItem] = []
        for child in children {
            let res = try? child.resourceValues(forKeys: [.isDirectoryKey, .fileSizeKey, .contentModificationDateKey])
            let isDir = res?.isDirectory ?? false
            let name = child.lastPathComponent
            if isDir {
                items.append(
                    DeviceFileItem(
                        id: child.path,
                        url: child,
                        displayName: name,
                        fileExtension: "",
                        kind: .unknown,
                        sizeBytes: 0,
                        lastModified: res?.contentModificationDate ?? Date(),
                        isDirectory: true,
                        sourceLabel: url.lastPathComponent
                    )
                )
            } else if DocumentKind.isSupported(fileName: name) {
                let kind = DocumentKind.detect(fileName: name)
                if filterKind == nil || kind == filterKind {
                    items.append(
                        DeviceFileItem(
                            id: child.standardizedFileURL.path,
                            url: child,
                            displayName: name,
                            fileExtension: child.pathExtension.lowercased(),
                            kind: kind,
                            sizeBytes: Int64(res?.fileSize ?? 0),
                            lastModified: res?.contentModificationDate ?? Date(),
                            isDirectory: false,
                            sourceLabel: url.lastPathComponent
                        )
                    )
                }
            }
        }
        return items.sorted { a, b in
            if a.isDirectory != b.isDirectory { return a.isDirectory && !b.isDirectory }
            return a.lastModified > b.lastModified
        }
    }

    public static func scanKnownLocalDocuments(filterKind: DocumentKind? = nil) -> [DeviceFileItem] {
        let fm = FileManager.default
        let candidates = [
            importedDirectory(),
            fm.urls(for: .documentDirectory, in: .userDomainMask).first,
            fm.urls(for: .downloadsDirectory, in: .userDomainMask).first
        ].compactMap { $0 }

        var byId: [String: DeviceFileItem] = [:]
        for dir in candidates {
            for item in listDirectory(dir, filterKind: filterKind) where !item.isDirectory {
                byId[item.id] = item
            }
        }
        return Array(byId.values).sorted { $0.lastModified > $1.lastModified }
    }

    public static func prepareDocument(from url: URL, importCopy: Bool = false) -> OpenedDocument? {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }

        let name = url.lastPathComponent
        let ext = url.pathExtension.lowercased()
        let kind = DocumentKind.detect(fileName: name)
        let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.int64Value ?? 0

        #if os(macOS)
        let bookmark = try? url.bookmarkData(options: .withSecurityScope, includingResourceValuesForKeys: nil, relativeTo: nil)
        #else
        let bookmark = try? url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
        #endif

        let workingURL: URL
        if importCopy {
            let dest = uniqueFileURL(in: importedDirectory(), fileName: name)
            do {
                try FileManager.default.copyItem(at: url, to: dest)
                workingURL = dest
            } catch {
                workingURL = url
            }
        } else {
            workingURL = url
        }

        let canonical = workingURL.standardizedFileURL.path
        return OpenedDocument(
            documentKey: canonical,
            url: workingURL,
            workingURL: workingURL,
            displayName: workingURL.lastPathComponent,
            fileExtension: ext,
            kind: kind,
            sizeBytes: size,
            bookmarkData: bookmark
        )
    }

    public static func resolveBookmark(_ data: Data) -> URL? {
        var stale = false
        #if os(macOS)
        return try? URL(resolvingBookmarkData: data, options: .withSecurityScope, relativeTo: nil, bookmarkDataIsStale: &stale)
        #else
        return try? URL(resolvingBookmarkData: data, options: [], relativeTo: nil, bookmarkDataIsStale: &stale)
        #endif
    }

    private static func countSupportedFiles(in dir: URL) -> Int {
        listDirectory(dir).filter { !$0.isDirectory }.count
    }

    private static func uniqueFileURL(in dir: URL, fileName: String) -> URL {
        var candidate = dir.appendingPathComponent(fileName)
        if !FileManager.default.fileExists(atPath: candidate.path) { return candidate }
        let base = (fileName as NSString).deletingPathExtension
        let ext = (fileName as NSString).pathExtension
        var idx = 1
        while FileManager.default.fileExists(atPath: candidate.path) {
            let next = ext.isEmpty ? "\(base)_\(idx)" : "\(base)_\(idx).\(ext)"
            candidate = dir.appendingPathComponent(next)
            idx += 1
        }
        return candidate
    }
}
