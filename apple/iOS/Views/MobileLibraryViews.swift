import SwiftUI
import UniformTypeIdentifiers
import UIKit
import ClearOfficeCore

// MARK: - iPhone Root Shell (Matches 15 Mobile Stitch Screens)

struct iPhoneRootView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var showFilePicker = false
    @State private var filePickerImportCopy = false

    var body: some View {
        ZStack {
            if let tab = model.activeTab {
                ActiveDocumentViewerRouter(
                    tab: tab,
                    model: model,
                    colors: colors,
                    isIPadMode: false,
                    onBack: { model.closeTab(tab.id) }
                )
            } else if model.showRecentAllSheet {
                RecentDocumentsView(
                    model: model,
                    colors: colors,
                    initialFilter: model.recentInitialFilter,
                    onBack: { model.showRecentAllSheet = false }
                )
            } else {
                VStack(spacing: 0) {
                    Group {
                        switch model.mobileTab {
                        case .home:
                            HomeLibraryView(
                                model: model,
                                colors: colors,
                                onOpenPicker: { importCopy in
                                    filePickerImportCopy = importCopy
                                    showFilePicker = true
                                }
                            )
                        case .files:
                            FileBrowserView(
                                model: model,
                                colors: colors,
                                onImportPicker: {
                                    filePickerImportCopy = true
                                    showFilePicker = true
                                }
                            )
                        case .history:
                            HistoryView(model: model, colors: colors)
                        case .settings:
                            MobileSettingsView(model: model, colors: colors)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)

                    MobileStitchBottomNavBar(
                        current: model.mobileTab,
                        colors: colors,
                        onSelect: { model.mobileTab = $0 }
                    )
                }
                .background(colors.appBackground.ignoresSafeArea())
            }
        }
        .sheet(isPresented: $showFilePicker) {
            DocumentPickerRepresentable(allowMultiple: true) { urls in
                model.openMultipleURLs(urls, importCopy: filePickerImportCopy)
            }
        }
    }
}

struct ActiveDocumentViewerRouter: View {
    let tab: OpenDocumentTab
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let isIPadMode: Bool
    let onBack: () -> Void

    var body: some View {
        switch tab.doc.kind {
        case .pdf:
            PdfMobileViewerView(
                doc: tab.doc,
                initialPage: tab.initialPage,
                model: model,
                colors: colors,
                isIPadMode: isIPadMode,
                onBack: onBack
            )
        case .word:
            WordMobileViewerView(doc: tab.doc, initialPage: tab.initialPage, model: model, colors: colors, onBack: onBack)
        case .powerpoint:
            PowerPointMobileViewerView(doc: tab.doc, initialSlide: tab.initialPage, model: model, colors: colors, onBack: onBack)
        case .excel:
            SpreadsheetMobileViewerView(doc: tab.doc, model: model, colors: colors, onBack: onBack)
        case .image:
            ImageMobileViewerView(doc: tab.doc, model: model, onBack: onBack)
        case .html, .unknown:
            WordMobileViewerView(doc: tab.doc, initialPage: 1, model: model, colors: colors, onBack: onBack)
        }
    }
}

// MARK: - Bottom Navigation Bar

struct MobileStitchBottomNavBar: View {
    let current: MobileTab
    let colors: ClearOfficeColors
    let onSelect: (MobileTab) -> Void

    var body: some View {
        VStack(spacing: 0) {
            Rectangle().fill(colors.border).frame(height: 1)
            HStack(spacing: 0) {
                tabButton(.home, label: "Home", icon: "house", activeIcon: "house.fill")
                tabButton(.files, label: "Files", icon: "folder", activeIcon: "folder.fill")
                tabButton(.history, label: "History", icon: "clock.arrow.circlepath", activeIcon: "clock.arrow.circlepath")
                tabButton(.settings, label: "Settings", icon: "gearshape", activeIcon: "gearshape.fill")
            }
            .frame(height: 62)
            .background(colors.surface)
        }
    }

    private func tabButton(_ tab: MobileTab, label: String, icon: String, activeIcon: String) -> some View {
        let active = current == tab
        return Button {
            onSelect(tab)
        } label: {
            VStack(spacing: 4) {
                Image(systemName: active ? activeIcon : icon)
                    .font(.system(size: 19, weight: active ? .semibold : .regular))
                Text(label)
                    .font(.system(size: 11, weight: .medium))
            }
            .foregroundColor(active ? colors.accent : colors.onSurfaceMuted)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Screen 1 & 12: Home Document Library (Light & Dark)

struct HomeLibraryView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onOpenPicker: (Bool) -> Void

    @State private var searchOpen = false
    @State private var searchQuery = ""
    @State private var isGrid = false
    @State private var selectedRecord: HistoryRecord? = nil

    private var combinedItems: [LibraryEntry] {
        let histKeys = Set(model.history.map { $0.documentKey })
        let histPairs = Set(model.history.map { "\($0.displayName)_\($0.sizeBytes)" })
        var rows: [LibraryEntry] = model.history.map { .history($0) }
        for dev in model.deviceDocuments where !dev.isDirectory {
            let pair = "\(dev.displayName)_\(dev.sizeBytes)"
            if !histKeys.contains(dev.id) && !histPairs.contains(pair) {
                rows.append(.device(dev))
            }
        }
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        if q.isEmpty { return rows }
        return rows.filter { $0.name.localizedCaseInsensitiveContains(q) }
    }

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            VStack(spacing: 0) {
                // Top App Bar
                HStack(spacing: 12) {
                    ClearOfficeLogoMark(
                        size: 28,
                        accent: colors.accent,
                        checkColor: colors.isDark ? Color(hex: 0x202124) : .white
                    )
                    Text("ClearOfficeViewer")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(colors.onSurface)
                    Spacer()
                    Button { searchOpen.toggle() } label: {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 18))
                            .foregroundColor(colors.onSurfaceMuted)
                            .frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                    Button { isGrid.toggle() } label: {
                        Image(systemName: isGrid ? "list.bullet" : "square.grid.2x2")
                            .font(.system(size: 18))
                            .foregroundColor(colors.onSurfaceMuted)
                            .frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 16)
                .frame(height: 56)
                .background(colors.surface)
                Rectangle().fill(colors.border).frame(height: 1)

                if searchOpen {
                    MobileInlineSearchField(query: $searchQuery, placeholder: "Search documents...", colors: colors) {
                        searchQuery = ""
                        searchOpen = false
                    }
                }

                ScrollView {
                    VStack(alignment: .leading, spacing: 24) {
                        // Quick Access
                        VStack(alignment: .leading, spacing: 12) {
                            Text("Quick access")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(colors.onSurfaceMuted)
                                .padding(.horizontal, 16)

                            HStack(spacing: 8) {
                                quickAccessTile(.pdf, label: "PDF")
                                quickAccessTile(.word, label: "Word")
                                quickAccessTile(.powerpoint, label: "Slides")
                                quickAccessTile(.excel, label: "Sheets")
                                quickAccessTile(.image, label: "Image")
                            }
                            .padding(.horizontal, 16)
                        }

                        // Continue reading
                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                Text("Continue reading")
                                    .font(.system(size: 14, weight: .medium))
                                    .foregroundColor(colors.onSurfaceMuted)
                                Spacer()
                                Button("Resume") {
                                    if let first = model.history.first {
                                        model.openHistoryEntry(first)
                                    }
                                }
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(colors.accent)
                                .disabled(model.history.isEmpty)
                            }
                            .padding(.horizontal, 16)

                            let topTwo = Array(model.history.prefix(2))
                            if topTwo.isEmpty {
                                Button {
                                    onOpenPicker(false)
                                } label: {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text("No documents opened yet")
                                            .font(.system(size: 14, weight: .medium))
                                            .foregroundColor(colors.onSurface)
                                        Text("Tap + Open file or import documents from Files to resume reading here.")
                                            .font(.system(size: 12))
                                            .foregroundColor(colors.onSurfaceMuted)
                                    }
                                    .padding(14)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(colors.surface)
                                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
                                    .cornerRadius(8)
                                }
                                .buttonStyle(.plain)
                                .padding(.horizontal, 16)
                            } else {
                                HStack(spacing: 12) {
                                    ForEach(topTwo) { rec in
                                        ContinueReadingTile(record: rec, colors: colors) {
                                            model.openHistoryEntry(rec)
                                        }
                                    }
                                    if topTwo.count == 1 { Spacer().frame(maxWidth: .infinity) }
                                }
                                .padding(.horizontal, 16)
                            }
                        }

                        // Recent Documents
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text("Recent documents")
                                    .font(.system(size: 14, weight: .medium))
                                    .foregroundColor(colors.onSurfaceMuted)
                                Spacer()
                                Button("View all") {
                                    model.recentInitialFilter = nil
                                    model.showRecentAllSheet = true
                                }
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(colors.accent)
                            }
                            .padding(.horizontal, 16)

                            let rows = Array(combinedItems.prefix(6))
                            if rows.isEmpty {
                                Text("No recent documents available on device yet.")
                                    .font(.system(size: 13))
                                    .foregroundColor(colors.onSurfaceMuted)
                                    .padding(16)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(colors.surface)
                                    .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                            } else if isGrid {
                                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                                    ForEach(rows) { entry in
                                        MobileDocGridCard(entry: entry, colors: colors) {
                                            openEntry(entry)
                                        }
                                    }
                                }
                                .padding(.horizontal, 16)
                            } else {
                                VStack(spacing: 0) {
                                    Rectangle().fill(colors.border).frame(height: 1)
                                    ForEach(Array(rows.enumerated()), id: \.element.id) { idx, entry in
                                        MobileDocRow(entry: entry, colors: colors) {
                                            openEntry(entry)
                                        } onMore: {
                                            if case .history(let r) = entry { selectedRecord = r }
                                        }
                                        if idx < rows.count - 1 {
                                            Rectangle().fill(colors.border).frame(height: 1)
                                        }
                                    }
                                    Rectangle().fill(colors.border).frame(height: 1)
                                }
                                .background(colors.surface)
                            }
                        }

                        // Storage & Providers
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Storage & providers")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(colors.onSurfaceMuted)

                            VStack(spacing: 0) {
                                Button {
                                    model.mobileTab = .files
                                } label: {
                                    HStack(spacing: 12) {
                                        Image(systemName: "iphone")
                                            .foregroundColor(colors.accent)
                                        Text("Browse device storage")
                                            .font(.system(size: 14))
                                            .foregroundColor(colors.onSurface)
                                        Spacer()
                                        Image(systemName: "chevron.right")
                                            .font(.system(size: 13))
                                            .foregroundColor(colors.onSurfaceMuted)
                                    }
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 14)
                                }
                                .buttonStyle(.plain)

                                Rectangle().fill(colors.border).frame(height: 1)

                                Button {
                                    onOpenPicker(true)
                                } label: {
                                    HStack(spacing: 12) {
                                        Image(systemName: "tray.and.arrow.down")
                                            .foregroundColor(colors.accent)
                                        Text("Import from Files / iCloud Drive")
                                            .font(.system(size: 14))
                                            .foregroundColor(colors.onSurface)
                                        Spacer()
                                        Image(systemName: "chevron.right")
                                            .font(.system(size: 13))
                                            .foregroundColor(colors.onSurfaceMuted)
                                    }
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 14)
                                }
                                .buttonStyle(.plain)
                            }
                            .background(colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
                            .cornerRadius(8)
                        }
                        .padding(.horizontal, 16)
                    }
                    .padding(.top, 16)
                    .padding(.bottom, 88)
                }
            }

            // Restrained Stitch Open File FAB
            Button {
                onOpenPicker(false)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "plus")
                        .font(.system(size: 16, weight: .semibold))
                    Text("Open file")
                        .font(.system(size: 14, weight: .medium))
                }
                .foregroundColor(colors.onAccent)
                .padding(.horizontal, 16)
                .frame(height: 48)
                .background(colors.accent)
                .cornerRadius(16)
                .shadow(color: .black.opacity(0.18), radius: 6, y: 3)
            }
            .padding(.trailing, 16)
            .padding(.bottom, 16)
        }
        .background(colors.appBackground)
        .confirmationDialog(
            selectedRecord?.displayName ?? "Document",
            isPresented: Binding(get: { selectedRecord != nil }, set: { if !$0 { selectedRecord = nil } }),
            titleVisibility: .visible
        ) {
            if let rec = selectedRecord {
                Button("Open document") { model.openHistoryEntry(rec) }
                Button(rec.pinned ? "Unpin from Continue reading" : "Pin to Continue reading") {
                    model.togglePin(rec.documentKey)
                }
                Button("Remove from history", role: .destructive) {
                    model.removeHistory(rec.documentKey)
                }
                Button("Cancel", role: .cancel) {}
            }
        }
    }

    private func quickAccessTile(_ kind: DocumentKind, label: String) -> some View {
        Button {
            model.recentInitialFilter = kind
            model.showRecentAllSheet = true
        } label: {
            VStack(spacing: 6) {
                FormatBadgeView(kind: kind, colors: colors, size: 36)
                Text(label)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(colors.onSurface)
            }
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity)
            .background(colors.surface)
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
            .cornerRadius(8)
        }
        .buttonStyle(.plain)
    }

    private func openEntry(_ entry: LibraryEntry) {
        switch entry {
        case .history(let rec): model.openHistoryEntry(rec)
        case .device(let item): model.openURL(item.url)
        }
    }
}

private struct ContinueReadingTile: View {
    let record: HistoryRecord
    let colors: ClearOfficeColors
    let onTap: () -> Void

    var body: some View {
        let pair = colors.badgeColors(for: record.kind)
        let posText: String = {
            switch record.kind {
            case .powerpoint: return "s. \(record.lastPageOrSlide)/\(record.totalPagesOrSlides)"
            case .pdf, .word: return "p. \(record.lastPageOrSlide)/\(record.totalPagesOrSlides)"
            default: return record.extraSummary.isEmpty ? record.kind.shortLabel : record.extraSummary
            }
        }()

        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(record.fileExtension.isEmpty ? record.kind.shortLabel : record.fileExtension.uppercased())
                        .font(.system(size: 11, weight: .medium))
                        .foregroundColor(pair.fg)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(pair.bg)
                        .cornerRadius(4)
                    Spacer()
                    Text(posText)
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.onSurfaceMuted)
                }
                Text(record.displayName)
                    .font(.system(size: 14, weight: .medium))
                    .foregroundColor(colors.onSurface)
                    .lineLimit(1)
                Text(FormatHelpers.formatRelativeDate(record.lastOpenedTimestamp))
                    .font(.system(size: 12))
                    .foregroundColor(colors.onSurfaceMuted)
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(colors.surface)
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
            .cornerRadius(8)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Screen 2: Recent Documents

struct RecentDocumentsView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let initialFilter: DocumentKind?
    let onBack: () -> Void

    @State private var selectedFilter: DocumentKind? = nil
    @State private var sortOrder: SortOrder = .lastOpened
    @State private var searchOpen = false
    @State private var searchQuery = ""
    @State private var isGrid = false

    private let filters: [(DocumentKind?, String)] = [
        (nil, "All"), (.pdf, "PDF"), (.word, "Word"), (.powerpoint, "PowerPoint"), (.excel, "Excel"), (.image, "Images")
    ]

    init(model: ClearOfficeWorkspaceModel, colors: ClearOfficeColors, initialFilter: DocumentKind?, onBack: @escaping () -> Void) {
        self.model = model
        self.colors = colors
        self.initialFilter = initialFilter
        self.onBack = onBack
        _selectedFilter = State(initialValue: initialFilter)
    }

    private var entries: [LibraryEntry] {
        let histKeys = Set(model.history.map { $0.documentKey })
        let histPairs = Set(model.history.map { "\($0.displayName)_\($0.sizeBytes)" })
        var all: [LibraryEntry] = model.history.map { .history($0) }
        for dev in model.deviceDocuments where !dev.isDirectory {
            let pair = "\(dev.displayName)_\(dev.sizeBytes)"
            if !histKeys.contains(dev.id) && !histPairs.contains(pair) {
                all.append(.device(dev))
            }
        }
        let byKind = selectedFilter == nil ? all : all.filter { $0.kind == selectedFilter }
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let byQuery = q.isEmpty ? byKind : byKind.filter { $0.name.localizedCaseInsensitiveContains(q) }
        switch sortOrder {
        case .lastOpened: return byQuery.sorted { $0.timestamp > $1.timestamp }
        case .nameAsc: return byQuery.sorted { $0.name.localizedCompare($1.name) == .orderedAscending }
        case .sizeDesc: return byQuery.sorted { $0.sizeBytes > $1.sizeBytes }
        case .type: return byQuery.sorted { $0.kind.shortLabel < $1.kind.shortLabel }
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left")
                        .font(.system(size: 18))
                        .foregroundColor(colors.onSurface)
                        .frame(width: 40, height: 40)
                }
                .buttonStyle(.plain)
                Text("Recent documents")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(colors.onSurface)
                Spacer()
                Button { searchOpen.toggle() } label: {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
                Menu {
                    ForEach(SortOrder.allCases, id: \.self) { ord in
                        Button(ord.rawValue) { sortOrder = ord }
                    }
                } label: {
                    Image(systemName: "arrow.up.arrow.down").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }
                Button { isGrid.toggle() } label: {
                    Image(systemName: isGrid ? "list.bullet" : "square.grid.2x2").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if searchOpen {
                MobileInlineSearchField(query: $searchQuery, placeholder: "Search recent documents...", colors: colors) {
                    searchQuery = ""
                    searchOpen = false
                }
            }

            // Filter Chips
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(filters, id: \.1) { kind, label in
                        let sel = kind == selectedFilter
                        Button {
                            selectedFilter = kind
                        } label: {
                            Text(label)
                                .font(.system(size: 11, weight: .medium))
                                .foregroundColor(sel ? colors.onAccentContainer : colors.onSurfaceMuted)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(sel ? colors.accentContainer : colors.surface)
                                .overlay(Capsule().stroke(sel ? colors.accent : colors.border, lineWidth: 1))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    Text("\(entries.count) documents · Sorted by \(sortOrder.rawValue)")
                        .font(.system(size: 12))
                        .foregroundColor(colors.onSurfaceMuted)
                        .padding(.horizontal, 16)
                        .padding(.top, 10)

                    if isGrid {
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                            ForEach(entries) { entry in
                                MobileDocGridCard(entry: entry, colors: colors) { openEntry(entry) }
                            }
                        }
                        .padding(.horizontal, 16)
                    } else {
                        VStack(spacing: 0) {
                            Rectangle().fill(colors.border).frame(height: 1)
                            ForEach(entries) { entry in
                                MobileDocRow(entry: entry, colors: colors, onTap: { openEntry(entry) }, onMore: {})
                                Rectangle().fill(colors.border).frame(height: 1)
                            }
                        }
                        .background(colors.surface)
                    }
                }
                .padding(.bottom, 24)
            }
        }
        .background(colors.appBackground)
    }

    private func openEntry(_ entry: LibraryEntry) {
        switch entry {
        case .history(let rec): model.openHistoryEntry(rec)
        case .device(let item): model.openURL(item.url)
        }
    }
}

// MARK: - Screen 3: File Browser

struct FileBrowserView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onImportPicker: () -> Void

    @State private var selectedFilter: DocumentKind? = nil
    @State private var sortOrder: SortOrder = .nameAsc
    @State private var searchOpen = false
    @State private var searchQuery = ""

    private let filters: [(DocumentKind?, String)] = [
        (nil, "All"), (.pdf, "PDF"), (.word, "DOCX"), (.powerpoint, "PPTX"), (.excel, "XLSX"), (.image, "Images")
    ]

    private var displayed: [DeviceFileItem] {
        let base = model.currentBrowserDirectory == nil ? (model.browserFiles.isEmpty ? model.deviceDocuments : model.browserFiles) : model.browserFiles
        let filtered = base.filter { item in
            let matchKind = item.isDirectory || selectedFilter == nil || item.kind == selectedFilter
            let matchQ = searchQuery.isEmpty || item.displayName.localizedCaseInsensitiveContains(searchQuery)
            return matchKind && matchQ
        }
        return filtered
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                if let cur = model.currentBrowserDirectory {
                    Button {
                        model.browseDirectory(nil)
                    } label: {
                        Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                    Text(cur.lastPathComponent)
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(colors.onSurface)
                } else {
                    Text("Files")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(colors.onSurface)
                }
                Spacer()
                Button { searchOpen.toggle() } label: {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
                Button(action: onImportPicker) {
                    Image(systemName: "folder.badge.plus").foregroundColor(colors.accent).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
            }
            .padding(.horizontal, 16)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if searchOpen {
                MobileInlineSearchField(query: $searchQuery, placeholder: "Search files...", colors: colors) {
                    searchQuery = ""
                    searchOpen = false
                }
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(filters, id: \.1) { kind, label in
                        let sel = kind == selectedFilter
                        Button { selectedFilter = kind } label: {
                            Text(label)
                                .font(.system(size: 11, weight: .medium))
                                .foregroundColor(sel ? colors.onAccentContainer : colors.onSurfaceMuted)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(sel ? colors.accentContainer : colors.surface)
                                .overlay(Capsule().stroke(sel ? colors.accent : colors.border, lineWidth: 1))
                                .clipShape(Capsule())
                        }.buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    if model.currentBrowserDirectory == nil {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Locations")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(colors.onSurfaceMuted)
                                .padding(.horizontal, 16)

                            VStack(spacing: 0) {
                                Rectangle().fill(colors.border).frame(height: 1)
                                ForEach(model.storageLocations) { loc in
                                    Button {
                                        if let url = loc.directoryURL { model.browseDirectory(url) }
                                    } label: {
                                        HStack(spacing: 12) {
                                            Image(systemName: loc.symbolName)
                                                .font(.system(size: 18))
                                                .foregroundColor(colors.accent)
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(loc.title).font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurface)
                                                Text(loc.subtitle).font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                                            }
                                            Spacer()
                                            Image(systemName: "chevron.right").font(.system(size: 13)).foregroundColor(colors.onSurfaceMuted)
                                        }
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 12)
                                    }
                                    .buttonStyle(.plain)
                                    Rectangle().fill(colors.border).frame(height: 1)
                                }
                            }
                            .background(colors.surface)
                        }
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(model.currentBrowserDirectory?.lastPathComponent ?? "Local documents")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(colors.onSurfaceMuted)
                            Spacer()
                            Button("Import from Files") { onImportPicker() }
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(colors.accent)
                        }
                        .padding(.horizontal, 16)

                        if displayed.isEmpty {
                            Text("No documents in this folder yet. Tap the folder+ icon or Import from Files.")
                                .font(.system(size: 13))
                                .foregroundColor(colors.onSurfaceMuted)
                                .padding(16)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(colors.surface)
                        } else {
                            VStack(spacing: 0) {
                                Rectangle().fill(colors.border).frame(height: 1)
                                ForEach(displayed) { item in
                                    Button {
                                        if item.isDirectory { model.browseDirectory(item.url) }
                                        else { model.openURL(item.url) }
                                    } label: {
                                        HStack(spacing: 12) {
                                            if item.isDirectory {
                                                ZStack {
                                                    RoundedRectangle(cornerRadius: 8).fill(colors.accentContainer)
                                                    Image(systemName: "folder").foregroundColor(colors.accent)
                                                }.frame(width: 40, height: 40)
                                            } else {
                                                FormatBadgeView(kind: item.kind, colors: colors, size: 40)
                                            }
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(item.displayName).font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurface).lineLimit(1)
                                                Text(item.isDirectory ? "Folder" : "\(FormatHelpers.formatSize(item.sizeBytes)) · \(FormatHelpers.formatRelativeDate(item.lastModified.timeIntervalSince1970))")
                                                    .font(.system(size: 12))
                                                    .foregroundColor(colors.onSurfaceMuted)
                                            }
                                            Spacer()
                                        }
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 12)
                                    }
                                    .buttonStyle(.plain)
                                    Rectangle().fill(colors.border).frame(height: 1)
                                }
                            }
                            .background(colors.surface)
                        }
                    }
                }
                .padding(.vertical, 16)
            }
        }
        .background(colors.appBackground)
    }
}

// MARK: - Screen 4: History (SQLite Persisted)

struct HistoryView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var searchOpen = false
    @State private var searchQuery = ""
    @State private var sortOrder: SortOrder = .lastOpened
    @State private var showClearConfirm = false

    private var groupedSections: [(String, [HistoryRecord])] {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let filtered = q.isEmpty ? model.history : model.history.filter {
            $0.displayName.localizedCaseInsensitiveContains(q) || $0.kind.shortLabel.localizedCaseInsensitiveContains(q)
        }
        let sorted: [HistoryRecord]
        switch sortOrder {
        case .lastOpened: sorted = filtered.sorted { $0.lastOpenedTimestamp > $1.lastOpenedTimestamp }
        case .nameAsc: sorted = filtered.sorted { $0.displayName.localizedCompare($1.displayName) == .orderedAscending }
        case .sizeDesc: sorted = filtered.sorted { $0.sizeBytes > $1.sizeBytes }
        case .type: sorted = filtered.sorted { $0.kind.shortLabel < $1.kind.shortLabel }
        }
        if sortOrder != .lastOpened {
            return sorted.isEmpty ? [] : [("All history (\(sorted.count))", sorted)]
        }
        let groups = Dictionary(grouping: sorted) { FormatHelpers.historyGroupTitle($0.lastOpenedTimestamp) }
        return ["Today", "Yesterday", "Previous 7 days", "Earlier"].compactMap { key in
            groups[key].map { (key, $0) }
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text("History")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(colors.onSurface)
                Spacer()
                Button { searchOpen.toggle() } label: {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
                Menu {
                    ForEach(SortOrder.allCases, id: \.self) { ord in
                        Button(ord.rawValue) { sortOrder = ord }
                    }
                } label: {
                    Image(systemName: "arrow.up.arrow.down").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }
                Button("Clear all") { showClearConfirm = true }
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(model.history.isEmpty ? colors.onSurfaceMuted : colors.error)
                    .disabled(model.history.isEmpty)
            }
            .padding(.horizontal, 16)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if searchOpen {
                MobileInlineSearchField(query: $searchQuery, placeholder: "Search history...", colors: colors) {
                    searchQuery = ""
                    searchOpen = false
                }
            }

            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    if groupedSections.isEmpty {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("No document history yet")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(colors.onSurface)
                            Text("Opened PDFs, Word docs, presentations, spreadsheets, and images appear here offline.")
                                .font(.system(size: 12))
                                .foregroundColor(colors.onSurfaceMuted)
                        }
                        .padding(16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(colors.surface)
                        .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
                        .padding(.horizontal, 16)
                    } else {
                        ForEach(groupedSections, id: \.0) { sectionTitle, items in
                            VStack(alignment: .leading, spacing: 8) {
                                Text(sectionTitle)
                                    .font(.system(size: 14, weight: .medium))
                                    .foregroundColor(colors.onSurfaceMuted)
                                    .padding(.horizontal, 16)

                                VStack(spacing: 0) {
                                    Rectangle().fill(colors.border).frame(height: 1)
                                    ForEach(items) { rec in
                                        HStack(spacing: 12) {
                                            Button {
                                                model.openHistoryEntry(rec)
                                            } label: {
                                                HStack(spacing: 12) {
                                                    FormatBadgeView(kind: rec.kind, colors: colors, size: 40)
                                                    VStack(alignment: .leading, spacing: 2) {
                                                        Text(rec.displayName)
                                                            .font(.system(size: 14, weight: .medium))
                                                            .foregroundColor(colors.onSurface)
                                                            .lineLimit(1)
                                                        Text(historySubtitle(rec))
                                                            .font(.system(size: 12))
                                                            .foregroundColor(colors.onSurfaceMuted)
                                                            .lineLimit(1)
                                                    }
                                                    Spacer()
                                                }
                                            }
                                            .buttonStyle(.plain)

                                            Button {
                                                model.removeHistory(rec.documentKey)
                                            } label: {
                                                Image(systemName: "xmark")
                                                    .font(.system(size: 14))
                                                    .foregroundColor(colors.onSurfaceMuted)
                                                    .frame(width: 32, height: 32)
                                            }
                                            .buttonStyle(.plain)
                                        }
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 12)
                                        Rectangle().fill(colors.border).frame(height: 1)
                                    }
                                }
                                .background(colors.surface)
                            }
                        }
                    }
                }
                .padding(.vertical, 16)
            }
        }
        .background(colors.appBackground)
        .alert("Clear all history?", isPresented: $showClearConfirm) {
            Button("Clear all", role: .destructive) { model.clearAllHistory() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This removes all \(model.history.count) history records. Original files are not modified.")
        }
    }

    private func historySubtitle(_ rec: HistoryRecord) -> String {
        let timeStr = FormatHelpers.formatRelativeDate(rec.lastOpenedTimestamp)
        let pos: String
        switch rec.kind {
        case .powerpoint: pos = "Slide \(rec.lastPageOrSlide) of \(rec.totalPagesOrSlides)"
        case .pdf, .word: pos = "Page \(rec.lastPageOrSlide) of \(rec.totalPagesOrSlides)"
        case .excel, .image: pos = rec.extraSummary.isEmpty ? FormatHelpers.formatSize(rec.sizeBytes) : rec.extraSummary
        default: pos = FormatHelpers.formatSize(rec.sizeBytes)
        }
        let countStr = rec.openCount == 1 ? "Opened 1 time" : "Opened \(rec.openCount) times"
        return "\(timeStr) · \(pos) · \(countStr)"
    }
}

// MARK: - Screen 9: Mobile Settings

struct MobileSettingsView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text("Settings")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(colors.onSurface)
                Spacer()
            }
            .padding(.horizontal, 16)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    // Appearance
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Appearance")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(colors.accent)
                            .padding(.horizontal, 16)

                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                Text("Theme").font(.system(size: 14)).foregroundColor(colors.onSurface)
                                Spacer()
                                Text("Matches desktop identity").font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                            }
                            HStack(spacing: 8) {
                                themeButton(.light, icon: "sun.max")
                                themeButton(.dark, icon: "moon")
                                themeButton(.system, icon: "circle.lefthalf.filled")
                            }
                        }
                        .padding(16)
                        .background(colors.surface)
                        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                    }

                    // Reading
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Reading")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(colors.accent)
                            .padding(.horizontal, 16)

                        VStack(spacing: 0) {
                            Rectangle().fill(colors.border).frame(height: 1)
                            Picker("Default zoom", selection: $model.settingsStore.settings.defaultZoomMode) {
                                ForEach(DefaultZoomMode.allCases, id: \.self) { z in
                                    Text(z.rawValue).tag(z)
                                }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 10)
                            Rectangle().fill(colors.border).frame(height: 1)

                            Picker("Default PDF layout", selection: $model.settingsStore.settings.defaultPdfLayout) {
                                ForEach(PdfLayoutMode.allCases, id: \.self) { l in
                                    Text(l.rawValue).tag(l)
                                }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 10)
                            Rectangle().fill(colors.border).frame(height: 1)

                            Toggle(isOn: $model.settingsStore.settings.rememberLastPage) {
                                VStack(alignment: .leading) {
                                    Text("Remember last page").font(.system(size: 14)).foregroundColor(colors.onSurface)
                                    Text("Reopen documents at last viewed position").font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                                }
                            }
                            .tint(colors.accent)
                            .padding(.horizontal, 16).padding(.vertical, 12)
                            Rectangle().fill(colors.border).frame(height: 1)
                        }
                        .background(colors.surface)
                    }

                    // Documents
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Documents")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(colors.accent)
                            .padding(.horizontal, 16)

                        VStack(spacing: 0) {
                            Rectangle().fill(colors.border).frame(height: 1)
                            Picker("Default save behavior", selection: $model.settingsStore.settings.saveBehavior) {
                                ForEach(SaveBehaviorMode.allCases, id: \.self) { s in
                                    Text(s.rawValue).tag(s)
                                }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 10)
                            Rectangle().fill(colors.border).frame(height: 1)

                            Toggle(isOn: $model.settingsStore.settings.trackRecentDocuments) {
                                VStack(alignment: .leading) {
                                    Text("Track recent documents").font(.system(size: 14)).foregroundColor(colors.onSurface)
                                    Text("Persist history offline in SQLite").font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted)
                                }
                            }
                            .tint(colors.accent)
                            .padding(.horizontal, 16).padding(.vertical, 12)
                            Rectangle().fill(colors.border).frame(height: 1)
                        }
                        .background(colors.surface)
                    }

                    // About
                    VStack(alignment: .leading, spacing: 8) {
                        Text("About")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(colors.accent)
                            .padding(.horizontal, 16)

                        HStack {
                            Text("App version").font(.system(size: 14)).foregroundColor(colors.onSurface)
                            Spacer()
                            Text("2.0.0").font(.system(size: 12, weight: .medium, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                        }
                        .padding(16)
                        .background(colors.surface)
                        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                    }
                }
                .padding(.vertical, 16)
            }
        }
        .background(colors.appBackground)
    }

    private func themeButton(_ mode: ThemeMode, icon: String) -> some View {
        let active = model.settingsStore.settings.themeMode == mode
        return Button {
            model.settingsStore.settings.themeMode = mode
        } label: {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 13))
                Text(mode.rawValue).font(.system(size: 11, weight: .medium))
            }
            .foregroundColor(active ? colors.onAccentContainer : colors.onSurfaceMuted)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 9)
            .background(active ? colors.accentContainer : colors.surface)
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(active ? colors.accent : colors.border, lineWidth: 1))
            .cornerRadius(8)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Shared Helpers & Pickers

enum LibraryEntry: Identifiable {
    case history(HistoryRecord)
    case device(DeviceFileItem)

    var id: String {
        switch self {
        case .history(let r): return "h_\(r.id)"
        case .device(let d): return "d_\(d.id)"
        }
    }
    var name: String {
        switch self {
        case .history(let r): return r.displayName
        case .device(let d): return d.displayName
        }
    }
    var kind: DocumentKind {
        switch self {
        case .history(let r): return r.kind
        case .device(let d): return d.kind
        }
    }
    var sizeBytes: Int64 {
        switch self {
        case .history(let r): return r.sizeBytes
        case .device(let d): return d.sizeBytes
        }
    }
    var timestamp: TimeInterval {
        switch self {
        case .history(let r): return r.lastOpenedTimestamp
        case .device(let d): return d.lastModified.timeIntervalSince1970
        }
    }
    var subtitle: String {
        "\(FormatHelpers.formatSize(sizeBytes)) · \(FormatHelpers.formatRelativeDate(timestamp))"
    }
}

struct MobileDocRow: View {
    let entry: LibraryEntry
    let colors: ClearOfficeColors
    let onTap: () -> Void
    let onMore: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onTap) {
                HStack(spacing: 12) {
                    FormatBadgeView(kind: entry.kind, colors: colors, size: 40)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(entry.name)
                            .font(.system(size: 14, weight: .medium))
                            .foregroundColor(colors.onSurface)
                            .lineLimit(1)
                        Text(entry.subtitle)
                            .font(.system(size: 12))
                            .foregroundColor(colors.onSurfaceMuted)
                            .lineLimit(1)
                    }
                    Spacer()
                }
            }
            .buttonStyle(.plain)

            Button(action: onMore) {
                Image(systemName: "ellipsis")
                    .rotationEffect(.degrees(90))
                    .foregroundColor(colors.onSurfaceMuted)
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }
}

struct MobileDocGridCard: View {
    let entry: LibraryEntry
    let colors: ClearOfficeColors
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 8) {
                FormatBadgeView(kind: entry.kind, colors: colors, size: 36)
                Text(entry.name)
                    .font(.system(size: 14, weight: .medium))
                    .foregroundColor(colors.onSurface)
                    .lineLimit(2)
                Text(entry.subtitle)
                    .font(.system(size: 12))
                    .foregroundColor(colors.onSurfaceMuted)
                    .lineLimit(1)
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(colors.surface)
            .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
            .cornerRadius(8)
        }
        .buttonStyle(.plain)
    }
}

struct MobileInlineSearchField: View {
    @Binding var query: String
    let placeholder: String
    let colors: ClearOfficeColors
    let onClose: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted)
            TextField(placeholder, text: $query)
                .font(.system(size: 14))
                .foregroundColor(colors.onSurface)
            Button(action: onClose) {
                Image(systemName: "xmark.circle.fill").foregroundColor(colors.onSurfaceMuted)
            }
        }
        .padding(.horizontal, 12)
        .frame(height: 38)
        .background(colors.surfaceSecondary)
        .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(colors.surface)
    }
}

struct DocumentPickerRepresentable: UIViewControllerRepresentable {
    let allowMultiple: Bool
    let onPick: ([URL]) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onPick: onPick) }

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let types: [UTType] = [.pdf, .data, .image, .commaSeparatedText, .html, .item]
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: true)
        picker.allowsMultipleSelection = allowMultiple
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let onPick: ([URL]) -> Void
        init(onPick: @escaping ([URL]) -> Void) { self.onPick = onPick }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            onPick(urls)
        }
    }
}
