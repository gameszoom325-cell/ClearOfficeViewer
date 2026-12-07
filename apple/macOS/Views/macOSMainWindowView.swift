import SwiftUI
import AppKit
import UniformTypeIdentifiers
import ClearOfficeCore

struct macOSMainWindowView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    @Environment(\.colorScheme) private var envScheme

    @State private var libraryFilterText = ""
    @State private var libraryIsGrid = true
    @State private var libraryCategory: LibraryRailCategory = .recent
    @State private var addedFolders: [URL] = []

    @State private var historySearch = ""
    @State private var historySort: SortOrder = .lastOpened
    @State private var confirmClearHistory = false
    @State private var settingsSection: MacSettingsSection = .general

    private var colors: ClearOfficeColors {
        let dark = envScheme == .dark || model.settingsStore.settings.themeMode == .dark
        return ClearOfficeColors.desktop(dark: dark)
    }

    var body: some View {
        VStack(spacing: 0) {
            // Top Stitch Desktop Workspace Header & Document Tabs (no duplicate traffic lights; native macOS title bar handles window controls)
            HStack(spacing: 12) {
                HStack(spacing: 8) {
                    ClearOfficeLogoMark(
                        size: 18,
                        accent: colors.accent,
                        checkColor: colors.isDark ? Color(hex: 0x202124) : .white
                    )
                    Text("ClearOfficeViewer")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(colors.onSurface)
                }

                // Multi-document open tabs
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        ForEach(model.openTabs) { tab in
                            let active = model.activeTabId == tab.id && model.desktopWorkspaceTab == .reader
                            HStack(spacing: 6) {
                                Image(systemName: symbolName(for: tab.doc.kind))
                                    .font(.system(size: 11))
                                    .foregroundColor(colors.badgeColors(for: tab.doc.kind).fg)
                                Text(tab.doc.displayName)
                                    .font(.system(size: 12, weight: active ? .semibold : .regular))
                                    .foregroundColor(colors.onSurface)
                                    .lineLimit(1)
                                Button {
                                    model.closeTab(tab.id)
                                } label: {
                                    Image(systemName: "xmark")
                                        .font(.system(size: 9, weight: .bold))
                                        .foregroundColor(colors.onSurfaceMuted)
                                }.buttonStyle(.plain)
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(active ? colors.surface : colors.appBackground)
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(active ? colors.accent : colors.border, lineWidth: 1))
                            .onTapGesture {
                                model.activeTabId = tab.id
                                model.desktopWorkspaceTab = .reader
                            }
                        }
                    }
                }

                Spacer()

                // Stitch Desktop top mode pills: Reader / Library / History / Settings
                HStack(spacing: 4) {
                    ForEach(DesktopWorkspaceTab.allCases, id: \.self) { tab in
                        let active = model.desktopWorkspaceTab == tab
                        Button {
                            model.desktopWorkspaceTab = tab
                        } label: {
                            Text(tab.rawValue)
                                .font(.system(size: 11, weight: active ? .semibold : .regular))
                                .foregroundColor(active ? colors.onAccentContainer : colors.onSurfaceMuted)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(active ? colors.accentContainer : Color.clear)
                                .cornerRadius(4)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 34)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            // Active Workspace Content
            Group {
                switch model.desktopWorkspaceTab {
                case .reader:
                    if let tab = model.activeTab {
                        macDocumentRouter(tab: tab)
                    } else {
                        macLibraryWorkspace
                    }
                case .library:
                    macLibraryWorkspace
                case .history:
                    macHistoryWorkspace
                case .settings:
                    macSettingsWorkspace
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(colors.appBackground)
        .onDrop(of: [.fileURL], isTargeted: nil) { providers in
            for provider in providers {
                _ = provider.loadObject(ofClass: URL.self) { url, _ in
                    if let url {
                        DispatchQueue.main.async {
                            model.openURL(url)
                        }
                    }
                }
            }
            return true
        }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeOpenFile)) { _ in
            presentMacOpenPanel()
        }
    }

    @ViewBuilder
    private func macDocumentRouter(tab: OpenDocumentTab) -> some View {
        switch tab.doc.kind {
        case .pdf:
            MacPdfWorkspaceView(
                doc: tab.doc,
                initialPage: tab.initialPage,
                model: model,
                colors: colors,
                onRequestOpenFile: presentMacOpenPanel
            )
        case .word, .html, .unknown:
            MacWordViewerView(doc: tab.doc, initialPage: tab.initialPage, model: model, colors: colors)
        case .powerpoint:
            MacPowerPointViewerView(doc: tab.doc, initialSlide: tab.initialPage, model: model, colors: colors)
        case .excel:
            MacSpreadsheetViewerView(doc: tab.doc, model: model, colors: colors)
        case .image:
            MacImageViewerView(doc: tab.doc, model: model, colors: colors)
        }
    }

    // MARK: - Stitch Desktop Document Library (`document_library/code.html`)

    private enum LibraryRailCategory: Hashable {
        case recent, pinned, local, folder(URL)
    }

    private var filteredLibraryEntries: [LibraryEntry] {
        let base: [LibraryEntry]
        switch libraryCategory {
        case .recent:
            let histKeys = Set(model.history.map(\.documentKey))
            let histRows = model.history.map { LibraryEntry.history($0) }
            let devRows = model.deviceDocuments.filter { !$0.isDirectory && !histKeys.contains($0.id) }.map { LibraryEntry.device($0) }
            base = histRows + devRows
        case .pinned:
            base = model.history.filter(\.pinned).map { LibraryEntry.history($0) }
        case .local:
            base = model.deviceDocuments.filter { !$0.isDirectory }.map { LibraryEntry.device($0) }
        case .folder(let dir):
            base = AppleFileScanner.listDirectory(dir).filter { !$0.isDirectory }.map { LibraryEntry.device($0) }
        }
        let q = libraryFilterText.trimmingCharacters(in: .whitespacesAndNewlines)
        return q.isEmpty ? base : base.filter { $0.name.localizedCaseInsensitiveContains(q) }
    }

    private var macLibraryWorkspace: some View {
        VStack(spacing: 0) {
            // Library Toolbar (40pt)
            HStack(spacing: 8) {
                Button(action: presentMacOpenPanel) {
                    Label("Open Document...", systemImage: "folder")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(colors.onAccent)
                        .padding(.horizontal, 10)
                        .frame(height: 28)
                        .background(colors.accent)
                        .cornerRadius(4)
                }.buttonStyle(.plain)

                Button(action: presentAddFolderPanel) {
                    Label("Add Folder", systemImage: "folder.badge.plus")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(colors.onSurface)
                        .padding(.horizontal, 10)
                        .frame(height: 28)
                        .background(colors.surface)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                }.buttonStyle(.plain)

                Spacer()

                HStack(spacing: 6) {
                    Image(systemName: "magnifyingglass").font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                    TextField("Filter documents...", text: $libraryFilterText)
                        .textFieldStyle(.plain)
                        .font(.system(size: 12))
                        .frame(width: 220)
                }
                .padding(.horizontal, 8)
                .frame(height: 28)
                .background(colors.surface)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))

                HStack(spacing: 0) {
                    Button { libraryIsGrid = true } label: {
                        Image(systemName: "square.grid.2x2")
                            .frame(width: 28, height: 28)
                            .background(libraryIsGrid ? colors.accentContainer : colors.surface)
                            .foregroundColor(libraryIsGrid ? colors.onAccentContainer : colors.onSurfaceMuted)
                    }.buttonStyle(.plain)
                    Button { libraryIsGrid = false } label: {
                        Image(systemName: "list.bullet")
                            .frame(width: 28, height: 28)
                            .background(!libraryIsGrid ? colors.accentContainer : colors.surface)
                            .foregroundColor(!libraryIsGrid ? colors.onAccentContainer : colors.onSurfaceMuted)
                    }.buttonStyle(.plain)
                }
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                .cornerRadius(4)
            }
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            HStack(spacing: 0) {
                // Left Navigation Rail (224pt matching `w-56`)
                VStack(alignment: .leading, spacing: 4) {
                    railButton(.recent, title: "Recent Files", icon: "clock", badge: "\(model.history.count)")
                    railButton(.pinned, title: "Pinned", icon: "pin", badge: "\(model.history.filter(\.pinned).count)")
                    railButton(.local, title: "Local Documents", icon: "folder", badge: nil)
                    ForEach(addedFolders, id: \.path) { folder in
                        railButton(.folder(folder), title: folder.lastPathComponent, icon: "folder.fill", badge: nil)
                    }
                    Spacer()
                }
                .padding(8)
                .frame(width: 224)
                .background(colors.surface)
                Rectangle().fill(colors.border).frame(width: 1)

                // Library Grid / List Canvas
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        HStack {
                            Text("Documents")
                                .font(.system(size: 20, weight: .semibold))
                                .foregroundColor(colors.onSurface)
                            Spacer()
                            Text("\(filteredLibraryEntries.count) items · Drag & drop any file here")
                                .font(.system(size: 12))
                                .foregroundColor(colors.onSurfaceMuted)
                        }
                        Rectangle().fill(colors.border).frame(height: 1)

                        if filteredLibraryEntries.isEmpty {
                            VStack(spacing: 8) {
                                Text("No documents loaded yet")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(colors.onSurface)
                                Text("Click Open Document..., Add Folder, or drop a PDF, Word, PowerPoint, Excel, or image file.")
                                    .font(.system(size: 12))
                                    .foregroundColor(colors.onSurfaceMuted)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(32)
                            .background(colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                        } else if libraryIsGrid {
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 220), spacing: 16)], spacing: 16) {
                                ForEach(filteredLibraryEntries) { entry in
                                    Button {
                                        switch entry {
                                        case .history(let r): model.openHistoryEntry(r)
                                        case .device(let d): model.openURL(d.url)
                                        }
                                    } label: {
                                        VStack(alignment: .leading, spacing: 10) {
                                            ZStack {
                                                colors.canvasBackground
                                                FormatBadgeView(kind: entry.kind, colors: colors, size: 52)
                                            }
                                            .frame(height: 124)
                                            .overlay(RoundedRectangle(cornerRadius: 2).stroke(colors.border, lineWidth: 1))

                                            VStack(alignment: .leading, spacing: 4) {
                                                Text(entry.name)
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundColor(colors.onSurface)
                                                    .lineLimit(1)
                                                HStack {
                                                    Text(FormatHelpers.formatRelativeDate(entry.timestamp))
                                                    Spacer()
                                                    Text(FormatHelpers.formatSize(entry.sizeBytes))
                                                }
                                                .font(.system(size: 11))
                                                .foregroundColor(colors.onSurfaceMuted)
                                            }
                                        }
                                        .padding(12)
                                        .background(colors.surface)
                                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        } else {
                            VStack(spacing: 0) {
                                ForEach(filteredLibraryEntries) { entry in
                                    Button {
                                        switch entry {
                                        case .history(let r): model.openHistoryEntry(r)
                                        case .device(let d): model.openURL(d.url)
                                        }
                                    } label: {
                                        HStack(spacing: 12) {
                                            FormatBadgeView(kind: entry.kind, colors: colors, size: 32)
                                            Text(entry.name).font(.system(size: 13, weight: .semibold)).foregroundColor(colors.onSurface)
                                            Spacer()
                                            Text(FormatHelpers.formatSize(entry.sizeBytes)).font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                                            Text(FormatHelpers.formatRelativeDate(entry.timestamp)).font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted).frame(width: 130, alignment: .trailing)
                                        }
                                        .padding(.horizontal, 12).padding(.vertical, 8)
                                    }
                                    .buttonStyle(.plain)
                                    Rectangle().fill(colors.border).frame(height: 1)
                                }
                            }
                            .background(colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                        }
                    }
                    .padding(24)
                }
                .background(colors.appBackground)
            }
        }
    }

    private func railButton(_ cat: LibraryRailCategory, title: String, icon: String, badge: String?) -> some View {
        let active = libraryCategory == cat
        return Button { libraryCategory = cat } label: {
            HStack {
                Label(title, systemImage: icon)
                    .font(.system(size: 12, weight: active ? .bold : .regular))
                Spacer()
                if let badge {
                    Text(badge).font(.system(size: 11, design: .monospaced))
                }
            }
            .foregroundColor(active ? colors.onAccentContainer : colors.onSurface)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(active ? colors.accentContainer : Color.clear)
            .cornerRadius(4)
        }
        .buttonStyle(.plain)
    }

    // MARK: - macOS SQLite History Workspace

    private var macHistoryWorkspace: some View {
        let q = historySearch.trimmingCharacters(in: .whitespacesAndNewlines)
        let filtered = q.isEmpty ? model.history : model.history.filter {
            $0.displayName.localizedCaseInsensitiveContains(q) || $0.filePath.localizedCaseInsensitiveContains(q)
        }
        let sorted: [HistoryRecord] = {
            switch historySort {
            case .lastOpened: return filtered.sorted { $0.lastOpenedTimestamp > $1.lastOpenedTimestamp }
            case .nameAsc: return filtered.sorted { $0.displayName.localizedCompare($1.displayName) == .orderedAscending }
            case .sizeDesc: return filtered.sorted { $0.sizeBytes > $1.sizeBytes }
            case .type: return filtered.sorted { $0.kind.shortLabel < $1.kind.shortLabel }
            }
        }()

        return VStack(spacing: 0) {
            HStack(spacing: 10) {
                Text("Document History")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(colors.onSurface)
                Spacer()
                TextField("Search history...", text: $historySearch)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 240)
                Picker("Sort", selection: $historySort) {
                    ForEach(SortOrder.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
                .frame(width: 150)
                Button("Clear History") { confirmClearHistory = true }
                    .foregroundColor(colors.error)
                    .disabled(model.history.isEmpty)
            }
            .padding(.horizontal, 16)
            .frame(height: 44)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            List {
                ForEach(sorted) { rec in
                    HStack(spacing: 12) {
                        FormatBadgeView(kind: rec.kind, colors: colors, size: 34)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(rec.displayName).font(.system(size: 13, weight: .semibold)).foregroundColor(colors.onSurface)
                            Text("\(rec.filePath) · \(FormatHelpers.formatRelativeDate(rec.lastOpenedTimestamp)) · Page/Slide \(rec.lastPageOrSlide)/\(rec.totalPagesOrSlides) · Opened \(rec.openCount)x")
                                .font(.system(size: 11))
                                .foregroundColor(colors.onSurfaceMuted)
                                .lineLimit(1)
                        }
                        Spacer()
                        Button("Open") { model.openHistoryEntry(rec) }
                        Button { model.removeHistory(rec.documentKey) } label: {
                            Image(systemName: "xmark").foregroundColor(colors.onSurfaceMuted)
                        }.buttonStyle(.plain)
                    }
                    .padding(.vertical, 4)
                }
            }
        }
        .alert("Clear all document history?", isPresented: $confirmClearHistory) {
            Button("Clear History", role: .destructive) { model.clearAllHistory() }
            Button("Cancel", role: .cancel) {}
        }
    }

    // MARK: - Stitch Desktop Settings Workspace (`settings/code.html`)

    private enum MacSettingsSection: String, CaseIterable {
        case general = "General"
        case appearance = "Appearance"
        case reading = "Reading"
        case shortcuts = "Shortcuts"
        case performance = "Performance"

        var symbol: String {
            switch self {
            case .general: return "slider.horizontal.3"
            case .appearance: return "paintpalette"
            case .reading: return "book"
            case .shortcuts: return "keyboard"
            case .performance: return "speedometer"
            }
        }
    }

    private var macSettingsWorkspace: some View {
        HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(MacSettingsSection.allCases, id: \.self) { sec in
                    let active = settingsSection == sec
                    Button { settingsSection = sec } label: {
                        Label(sec.rawValue, systemImage: sec.symbol)
                            .font(.system(size: 12, weight: active ? .bold : .regular))
                            .foregroundColor(active ? colors.onAccentContainer : colors.onSurface)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 10).padding(.vertical, 7)
                            .background(active ? colors.accentContainer : Color.clear)
                            .cornerRadius(4)
                    }.buttonStyle(.plain)
                }
                Spacer()
            }
            .padding(8)
            .frame(width: 224)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(width: 1)

            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    Text(settingsSection.rawValue)
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundColor(colors.onSurface)
                    Rectangle().fill(colors.border).frame(height: 1)

                    VStack(alignment: .leading, spacing: 14) {
                        switch settingsSection {
                        case .general:
                            Toggle("Restore previous session on launch", isOn: $model.settingsStore.settings.restorePreviousSession)
                            Toggle("Confirm before closing unsaved annotations", isOn: $model.settingsStore.settings.confirmBeforeClosingUnsaved)
                            HStack {
                                Text("Default author name")
                                Spacer()
                                TextField("Author", text: $model.settingsStore.settings.defaultAuthorName)
                                    .textFieldStyle(.roundedBorder)
                                    .frame(width: 200)
                            }
                        case .appearance:
                            Picker("Theme", selection: $model.settingsStore.settings.themeMode) {
                                ForEach(ThemeMode.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                            }
                            .pickerStyle(.segmented)
                        case .reading:
                            Picker("Default PDF layout", selection: $model.settingsStore.settings.defaultPdfLayout) {
                                ForEach(PdfLayoutMode.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                            }
                            Picker("Default zoom", selection: $model.settingsStore.settings.defaultZoomMode) {
                                ForEach(DefaultZoomMode.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                            }
                            Toggle("Remember last viewed page", isOn: $model.settingsStore.settings.rememberLastPage)
                        case .shortcuts:
                            Text("⌘O — Open Document\n⌘S / ⇧⌘S — Save / Save As PDF\n⌘P — Print\n⌘F — Search Document\n⌘+ / ⌘- / ⌘0 — Zoom Controls\n⌃⌘L — Toggle Left Sidebar\n⌃⌘I — Toggle Properties Inspector")
                                .font(.system(size: 12, design: .monospaced))
                                .foregroundColor(colors.onSurfaceMuted)
                        case .performance:
                            Toggle("Auto-run Apple Vision OCR on scanned PDFs", isOn: $model.settingsStore.settings.autoRunOcrOnScannedPdf)
                            Toggle("Track recent documents in SQLite", isOn: $model.settingsStore.settings.trackRecentDocuments)
                        }
                    }
                    .padding(16)
                    .background(colors.surface)
                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                }
                .padding(24)
                .frame(maxWidth: 680, alignment: .leading)
            }
            .frame(maxWidth: .infinity)
            .background(colors.appBackground)
        }
    }

    // MARK: - Native AppKit Panels (`NSOpenPanel`)

    private func presentMacOpenPanel() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = true
        panel.canChooseDirectories = false
        panel.canChooseFiles = true
        panel.allowedContentTypes = DocumentKind.supportedExtensions.compactMap { UTType(filenameExtension: $0) }
        if panel.runModal() == .OK {
            model.openMultipleURLs(panel.urls, importCopy: false)
        }
    }

    private func presentAddFolderPanel() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = false
        panel.canChooseDirectories = true
        panel.canChooseFiles = false
        if panel.runModal() == .OK, let dir = panel.url {
            if !addedFolders.contains(dir) {
                addedFolders.append(dir)
            }
            libraryCategory = .folder(dir)
        }
    }
}
