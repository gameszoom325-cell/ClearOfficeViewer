import SwiftUI
import ClearOfficeCore

/// Dedicated iPad adaptive layout (`horizontalSizeClass == .regular`):
/// NavigationSplitView sidebar + multi-document tab bar + larger viewer canvas + Apple Pencil & keyboard shortcuts.
struct iPadWorkspaceView: View {
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var sidebarSelection: MobileTab? = .home
    @State private var showFilePicker = false
    @State private var pickImportCopy = false
    @State private var quickFilter: DocumentKind? = nil

    var body: some View {
        NavigationSplitView {
            List(selection: $sidebarSelection) {
                Section {
                    HStack(spacing: 10) {
                        ClearOfficeLogoMark(
                            size: 24,
                            accent: colors.accent,
                            checkColor: colors.isDark ? Color(hex: 0x202124) : .white
                        )
                        Text("ClearOfficeViewer")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundColor(colors.onSurface)
                    }
                    .padding(.vertical, 4)
                }

                Section("Workspace") {
                    Label("Home Library", systemImage: "house")
                        .tag(MobileTab.home)
                    Label("Files", systemImage: "folder")
                        .tag(MobileTab.files)
                    Label("History", systemImage: "clock.arrow.circlepath")
                        .tag(MobileTab.history)
                    Label("Settings", systemImage: "gearshape")
                        .tag(MobileTab.settings)
                }

                Section("Quick Formats") {
                    quickSidebarBtn(.pdf, "PDF Documents", "doc.richtext")
                    quickSidebarBtn(.word, "Word Documents", "doc.text")
                    quickSidebarBtn(.powerpoint, "Presentations", "play.rectangle")
                    quickSidebarBtn(.excel, "Spreadsheets", "tablecells")
                    quickSidebarBtn(.image, "Images", "photo")
                }
            }
            .listStyle(.sidebar)
            .navigationTitle("ClearOffice")
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        pickImportCopy = false
                        showFilePicker = true
                    } label: {
                        Label("Open", systemImage: "plus")
                    }
                    .keyboardShortcut("o", modifiers: .command)
                }
            }
        } detail: {
            VStack(spacing: 0) {
                // Multi-Document Tab Strip for iPad
                if !model.openTabs.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 4) {
                            ForEach(model.openTabs) { tab in
                                let active = tab.id == model.activeTabId
                                HStack(spacing: 8) {
                                    Image(systemName: symbolName(for: tab.doc.kind))
                                        .font(.system(size: 12))
                                        .foregroundColor(colors.badgeColors(for: tab.doc.kind).fg)
                                    Text(tab.doc.displayName)
                                        .font(.system(size: 12, weight: active ? .semibold : .regular))
                                        .foregroundColor(colors.onSurface)
                                        .lineLimit(1)
                                    Button {
                                        model.closeTab(tab.id)
                                    } label: {
                                        Image(systemName: "xmark")
                                            .font(.system(size: 10, weight: .semibold))
                                            .foregroundColor(colors.onSurfaceMuted)
                                    }
                                    .buttonStyle(.plain)
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(active ? colors.surface : colors.surfaceSecondary)
                                .overlay(
                                    Rectangle()
                                        .fill(active ? colors.accent : Color.clear)
                                        .frame(height: 2),
                                    alignment: .top
                                )
                                .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 0.5))
                                .onTapGesture {
                                    model.activeTabId = tab.id
                                }
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                    }
                    .background(colors.toolbarBackground)
                    Rectangle().fill(colors.border).frame(height: 1)
                }

                if let activeTab = model.activeTab {
                    ActiveDocumentViewerRouter(
                        tab: activeTab,
                        model: model,
                        colors: colors,
                        isIPadMode: true,
                        onBack: { model.closeTab(activeTab.id) }
                    )
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if quickFilter != nil {
                    RecentDocumentsView(
                        model: model,
                        colors: colors,
                        initialFilter: quickFilter,
                        onBack: { quickFilter = nil }
                    )
                } else {
                    switch sidebarSelection ?? .home {
                    case .home:
                        HomeLibraryView(model: model, colors: colors) { importCopy in
                            pickImportCopy = importCopy
                            showFilePicker = true
                        }
                    case .files:
                        FileBrowserView(model: model, colors: colors) {
                            pickImportCopy = true
                            showFilePicker = true
                        }
                    case .history:
                        HistoryView(model: model, colors: colors)
                    case .settings:
                        MobileSettingsView(model: model, colors: colors)
                    }
                }
            }
            .background(colors.appBackground)
        }
        .sheet(isPresented: $showFilePicker) {
            DocumentPickerRepresentable(allowMultiple: true) { urls in
                model.openMultipleURLs(urls, importCopy: pickImportCopy)
            }
        }
        .onChange(of: sidebarSelection) { _ in
            quickFilter = nil
            if model.activeTabId != nil {
                // Switching iPad sidebar destination lets user browse library without losing open tabs
                model.activeTabId = nil
            }
        }
    }

    private func quickSidebarBtn(_ kind: DocumentKind, _ title: String, _ icon: String) -> some View {
        Button {
            model.activeTabId = nil
            quickFilter = kind
        } label: {
            Label(title, systemImage: icon)
        }
        .buttonStyle(.plain)
    }
}
