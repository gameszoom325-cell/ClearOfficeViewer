import SwiftUI
import AppKit
import PDFKit
import UniformTypeIdentifiers
import ClearOfficeCore

private enum MacSidebarTab: String, CaseIterable {
    case thumbs = "Thumbnails"
    case toc = "Contents"
    case annotations = "Annotations"
    case search = "Search"

    var symbol: String {
        switch self {
        case .thumbs: return "square.grid.2x2"
        case .toc: return "list.bullet.indent"
        case .annotations: return "text.bubble"
        case .search: return "magnifyingglass"
        }
    }
}

struct MacPdfWorkspaceView: View {
    let doc: OpenedDocument
    let initialPage: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onRequestOpenFile: () -> Void

    @State private var pdfDocument: PDFDocument? = nil
    @State private var currentPage: Int = 1
    @State private var pageInputText: String = "1"
    @State private var pageCount: Int = 1
    @State private var zoomScale: CGFloat = 1.15
    @State private var layoutMode: PdfLayoutMode = .continuous

    @State private var showLeftSidebar = true
    @State private var sidebarTab: MacSidebarTab = .thumbs
    @State private var showPropertiesPanel = true
    @State private var showAnnotationToolbar = false
    @State private var isTextEditingMode = false

    @State private var outline: [PdfOutlineNode] = []
    @State private var pageAnalyses: [Int: PdfPageAnalysis] = [:]
    @State private var ocrLinesByPage: [Int: [PdfTextLine]] = [:]
    @State private var annotations: [PdfAnnotationItem] = []
    @State private var textEdits: [PdfTextEditItem] = []
    @State private var selectedAnnotationId: String? = nil

    // 5-Color Stitch Desktop Annotation Palette
    @State private var activeTool: AnnotationTool = .highlight
    @State private var activeColorHex: UInt32 = 0xFFFDE047
    @State private var activeOpacity: Double = 0.85
    @State private var commentEditorText: String = ""

    // Text replacement modal
    @State private var selectedLine: PdfTextLine? = nil
    @State private var replaceInput = ""
    @State private var showReplaceSheet = false
    @State private var replaceFontPt: CGFloat = 12
    @State private var replaceColorHex: UInt32 = 0xFF202124

    // Search
    @State private var searchQuery = ""
    @State private var matchCase = false
    @State private var wholeWord = false
    @State private var searchMatches: [PdfSearchMatch] = []
    @State private var activeMatchIndex = 0
    @State private var statusMessage = "Ready"

    private let fivePalette: [(UInt32, String)] = [
        (0xFFFDE047, "Yellow"),
        (0xFF86EFAC, "Green"),
        (0xFF93C5FD, "Blue"),
        (0xFFF9A8D4, "Pink"),
        (0xFFFDBA74, "Orange")
    ]

    var body: some View {
        VStack(spacing: 0) {
            // 3. Main Desktop Toolbar (`40pt` matching `main_pdf_reader/code.html`)
            HStack {
                HStack(spacing: 4) {
                    toolbarToggleBtn(icon: "sidebar.left", active: showLeftSidebar) { showLeftSidebar.toggle() }
                    Divider().frame(height: 16).padding(.horizontal, 4)
                    toolbarIconBtn(icon: "folder", tooltip: "Open (⌘O)", action: onRequestOpenFile)
                    toolbarIconBtn(icon: "square.and.arrow.down", tooltip: "Save (⌘S)", tint: annotations.isEmpty && textEdits.isEmpty ? colors.onSurface : colors.accent, action: saveInPlace)
                    toolbarIconBtn(icon: "doc.badge.plus", tooltip: "Save As (⇧⌘S)", action: presentSaveAsPanel)
                    toolbarIconBtn(icon: "printer", tooltip: "Print (⌘P)", action: printPdf)
                }

                Spacer()

                HStack(spacing: 4) {
                    toolbarIconBtn(icon: "chevron.left", tooltip: "Previous Page") { if currentPage > 1 { currentPage -= 1 } }
                    HStack(spacing: 4) {
                        TextField("", text: $pageInputText)
                            .onSubmit {
                                if let num = Int(pageInputText), num >= 1, num <= pageCount { currentPage = num }
                            }
                            .textFieldStyle(.plain)
                            .multilineTextAlignment(.center)
                            .frame(width: 36)
                        Text("/ \(pageCount)")
                            .font(.system(size: 12))
                            .foregroundColor(colors.onSurfaceMuted)
                    }
                    .padding(.horizontal, 6)
                    .frame(height: 28)
                    .background(colors.surface)
                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border))

                    toolbarIconBtn(icon: "chevron.right", tooltip: "Next Page") { if currentPage < pageCount { currentPage += 1 } }

                    Divider().frame(height: 16).padding(.horizontal, 4)

                    toolbarIconBtn(icon: "minus.magnifyingglass", tooltip: "Zoom Out (⌘-)") { zoomScale = max(0.4, zoomScale - 0.15) }
                    Menu {
                        ForEach([0.5, 0.75, 1.0, 1.15, 1.25, 1.5, 2.0], id: \.self) { z in
                            Button("\(Int(z * 100))%") { zoomScale = z }
                        }
                    } label: {
                        Text("\(Int(zoomScale * 100))%")
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundColor(colors.onSurface)
                            .padding(.horizontal, 8)
                            .frame(height: 28)
                            .background(colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border))
                    }
                    toolbarIconBtn(icon: "plus.magnifyingglass", tooltip: "Zoom In (⌘+)") { zoomScale = min(4.0, zoomScale + 0.15) }

                    Divider().frame(height: 16).padding(.horizontal, 4)

                    Picker("", selection: $layoutMode) {
                        ForEach(PdfLayoutMode.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                    }
                    .frame(width: 150)
                }

                Spacer()

                HStack(spacing: 4) {
                    Button {
                        showLeftSidebar = true
                        sidebarTab = .search
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "magnifyingglass").font(.system(size: 12))
                            Text("Find").font(.system(size: 12, weight: .bold))
                        }
                        .padding(.horizontal, 8)
                        .frame(height: 28)
                        .background(sidebarTab == .search && showLeftSidebar ? colors.accentContainer : colors.surface)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(sidebarTab == .search && showLeftSidebar ? colors.accent : colors.border))
                    }.buttonStyle(.plain)

                    Button {
                        showAnnotationToolbar.toggle()
                        if showAnnotationToolbar { isTextEditingMode = false }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "highlighter").font(.system(size: 12))
                            Text("Annotate").font(.system(size: 12, weight: .bold))
                        }
                        .padding(.horizontal, 8)
                        .frame(height: 28)
                        .background(showAnnotationToolbar ? colors.accentContainer : colors.surface)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(showAnnotationToolbar ? colors.accent : colors.border))
                    }.buttonStyle(.plain)

                    Button {
                        isTextEditingMode.toggle()
                        if isTextEditingMode { showAnnotationToolbar = false }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "character.cursor.ibeam").font(.system(size: 12))
                            Text("Edit Text").font(.system(size: 12, weight: .bold))
                        }
                        .padding(.horizontal, 8)
                        .frame(height: 28)
                        .background(isTextEditingMode ? colors.accentContainer : colors.surface)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(isTextEditingMode ? colors.accent : colors.border))
                    }.buttonStyle(.plain)

                    toolbarToggleBtn(icon: "sidebar.right", active: showPropertiesPanel) { showPropertiesPanel.toggle() }
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            // 3b. Dedicated Annotation Toolbar (`pdf_reader_with_annotations/code.html`)
            if showAnnotationToolbar {
                HStack {
                    HStack(spacing: 4) {
                        annoBarBtn(.highlight, "highlighter", "Highlight")
                        annoBarBtn(.underline, "underline", "Underline")
                        annoBarBtn(.strikeout, "strikethrough", "Strike")
                        Divider().frame(height: 16).padding(.horizontal, 4)
                        annoBarBtn(.note, "note.text", "Note")
                        annoBarBtn(.freeText, "textformat", "Text Box")
                        Divider().frame(height: 16).padding(.horizontal, 4)
                        annoBarBtn(.draw, "scribble", "Draw")
                        annoBarBtn(.rectangle, "rectangle", "Rect")
                        annoBarBtn(.circle, "circle", "Circle")
                        annoBarBtn(.arrow, "arrow.up.right", "Arrow")
                        Divider().frame(height: 16).padding(.horizontal, 4)
                        annoBarBtn(.eraser, "eraser", "Eraser")
                    }

                    Spacer()

                    // Restrained 5-Color Palette
                    HStack(spacing: 8) {
                        Text("Color:").font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                        ForEach(fivePalette, id: \.0) { hex, _ in
                            let sel = activeColorHex == hex
                            Button { activeColorHex = hex } label: {
                                Circle()
                                    .fill(Color(hex: hex))
                                    .frame(width: 16, height: 16)
                                    .overlay(Circle().stroke(sel ? colors.accent : colors.border, lineWidth: sel ? 2 : 1))
                            }.buttonStyle(.plain)
                        }
                    }
                }
                .padding(.horizontal, 12)
                .frame(height: 36)
                .background(colors.surface)
                Rectangle().fill(colors.border).frame(height: 1)
            } else if isTextEditingMode {
                HStack(spacing: 12) {
                    Text("Click any text block below to replace, move, delete, or run Apple Vision OCR on scanned pages.")
                        .font(.system(size: 12))
                        .foregroundColor(colors.onSurface)
                    Spacer()
                    Button("Run Vision OCR (Page \(currentPage))") { runVisionOcr() }
                    Button("Save Edits") { saveInPlace() }
                }
                .padding(.horizontal, 12)
                .frame(height: 36)
                .background(colors.accentContainer)
                Rectangle().fill(colors.border).frame(height: 1)
            }

            // 4. Main Workspace (Left Sidebar + Document Canvas + Right Properties Panel)
            HStack(spacing: 0) {
                if showLeftSidebar {
                    leftNavigationSidebar
                        .frame(width: sidebarTab == .search ? 280 : 240)
                        .background(colors.surface)
                    Rectangle().fill(colors.border).frame(width: 1)
                }

                // Center PDF Canvas
                ZStack {
                    colors.canvasBackground
                    if let pdfDocument {
                        if showAnnotationToolbar || isTextEditingMode {
                            ScrollView {
                                let pageIdx = max(0, currentPage - 1)
                                let lines = (pageAnalyses[pageIdx]?.lines.isEmpty == false ? pageAnalyses[pageIdx]?.lines : ocrLinesByPage[pageIdx]) ?? []
                                MacInteractivePdfPage(
                                    page: pdfDocument.page(at: pageIdx),
                                    lines: lines,
                                    annotations: annotations.filter { $0.pageIndex == pageIdx },
                                    textEdits: textEdits.filter { $0.pageIndex == pageIdx },
                                    isTextEditMode: isTextEditingMode,
                                    activeTool: activeTool,
                                    activeColorHex: activeColorHex,
                                    colors: colors,
                                    onTapPoint: { nx, ny in
                                        handleMacInteractiveTap(nx: nx, ny: ny, pageIdx: pageIdx, lines: lines)
                                    },
                                    onDragShape: { rect, pts in
                                        let item = PdfAnnotationItem(
                                            pageIndex: pageIdx,
                                            tool: activeTool,
                                            rect: rect,
                                            points: pts,
                                            colorHex: activeColorHex,
                                            opacity: activeOpacity,
                                            author: model.settingsStore.settings.defaultAuthorName
                                        )
                                        annotations.append(item)
                                        selectedAnnotationId = item.id
                                    }
                                )
                                .padding(24)
                                .frame(maxWidth: 740 * zoomScale)
                            }
                        } else {
                            MacPDFKitViewRepresentable(
                                document: pdfDocument,
                                currentPage: $currentPage,
                                zoomScale: $zoomScale,
                                layoutMode: layoutMode
                            )
                        }
                    } else {
                        ProgressView("Opening \(doc.displayName)...")
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                if showPropertiesPanel {
                    Rectangle().fill(colors.border).frame(width: 1)
                    rightPropertiesPanel
                        .frame(width: 256)
                        .background(colors.surface)
                }
            }

            // 5. Bottom Status Bar (`28pt`)
            Rectangle().fill(colors.border).frame(height: 1)
            HStack {
                HStack(spacing: 8) {
                    Circle().fill(colors.success).frame(width: 7, height: 7)
                    Text(statusMessage).font(.system(size: 11)).foregroundColor(colors.onSurface)
                    Text("|").foregroundColor(colors.border)
                    Text("\(pageCount) pages loaded").font(.system(size: 11, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                }
                Spacer()
                HStack(spacing: 10) {
                    Text(layoutMode.rawValue).font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                    Text("|").foregroundColor(colors.border)
                    Text("Page \(currentPage) of \(pageCount)").font(.system(size: 11)).foregroundColor(colors.onSurface)
                    Text("|").foregroundColor(colors.border)
                    Text("\(Int(zoomScale * 100))%").font(.system(size: 11)).foregroundColor(colors.onSurface)
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 28)
            .background(colors.toolbarBackground)
        }
        .onAppear { loadPdf() }
        .onChange(of: currentPage) { page in
            pageInputText = "\(page)"
            model.updateProgress(documentKey: doc.documentKey, pageOrSlide: page, total: pageCount)
            analyzePage(page - 1)
        }
        .onChange(of: searchQuery) { runSearch() }
        .onChange(of: matchCase) { runSearch() }
        .onChange(of: wholeWord) { runSearch() }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeSavePdf)) { _ in saveInPlace() }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeSaveAsPdf)) { _ in presentSaveAsPanel() }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficePrintDoc)) { _ in printPdf() }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeToggleFind)) { _ in showLeftSidebar = true; sidebarTab = .search }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeZoomIn)) { _ in zoomScale = min(4.0, zoomScale + 0.15) }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeZoomOut)) { _ in zoomScale = max(0.4, zoomScale - 0.15) }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeZoomReset)) { _ in zoomScale = 1.0 }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeToggleSidebar)) { _ in showLeftSidebar.toggle() }
        .onReceive(NotificationCenter.default.publisher(for: .clearOfficeToggleProperties)) { _ in showPropertiesPanel.toggle() }
        .sheet(isPresented: $showReplaceSheet) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Edit Existing PDF Text").font(.headline)
                if let l = selectedLine {
                    Text("Original: \"\(l.text)\"").font(.caption).foregroundColor(colors.onSurfaceMuted)
                }
                TextField("Replacement text", text: $replaceInput).textFieldStyle(.roundedBorder)
                HStack {
                    Spacer()
                    Button("Cancel") { showReplaceSheet = false }
                    Button("Apply") {
                        if let l = selectedLine, !replaceInput.isEmpty {
                            textEdits.append(
                                PdfTextEditItem(
                                    pageIndex: l.pageIndex,
                                    kind: .replace,
                                    targetLineId: l.id,
                                    originalRect: l.rect,
                                    currentRect: l.rect,
                                    originalText: l.text,
                                    editedText: replaceInput,
                                    fontSizePt: replaceFontPt,
                                    colorHex: replaceColorHex
                                )
                            )
                            statusMessage = "Pending text edits (\(textEdits.count))"
                        }
                        showReplaceSheet = false
                    }.buttonStyle(.borderedProminent)
                }
            }
            .padding(20)
            .frame(width: 400)
        }
    }

    // MARK: - Sidebars

    private var leftNavigationSidebar: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(MacSidebarTab.allCases, id: \.self) { tab in
                    let active = sidebarTab == tab
                    Button { sidebarTab = tab } label: {
                        Image(systemName: tab.symbol)
                            .font(.system(size: 13))
                            .foregroundColor(active ? colors.accent : colors.onSurfaceMuted)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .overlay(Rectangle().fill(active ? colors.accent : Color.clear).frame(height: 2), alignment: .bottom)
                    }.buttonStyle(.plain)
                }
            }
            Rectangle().fill(colors.border).frame(height: 1)

            switch sidebarTab {
            case .thumbs:
                ScrollView {
                    LazyVStack(spacing: 12) {
                        ForEach(0..<pageCount, id: \.self) { idx in
                            let sel = idx + 1 == currentPage
                            Button { currentPage = idx + 1 } label: {
                                VStack(spacing: 4) {
                                    if let p = pdfDocument?.page(at: idx) {
                                        Image(nsImage: p.thumbnail(of: CGSize(width: 130, height: 168), for: .mediaBox))
                                            .resizable().scaledToFit()
                                            .frame(width: 128, height: 162)
                                            .background(Color.white)
                                            .overlay(RoundedRectangle(cornerRadius: 2).stroke(sel ? colors.accent : colors.border, lineWidth: sel ? 2 : 1))
                                    }
                                    Text("\(idx + 1)")
                                        .font(.system(size: 11, weight: sel ? .bold : .regular))
                                        .foregroundColor(sel ? colors.onAccent : colors.onSurfaceMuted)
                                        .padding(.horizontal, 6).padding(.vertical, 1)
                                        .background(sel ? colors.accent : Color.clear)
                                        .cornerRadius(2)
                                }
                            }.buttonStyle(.plain)
                        }
                    }
                    .padding(12)
                }
            case .toc:
                List(outline) { node in
                    Button { currentPage = node.pageIndex + 1 } label: {
                        HStack {
                            Text(node.title).padding(.leading, CGFloat(node.depth * 10)).lineLimit(1)
                            Spacer()
                            Text("p.\(node.pageIndex + 1)").foregroundColor(colors.onSurfaceMuted)
                        }
                    }.buttonStyle(.plain)
                }
            case .annotations:
                List(annotations) { anno in
                    Button {
                        currentPage = anno.pageIndex + 1
                        selectedAnnotationId = anno.id
                        commentEditorText = anno.textContent
                    } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack {
                                Circle().fill(Color(hex: anno.colorHex)).frame(width: 8, height: 8)
                                Text(anno.tool.rawValue).font(.system(size: 12, weight: .bold))
                                Spacer()
                                Text("p. \(anno.pageIndex + 1)").font(.system(size: 11, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                            }
                            if !anno.textContent.isEmpty {
                                Text(anno.textContent).font(.system(size: 11)).lineLimit(2)
                            }
                        }
                    }.buttonStyle(.plain)
                }
            case .search:
                VStack(spacing: 8) {
                    HStack {
                        Text("Search Document").font(.system(size: 12, weight: .bold))
                        Spacer()
                        Text("\(searchMatches.count) matches").font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                    }
                    TextField("Search query...", text: $searchQuery).textFieldStyle(.roundedBorder)
                    HStack {
                        Button("Aa") { matchCase.toggle() }
                            .padding(.horizontal, 6).padding(.vertical, 2)
                            .background(matchCase ? colors.accentContainer : colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 3).stroke(colors.border))
                        Button("\\b") { wholeWord.toggle() }
                            .padding(.horizontal, 6).padding(.vertical, 2)
                            .background(wholeWord ? colors.accentContainer : colors.surface)
                            .overlay(RoundedRectangle(cornerRadius: 3).stroke(colors.border))
                        Spacer()
                        Button { if !searchMatches.isEmpty { activeMatchIndex = max(0, activeMatchIndex - 1); currentPage = searchMatches[activeMatchIndex].pageIndex + 1 } } label: {
                            Image(systemName: "chevron.up")
                        }
                        Button { if !searchMatches.isEmpty { activeMatchIndex = (activeMatchIndex + 1) % searchMatches.count; currentPage = searchMatches[activeMatchIndex].pageIndex + 1 } } label: {
                            Image(systemName: "chevron.down")
                        }
                    }
                    Divider()
                    List(Array(searchMatches.enumerated()), id: \.element.id) { idx, m in
                        Button { activeMatchIndex = idx; currentPage = m.pageIndex + 1 } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Page \(m.pageIndex + 1)").font(.system(size: 11, weight: .bold)).foregroundColor(colors.accent)
                                Text(m.snippet).font(.system(size: 12)).lineLimit(2)
                            }
                        }
                        .buttonStyle(.plain)
                        .listRowBackground(idx == activeMatchIndex ? colors.accentContainer : colors.surface)
                    }.listStyle(.plain)
                }
                .padding(10)
            }
        }
    }

    private var rightPropertiesPanel: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text("Properties").font(.system(size: 13, weight: .bold)).foregroundColor(colors.onSurface)
                    Spacer()
                    Button { showPropertiesPanel = false } label: { Image(systemName: "xmark").font(.system(size: 11)) }.buttonStyle(.plain)
                }
                Divider()

                if let selId = selectedAnnotationId, let idx = annotations.firstIndex(where: { $0.id == selId }) {
                    let anno = annotations[idx]
                    Text("Selected Annotation").font(.system(size: 12, weight: .bold))
                    Text("Type: \(anno.tool.rawValue)\nAuthor: \(anno.author)\nPage: \(anno.pageIndex + 1)")
                        .font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                    Divider()
                    Text("Comment").font(.system(size: 12, weight: .bold))
                    TextEditor(text: $commentEditorText)
                        .frame(height: 70)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border))
                    HStack {
                        Button("Delete", role: .destructive) {
                            annotations.remove(at: idx)
                            selectedAnnotationId = nil
                        }
                        Spacer()
                        Button("Save Note") {
                            annotations[idx].textContent = commentEditorText
                        }.buttonStyle(.borderedProminent)
                    }
                    Divider()
                }

                Text("Highlight Color").font(.system(size: 12, weight: .bold))
                HStack(spacing: 8) {
                    ForEach(fivePalette, id: \.0) { hex, _ in
                        Button { activeColorHex = hex } label: {
                            Circle()
                                .fill(Color(hex: hex))
                                .frame(width: 20, height: 20)
                                .overlay(Circle().stroke(activeColorHex == hex ? colors.accent : colors.border, lineWidth: 2))
                        }.buttonStyle(.plain)
                    }
                }
                HStack {
                    Text("Opacity").font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                    Spacer()
                    Text("\(Int(activeOpacity * 100))%").font(.system(size: 11, design: .monospaced))
                }
                Slider(value: $activeOpacity, in: 0.2...1.0)

                Divider()
                Text("Document Information").font(.system(size: 12, weight: .bold))
                Text("File Size: \(FormatHelpers.formatSize(doc.sizeBytes))\nPages: \(pageCount)\nPath: \(doc.workingURL.path)")
                    .font(.system(size: 11))
                    .foregroundColor(colors.onSurfaceMuted)
            }
            .padding(12)
        }
    }

    // MARK: - Actions

    private func loadPdf() {
        let accessed = doc.workingURL.startAccessingSecurityScopedResource()
        defer { if accessed { doc.workingURL.stopAccessingSecurityScopedResource() } }
        guard let pdf = PDFDocument(url: doc.workingURL) else { return }
        pdfDocument = pdf
        pageCount = max(1, pdf.pageCount)
        currentPage = min(max(1, initialPage), pageCount)
        pageInputText = "\(currentPage)"
        outline = model.pdfEngine.loadOutline(document: pdf)
        annotations = model.pdfEngine.readExistingAnnotations(document: pdf)
        analyzePage(currentPage - 1)
    }

    private func analyzePage(_ idx: Int) {
        guard let pdfDocument, pageAnalyses[idx] == nil else { return }
        DispatchQueue.global(qos: .userInitiated).async {
            let analysis = model.pdfEngine.analyzePage(document: pdfDocument, pageIndex: idx)
            DispatchQueue.main.async { pageAnalyses[idx] = analysis }
        }
    }

    private func runVisionOcr() {
        guard let pdfDocument else { return }
        let idx = currentPage - 1
        statusMessage = "Running Apple Vision OCR..."
        DispatchQueue.global(qos: .userInitiated).async {
            let ocr = model.pdfEngine.recognizeTextWithVisionOCR(document: pdfDocument, pageIndex: idx)
            DispatchQueue.main.async {
                ocrLinesByPage[idx] = ocr
                statusMessage = "Vision OCR detected \(ocr.count) text lines"
            }
        }
    }

    private func runSearch() {
        guard let pdfDocument else { return }
        searchMatches = model.pdfEngine.search(document: pdfDocument, query: searchQuery, matchCase: matchCase, wholeWord: wholeWord)
        activeMatchIndex = 0
    }

    private func handleMacInteractiveTap(nx: CGFloat, ny: CGFloat, pageIdx: Int, lines: [PdfTextLine]) {
        if isTextEditMode {
            if let hit = lines.first(where: { $0.rect.contains(x: nx, y: ny, pad: 0.02) }) {
                selectedLine = hit
                replaceInput = hit.text
                replaceFontPt = hit.fontSizePt
                showReplaceSheet = true
            }
        } else if showAnnotationToolbar {
            if activeTool == .eraser {
                if let hit = annotations.last(where: { $0.pageIndex == pageIdx && $0.rect.contains(x: nx, y: ny, pad: 0.03) }) {
                    annotations.removeAll { $0.id == hit.id }
                }
            } else {
                let hit = lines.first(where: { $0.rect.contains(x: nx, y: ny, pad: 0.02) })
                let rect = hit?.rect ?? NormRect(left: max(0.05, nx - 0.12), top: max(0.02, ny - 0.015), right: min(0.95, nx + 0.12), bottom: min(0.98, ny + 0.015))
                let item = PdfAnnotationItem(
                    pageIndex: pageIdx,
                    tool: activeTool,
                    rect: rect,
                    colorHex: activeColorHex,
                    opacity: activeOpacity,
                    textContent: hit?.text ?? (activeTool == .note ? "Note" : ""),
                    author: model.settingsStore.settings.defaultAuthorName
                )
                annotations.append(item)
                selectedAnnotationId = item.id
                commentEditorText = item.textContent
            }
        }
    }

    private func saveInPlace() {
        let accessed = doc.workingURL.startAccessingSecurityScopedResource()
        defer { if accessed { doc.workingURL.stopAccessingSecurityScopedResource() } }
        let ok = model.pdfEngine.saveModifiedPdf(sourceURL: doc.workingURL, destinationURL: doc.workingURL, annotations: annotations, textEdits: textEdits)
        if ok {
            textEdits.removeAll()
            pdfDocument = PDFDocument(url: doc.workingURL)
            statusMessage = "Saved PDF changes"
        } else {
            statusMessage = "Save failed — use Save As"
        }
    }

    private func presentSaveAsPanel() {
        let panel = NSSavePanel()
        panel.allowedContentTypes = [.pdf]
        panel.nameFieldStringValue = doc.displayName
        if panel.runModal() == .OK, let dest = panel.url {
            if model.pdfEngine.saveModifiedPdf(sourceURL: doc.workingURL, destinationURL: dest, annotations: annotations, textEdits: textEdits) {
                statusMessage = "Saved copy to \(dest.lastPathComponent)"
            }
        }
    }

    private func printPdf() {
        guard let pdfDocument else { return }
        let printInfo = NSPrintInfo.shared
        let op = pdfDocument.printOperation(for: printInfo, scalingMode: .pageScaleToFit, autoRotate: true)
        op?.run()
    }

    private func toolbarToggleBtn(icon: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 13))
                .foregroundColor(active ? colors.onAccentContainer : colors.onSurface)
                .frame(width: 28, height: 28)
                .background(active ? colors.accentContainer : Color.clear)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(active ? colors.accent : Color.clear))
                .cornerRadius(4)
        }.buttonStyle(.plain)
    }

    private func toolbarIconBtn(icon: String, tooltip: String, tint: Color? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 13))
                .foregroundColor(tint ?? colors.onSurface)
                .frame(width: 28, height: 28)
        }
        .buttonStyle(.plain)
        .help(tooltip)
    }

    private func annoBarBtn(_ tool: AnnotationTool, _ icon: String, _ title: String) -> some View {
        let sel = activeTool == tool
        return Button { activeTool = tool } label: {
            HStack(spacing: 4) {
                Image(systemName: icon).font(.system(size: 12))
                if sel { Text(title).font(.system(size: 11, weight: .semibold)) }
            }
            .foregroundColor(sel ? colors.onAccentContainer : colors.onSurface)
            .padding(.horizontal, 8)
            .frame(height: 26)
            .background(sel ? colors.accentContainer : Color.clear)
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(sel ? colors.accent : Color.clear))
            .cornerRadius(4)
        }
        .buttonStyle(.plain)
        .help(title)
    }
}

struct MacPDFKitViewRepresentable: NSViewRepresentable {
    let document: PDFDocument
    @Binding var currentPage: Int
    @Binding var zoomScale: CGFloat
    let layoutMode: PdfLayoutMode

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    func makeNSView(context: Context) -> PDFView {
        let view = PDFView()
        view.document = document
        view.autoScales = false
        view.scaleFactor = zoomScale
        applyLayout(view)
        NotificationCenter.default.addObserver(
            context.coordinator,
            selector: #selector(Coordinator.pageChanged(_:)),
            name: .PDFViewPageChanged,
            object: view
        )
        return view
    }

    func updateNSView(_ nsView: PDFView, context: Context) {
        if nsView.document !== document { nsView.document = document }
        applyLayout(nsView)
        if abs(nsView.scaleFactor - zoomScale) > 0.02 { nsView.scaleFactor = zoomScale }
        if let target = document.page(at: max(0, currentPage - 1)), nsView.currentPage !== target {
            nsView.go(to: target)
        }
    }

    private func applyLayout(_ view: PDFView) {
        switch layoutMode {
        case .singlePage: view.displayMode = .singlePage
        case .continuous: view.displayMode = .singlePageContinuous
        case .twoPage: view.displayMode = .twoUp
        case .twoPageContinuous: view.displayMode = .twoUpContinuous
        }
    }

    final class Coordinator: NSObject {
        let parent: MacPDFKitViewRepresentable
        init(parent: MacPDFKitViewRepresentable) { self.parent = parent }
        @objc func pageChanged(_ note: Notification) {
            guard let v = note.object as? PDFView, let p = v.currentPage, let d = v.document else { return }
            let idx = d.index(for: p) + 1
            if idx != parent.currentPage {
                DispatchQueue.main.async { self.parent.currentPage = idx }
            }
        }
    }
}

struct MacInteractivePdfPage: View {
    let page: PDFPage?
    let lines: [PdfTextLine]
    let annotations: [PdfAnnotationItem]
    let textEdits: [PdfTextEditItem]
    let isTextEditMode: Bool
    let activeTool: AnnotationTool
    let activeColorHex: UInt32
    let colors: ClearOfficeColors
    let onTapPoint: (CGFloat, CGFloat) -> Void
    let onDragShape: (NormRect, [NormPoint]) -> Void

    @State private var dragPts: [NormPoint] = []

    var body: some View {
        let aspect: CGFloat = {
            guard let b = page?.bounds(for: .mediaBox), b.height > 0 else { return 612.0 / 792.0 }
            return b.width / b.height
        }()
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            ZStack(alignment: .topLeading) {
                Color.white
                if let page {
                    Image(nsImage: page.thumbnail(of: CGSize(width: 1200, height: 1200 / aspect), for: .mediaBox))
                        .resizable().scaledToFill().frame(width: w, height: h)
                }
                Canvas { ctx, sz in
                    for anno in annotations {
                        let col = Color(hex: anno.colorHex)
                        let rect = CGRect(x: anno.rect.left * sz.width, y: anno.rect.top * sz.height, width: max(6, anno.rect.width * sz.width), height: max(6, anno.rect.height * sz.height))
                        switch anno.tool {
                        case .highlight: ctx.fill(Path(rect), with: .color(col.opacity(0.45)))
                        case .underline:
                            var p = Path()
                            p.move(to: CGPoint(x: rect.minX, y: rect.maxY))
                            p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
                            ctx.stroke(p, with: .color(col), lineWidth: 2.5)
                        case .strikeout:
                            var p = Path()
                            p.move(to: CGPoint(x: rect.minX, y: rect.midY))
                            p.addLine(to: CGPoint(x: rect.maxX, y: rect.midY))
                            ctx.stroke(p, with: .color(col), lineWidth: 2.5)
                        case .rectangle: ctx.stroke(Path(rect), with: .color(col), lineWidth: 2.5)
                        case .circle: ctx.stroke(Path(ellipseIn: rect), with: .color(col), lineWidth: 2.5)
                        case .draw:
                            if anno.points.count >= 2 {
                                var p = Path()
                                p.move(to: CGPoint(x: anno.points[0].x * sz.width, y: anno.points[0].y * sz.height))
                                for pt in anno.points.dropFirst() { p.addLine(to: CGPoint(x: pt.x * sz.width, y: pt.y * sz.height)) }
                                ctx.stroke(p, with: .color(col), lineWidth: 2.5)
                            }
                        default: break
                        }
                    }
                }
                ForEach(textEdits) { edit in
                    if edit.kind != .add {
                        Rectangle().fill(Color.white)
                            .frame(width: edit.originalRect.width * w, height: edit.originalRect.height * h)
                            .offset(x: edit.originalRect.left * w, y: edit.originalRect.top * h)
                    }
                    if edit.kind != .delete {
                        Text(edit.editedText)
                            .font(.system(size: edit.fontSizePt))
                            .foregroundColor(Color(hex: edit.colorHex))
                            .padding(3)
                            .background(Color(hex: 0xF8F9FA))
                            .overlay(RoundedRectangle(cornerRadius: 3).stroke(colors.accent, lineWidth: 1.5))
                            .offset(x: edit.currentRect.left * w, y: edit.currentRect.top * h)
                    }
                }
            }
            .contentShape(Rectangle())
            .gesture(
                SpatialTapGesture()
                    .onEnded { v in onTapPoint(v.location.x / max(1, w), v.location.y / max(1, h)) }
            )
            .simultaneousGesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { val in
                        guard !isTextEditMode && (activeTool == .draw || activeTool == .rectangle || activeTool == .circle || activeTool == .arrow) else { return }
                        dragPts.append(NormPoint(x: max(0, min(1, val.location.x / max(1, w))), y: max(0, min(1, val.location.y / max(1, h)))))
                    }
                    .onEnded { _ in
                        guard dragPts.count >= 2 else { dragPts = []; return }
                        let rect = NormRect(left: dragPts.map(\.x).min() ?? 0, top: dragPts.map(\.y).min() ?? 0, right: dragPts.map(\.x).max() ?? 1, bottom: dragPts.map(\.y).max() ?? 1)
                        onDragShape(rect, dragPts)
                        dragPts = []
                    }
            )
        }
        .aspectRatio(aspect, contentMode: .fit)
        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.08), radius: 4, y: 2)
    }
}
