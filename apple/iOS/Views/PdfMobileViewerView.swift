import SwiftUI
import PDFKit
import PencilKit
import UniformTypeIdentifiers
import ClearOfficeCore

private enum MobilePdfMode {
    case reader
    case annotation
    case textEdit
    case search
}

struct PdfMobileViewerView: View {
    let doc: OpenedDocument
    let initialPage: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let isIPadMode: Bool
    let onBack: () -> Void

    @State private var mode: MobilePdfMode = .reader
    @State private var pdfDocument: PDFDocument? = nil
    @State private var currentPage: Int = 1
    @State private var pageCount: Int = 1
    @State private var zoomScale: CGFloat = 1.0
    @State private var layoutMode: PdfLayoutMode = .continuous

    @State private var outline: [PdfOutlineNode] = []
    @State private var bookmarks: Set<Int> = []
    @State private var pageAnalyses: [Int: PdfPageAnalysis] = [:]
    @State private var ocrLinesByPage: [Int: [PdfTextLine]] = [:]
    @State private var annotations: [PdfAnnotationItem] = []
    @State private var textEdits: [PdfTextEditItem] = []
    @State private var undoStack: [PdfMutationAction] = []
    @State private var redoStack: [PdfMutationAction] = []

    // Annotation Mode
    @State private var activeTool: AnnotationTool = .highlight
    @State private var activeAnnoColor: UInt32 = 0xFFFEF08A
    @State private var pencilCanvasActive = false
    @State private var pencilDrawing = PKDrawing()

    // Text Editing Mode
    @State private var isAddAnnotationSubMode = false
    @State private var selectedLine: PdfTextLine? = nil
    @State private var selectedEdit: PdfTextEditItem? = nil
    @State private var editFontSizePt: CGFloat = 11
    @State private var editColorHex: UInt32 = 0xFF202124
    @State private var awaitingMoveTap = false
    @State private var awaitingNewTextTap = false

    // Search
    @State private var searchQuery = ""
    @State private var searchResults: [PdfSearchMatch] = []
    @State private var activeSearchIdx = 0

    // Sheets / Dialogs
    @State private var showContentsSheet = false
    @State private var showiPadSidebar = false
    @State private var showSaveAsExporter = false
    @State private var showNoteAlert = false
    @State private var pendingNoteRect: NormRect? = nil
    @State private var noteText = ""
    @State private var showReplaceAlert = false
    @State private var pendingTextRect: NormRect? = nil
    @State private var pendingExistingEdit: PdfTextEditItem? = nil
    @State private var replaceTextInput = ""
    @State private var statusBannerText: String? = nil

    var body: some View {
        Group {
            if mode == .search {
                PdfMobileSearchView(
                    doc: doc,
                    pdfDocument: pdfDocument,
                    query: $searchQuery,
                    results: searchResults,
                    activeIndex: activeSearchIdx,
                    colors: colors,
                    onPrev: {
                        guard !searchResults.isEmpty else { return }
                        activeSearchIdx = activeSearchIdx > 0 ? activeSearchIdx - 1 : searchResults.count - 1
                        currentPage = searchResults[activeSearchIdx].pageIndex + 1
                    },
                    onNext: {
                        guard !searchResults.isEmpty else { return }
                        activeSearchIdx = (activeSearchIdx + 1) % searchResults.count
                        currentPage = searchResults[activeSearchIdx].pageIndex + 1
                    },
                    onSelect: { idx in
                        activeSearchIdx = idx
                        currentPage = searchResults[idx].pageIndex + 1
                        mode = .reader
                    },
                    onClose: { mode = .reader }
                )
            } else {
                VStack(spacing: 0) {
                    topToolbar

                    if mode == .annotation {
                        annotationBanner
                    } else if mode == .textEdit {
                        textEditModeSwitcher
                    }

                    if let notice = statusBannerText {
                        Text(notice)
                            .font(.system(size: 12))
                            .foregroundColor(Color(hex: 0x202124))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 6)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(colors.highlightYellow)
                    }

                    HStack(spacing: 0) {
                        if isIPadMode && showiPadSidebar, let document = pdfDocument {
                            iPadThumbnailSidebar(document: document)
                            Rectangle().fill(colors.border).frame(width: 1)
                        }

                        mainDocumentCanvas
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }

                    bottomToolbar
                }
                .background(colors.appBackground)
            }
        }
        .onAppear { loadDocument() }
        .onChange(of: currentPage) { page in
            model.updateProgress(documentKey: doc.documentKey, pageOrSlide: page, total: pageCount)
            analyzeCurrentPageIfNeeded(page - 1)
        }
        .onChange(of: searchQuery) { q in
            guard let document = pdfDocument else { return }
            searchResults = model.pdfEngine.search(document: document, query: q)
            activeSearchIdx = 0
        }
        .sheet(isPresented: $showContentsSheet) {
            PdfContentsDrawerView(
                pageCount: pageCount,
                currentPage: currentPage,
                outline: outline,
                bookmarks: Array(bookmarks).sorted(),
                annotations: annotations,
                colors: colors,
                onSelectPage: { p in
                    currentPage = p
                    showContentsSheet = false
                }
            )
        }
        .fileExporter(
            isPresented: $showSaveAsExporter,
            document: PdfExportFile(url: doc.workingURL, engine: model.pdfEngine, annotations: annotations, textEdits: textEdits),
            contentType: .pdf,
            defaultFilename: doc.displayName
        ) { _ in }
        .alert("Sticky Note (Page \(currentPage))", isPresented: $showNoteAlert) {
            TextField("Comment", text: $noteText)
            Button("Add") {
                if let rect = pendingNoteRect, !noteText.trimmingCharacters(in: .whitespaces).isEmpty {
                    let item = PdfAnnotationItem(
                        pageIndex: currentPage - 1,
                        tool: .note,
                        rect: rect,
                        colorHex: activeAnnoColor,
                        textContent: noteText.trimmingCharacters(in: .whitespaces),
                        author: model.settingsStore.settings.defaultAuthorName
                    )
                    applyMutation(.addAnnotation(item))
                }
            }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Edit PDF Text", isPresented: $showReplaceAlert) {
            TextField("Text content", text: $replaceTextInput)
            Button("Apply") {
                let text = replaceTextInput.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !text.isEmpty, let rect = pendingTextRect else { return }
                let pageIdx = currentPage - 1
                if let existing = pendingExistingEdit {
                    let updated = PdfTextEditItem(
                        id: existing.id,
                        pageIndex: existing.pageIndex,
                        kind: existing.kind,
                        targetLineId: existing.targetLineId,
                        originalRect: existing.originalRect,
                        currentRect: existing.currentRect,
                        originalText: existing.originalText,
                        editedText: text,
                        fontSizePt: editFontSizePt,
                        colorHex: editColorHex,
                        isAddedAnnotationStyle: existing.isAddedAnnotationStyle
                    )
                    let prev = textEdits.first(where: { $0.id == existing.id })
                    applyMutation(.upsertTextEdit(previous: prev, updated: updated))
                    selectedEdit = updated
                } else {
                    let added = PdfTextEditItem(
                        pageIndex: pageIdx,
                        kind: .add,
                        targetLineId: nil,
                        originalRect: rect,
                        currentRect: rect,
                        originalText: "",
                        editedText: text,
                        fontSizePt: editFontSizePt,
                        colorHex: editColorHex,
                        isAddedAnnotationStyle: isAddAnnotationSubMode
                    )
                    applyMutation(.upsertTextEdit(previous: nil, updated: added))
                    selectedEdit = added
                }
            }
            Button("Cancel", role: .cancel) {}
        }
    }

    // MARK: - Top Bars

    @ViewBuilder
    private var topToolbar: some View {
        if mode == .reader {
            HStack(spacing: 4) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 40, height: 40)
                }.buttonStyle(.plain)

                if isIPadMode {
                    Button { showiPadSidebar.toggle() } label: {
                        Image(systemName: "sidebar.left")
                            .foregroundColor(showiPadSidebar ? colors.accent : colors.onSurfaceMuted)
                            .frame(width: 36, height: 36)
                    }.buttonStyle(.plain)
                }

                VStack(alignment: .leading, spacing: 1) {
                    Text(doc.displayName)
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(colors.onSurface)
                        .lineLimit(1)
                    Text("Page \(currentPage) of \(pageCount) · \(Int(zoomScale * 100))%")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.onSurfaceMuted)
                }
                Spacer()

                Button { mode = .search } label: {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)

                Button {
                    if bookmarks.contains(currentPage) { bookmarks.remove(currentPage) }
                    else { bookmarks.insert(currentPage) }
                } label: {
                    Image(systemName: bookmarks.contains(currentPage) ? "bookmark.fill" : "bookmark")
                        .foregroundColor(bookmarks.contains(currentPage) ? colors.accent : colors.onSurfaceMuted)
                        .frame(width: 36, height: 36)
                }.buttonStyle(.plain)

                Menu {
                    Button("Annotate PDF (Highlight, Draw, Notes)") { mode = .annotation }
                    Button("Edit PDF Text (Replace, Add, Move, Delete)") { mode = .textEdit }
                    Button("Run Vision OCR on Page \(currentPage)") { runOcrOnCurrentPage() }
                } label: {
                    Image(systemName: "pencil.and.outline").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }

                Menu {
                    Button("Annotation Mode") { mode = .annotation }
                    Button("Edit PDF Text Mode") { mode = .textEdit }
                    Button("Contents & Thumbnails") { showContentsSheet = true }
                    Button("Save Changes") { saveInPlace() }
                    Button("Save Copy...") { showSaveAsExporter = true }
                } label: {
                    Image(systemName: "ellipsis").rotationEffect(.degrees(90)).foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)
        } else {
            // Annotation / Text Editing Header
            HStack {
                Button {
                    commitPencilDrawingIfNeeded()
                    mode = .reader
                    awaitingMoveTap = false
                    awaitingNewTextTap = false
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "xmark")
                        Text("Done").font(.system(size: 14, weight: .medium))
                    }
                    .foregroundColor(colors.onSurface)
                    .padding(.horizontal, 8)
                }
                .buttonStyle(.plain)

                Spacer()

                HStack(spacing: 6) {
                    Button { performUndo() } label: {
                        Image(systemName: "arrow.uturn.backward")
                            .foregroundColor(undoStack.isEmpty ? colors.onSurfaceMuted.opacity(0.4) : colors.onSurface)
                            .frame(width: 32, height: 32)
                    }.disabled(undoStack.isEmpty)

                    Button { performRedo() } label: {
                        Image(systemName: "arrow.uturn.forward")
                            .foregroundColor(redoStack.isEmpty ? colors.onSurfaceMuted.opacity(0.4) : colors.onSurface)
                            .frame(width: 32, height: 32)
                    }.disabled(redoStack.isEmpty)

                    Button("Save as") {
                        commitPencilDrawingIfNeeded()
                        showSaveAsExporter = true
                    }
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(colors.onSurface)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border, lineWidth: 1))

                    Button("Save") {
                        commitPencilDrawingIfNeeded()
                        saveInPlace()
                    }
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(colors.onAccent)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(colors.accent)
                    .cornerRadius(6)
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)
        }
    }

    private var annotationBanner: some View {
        HStack {
            HStack(spacing: 6) {
                Image(systemName: "checkmark.circle")
                Text("Annotation mode active · \(undoStack.count) unsaved markups")
                    .font(.system(size: 12))
            }
            .foregroundColor(colors.onAccentContainer)
            Spacer()
            Text("p. \(currentPage)")
                .font(.system(size: 12, weight: .medium, design: .monospaced))
                .foregroundColor(colors.onAccentContainer)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 6)
        .background(colors.accentContainer)
    }

    private var textEditModeSwitcher: some View {
        HStack(spacing: 8) {
            Button { isAddAnnotationSubMode = false } label: {
                HStack(spacing: 6) {
                    Image(systemName: "highlighter")
                    Text("Edit PDF text").font(.system(size: 12, weight: .medium))
                }
                .foregroundColor(!isAddAnnotationSubMode ? colors.onAccentContainer : colors.onSurfaceMuted)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(!isAddAnnotationSubMode ? colors.accentContainer : colors.surface)
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(!isAddAnnotationSubMode ? colors.accent : colors.border, lineWidth: 1))
                .cornerRadius(8)
            }.buttonStyle(.plain)

            Button { isAddAnnotationSubMode = true } label: {
                HStack(spacing: 6) {
                    Image(systemName: "plus.bubble")
                    Text("Add text annotation").font(.system(size: 12, weight: .medium))
                }
                .foregroundColor(isAddAnnotationSubMode ? colors.onAccentContainer : colors.onSurfaceMuted)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(isAddAnnotationSubMode ? colors.accentContainer : colors.surface)
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(isAddAnnotationSubMode ? colors.accent : colors.border, lineWidth: 1))
                .cornerRadius(8)
            }.buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(colors.surface)
    }

    // MARK: - Main Canvas

    @ViewBuilder
    private var mainDocumentCanvas: some View {
        if mode == .reader {
            if let document = pdfDocument {
                PDFKitReaderRepresentable(
                    document: document,
                    currentPage: $currentPage,
                    zoomScale: $zoomScale,
                    layoutMode: layoutMode
                )
                .background(colors.appBackground)
            } else {
                ProgressView("Loading PDF...")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        } else {
            // Focused interactive page view for Annotation & Text Edit modes + Apple PencilKit on iPad/iOS
            ScrollView {
                let pageIdx = max(0, currentPage - 1)
                let analysis = pageAnalyses[pageIdx]
                let activeLines = (analysis?.lines.isEmpty == false ? analysis?.lines : ocrLinesByPage[pageIdx]) ?? []

                VStack(spacing: 12) {
                    if mode == .textEdit && activeLines.isEmpty {
                        HStack {
                            Text("Scanned / image-only PDF page. Run OCR or insert new text.")
                                .font(.system(size: 12))
                                .foregroundColor(Color(hex: 0x202124))
                            Spacer()
                            Button("Run OCR") { runOcrOnCurrentPage() }
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .padding(10)
                        .background(colors.highlightYellow)
                        .cornerRadius(8)
                    }

                    PdfInteractivePageCanvas(
                        page: pdfDocument?.page(at: pageIdx),
                        pageIndex: pageIdx,
                        lines: activeLines,
                        annotations: annotations.filter { $0.pageIndex == pageIdx },
                        textEdits: textEdits.filter { $0.pageIndex == pageIdx },
                        selectedLineId: selectedLine?.id,
                        mode: mode,
                        activeTool: activeTool,
                        activeColorHex: activeAnnoColor,
                        pencilCanvasActive: pencilCanvasActive && activeTool == .draw,
                        pencilDrawing: $pencilDrawing,
                        colors: colors,
                        onTapPoint: { nx, ny in
                            handleInteractiveTap(nx: nx, ny: ny, pageIdx: pageIdx, lines: activeLines)
                        },
                        onDragShape: { rect, pts in
                            if activeTool == .draw || activeTool == .rectangle || activeTool == .circle || activeTool == .arrow {
                                let item = PdfAnnotationItem(
                                    pageIndex: pageIdx,
                                    tool: activeTool,
                                    rect: rect,
                                    points: pts,
                                    colorHex: activeAnnoColor,
                                    author: model.settingsStore.settings.defaultAuthorName
                                )
                                applyMutation(.addAnnotation(item))
                            }
                        }
                    )
                    .padding(12)
                }
            }
        }
    }

    // MARK: - Bottom Toolbars

    @ViewBuilder
    private var bottomToolbar: some View {
        if mode == .reader {
            VStack(spacing: 0) {
                Rectangle().fill(colors.border).frame(height: 1)
                HStack {
                    Button { showContentsSheet = true } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "book")
                            Text("Contents").font(.system(size: 12, weight: .medium))
                        }.foregroundColor(colors.onSurface)
                    }.buttonStyle(.plain)

                    Spacer()

                    HStack(spacing: 6) {
                        Button { if currentPage > 1 { currentPage -= 1 } } label: {
                            Image(systemName: "chevron.left").frame(width: 32, height: 32)
                        }.disabled(currentPage <= 1)

                        Text("\(currentPage) / \(pageCount)")
                            .font(.system(size: 12, weight: .medium, design: .monospaced))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(colors.surfaceSecondary)
                            .overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border, lineWidth: 1))

                        Button { if currentPage < pageCount { currentPage += 1 } } label: {
                            Image(systemName: "chevron.right").frame(width: 32, height: 32)
                        }.disabled(currentPage >= pageCount)
                    }

                    Spacer()

                    HStack(spacing: 8) {
                        Button("\(Int(zoomScale * 100))%") {
                            zoomScale = zoomScale < 1.2 ? 1.25 : (zoomScale < 1.45 ? 1.5 : 1.0)
                        }
                        .font(.system(size: 12, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.onSurfaceMuted)

                        Button {
                            layoutMode = layoutMode == .continuous ? .singlePage : .continuous
                        } label: {
                            Image(systemName: "rectangle.split.1x2").foregroundColor(colors.onSurfaceMuted)
                        }
                    }
                }
                .padding(.horizontal, 14)
                .frame(height: 54)
                .background(colors.surface)
            }
        } else if mode == .annotation {
            VStack(spacing: 0) {
                Rectangle().fill(colors.border).frame(height: 1)
                HStack {
                    Text("Highlight color").font(.system(size: 11, weight: .medium)).foregroundColor(colors.onSurfaceMuted)
                    Spacer()
                    if isIPadMode && activeTool == .draw {
                        Toggle("Apple Pencil", isOn: $pencilCanvasActive)
                            .labelsHidden()
                        Text("Pencil").font(.system(size: 11)).foregroundColor(colors.accent)
                    }
                    HStack(spacing: 12) {
                        colorSwatch(0xFFFEF08A)
                        colorSwatch(0xFFBBF7D0)
                        colorSwatch(0xFFBFDBFE)
                        colorSwatch(0xFFC5221F)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                .background(colors.surface)

                Rectangle().fill(colors.border).frame(height: 1)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        annoToolButton(.select, icon: "character.cursor.ibeam")
                        annoToolButton(.highlight, icon: "highlighter")
                        annoToolButton(.underline, icon: "underline")
                        annoToolButton(.strikeout, icon: "strikethrough")
                        annoToolButton(.freeText, icon: "textformat")
                        annoToolButton(.note, icon: "note.text")
                        annoToolButton(.draw, icon: "scribble")
                        annoToolButton(.rectangle, icon: "square")
                        annoToolButton(.circle, icon: "circle")
                        annoToolButton(.arrow, icon: "arrow.up.right")
                        annoToolButton(.eraser, icon: "eraser")
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                }
                .background(colors.surface)
            }
        } else if mode == .textEdit {
            VStack(spacing: 0) {
                Rectangle().fill(colors.border).frame(height: 1)
                HStack {
                    HStack(spacing: 8) {
                        Button { editFontSizePt = max(7, editFontSizePt - 1) } label: {
                            Image(systemName: "minus").frame(width: 30, height: 30).overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border))
                        }
                        Text("\(Int(editFontSizePt)) pt").font(.system(size: 12, weight: .medium, design: .monospaced))
                        Button { editFontSizePt = min(32, editFontSizePt + 1) } label: {
                            Image(systemName: "plus").frame(width: 30, height: 30).overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border))
                        }
                    }
                    Spacer()
                    HStack(spacing: 8) {
                        Text("Color").font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted)
                        textEditColorDot(0xFF202124)
                        textEditColorDot(0xFF356AC3)
                        textEditColorDot(0xFFC5221F)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                .background(colors.surface)

                Rectangle().fill(colors.border).frame(height: 1)

                HStack(spacing: 8) {
                    Button {
                        awaitingMoveTap.toggle()
                    } label: {
                        Label(awaitingMoveTap ? "Tap page" : "Move", systemImage: "arrow.up.and.down.and.arrow.left.and.right")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .foregroundColor(awaitingMoveTap ? colors.accent : colors.onSurface)

                    Button {
                        if let edit = selectedEdit {
                            replaceTextInput = edit.editedText
                            pendingTextRect = edit.currentRect
                            pendingExistingEdit = edit
                            showReplaceAlert = true
                        } else if let line = selectedLine {
                            replaceTextInput = line.text
                            pendingTextRect = line.rect
                            pendingExistingEdit = PdfTextEditItem(
                                pageIndex: line.pageIndex,
                                kind: .replace,
                                targetLineId: line.id,
                                originalRect: line.rect,
                                currentRect: line.rect,
                                originalText: line.text,
                                editedText: line.text,
                                fontSizePt: editFontSizePt,
                                colorHex: editColorHex
                            )
                            showReplaceAlert = true
                        }
                    } label: {
                        Label("Replace", systemImage: "arrow.triangle.2.circlepath")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .foregroundColor(colors.onSurface)

                    Button {
                        awaitingNewTextTap = true
                    } label: {
                        Label(awaitingNewTextTap ? "Tap page" : "New text", systemImage: "textformat")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .foregroundColor(awaitingNewTextTap ? colors.accent : colors.onSurface)

                    Button {
                        if let edit = selectedEdit {
                            applyMutation(.removeTextEdit(edit))
                            selectedEdit = nil
                        } else if let line = selectedLine {
                            let del = PdfTextEditItem(
                                pageIndex: line.pageIndex,
                                kind: .delete,
                                targetLineId: line.id,
                                originalRect: line.rect,
                                currentRect: line.rect,
                                originalText: line.text,
                                editedText: "",
                                fontSizePt: line.fontSizePt,
                                colorHex: editColorHex
                            )
                            applyMutation(.upsertTextEdit(previous: nil, updated: del))
                            selectedLine = nil
                        }
                    } label: {
                        Label("Delete", systemImage: "trash")
                            .font(.system(size: 12, weight: .medium))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .foregroundColor(colors.error)
                }
                .padding(.horizontal, 12)
                .background(colors.surface)
            }
        }
    }

    // MARK: - Actions & Helpers

    private func loadDocument() {
        let accessed = doc.workingURL.startAccessingSecurityScopedResource()
        defer { if accessed { doc.workingURL.stopAccessingSecurityScopedResource() } }
        guard let pdf = PDFDocument(url: doc.workingURL) else {
            statusBannerText = "Failed to open PDF file."
            return
        }
        pdfDocument = pdf
        pageCount = max(1, pdf.pageCount)
        currentPage = min(max(1, initialPage), pageCount)
        layoutMode = model.settingsStore.settings.defaultPdfLayout
        zoomScale = model.settingsStore.settings.defaultZoomMode.numericScale
        outline = model.pdfEngine.loadOutline(document: pdf)
        annotations = model.pdfEngine.readExistingAnnotations(document: pdf)
        analyzeCurrentPageIfNeeded(currentPage - 1)
    }

    private func analyzeCurrentPageIfNeeded(_ pageIdx: Int) {
        guard let document = pdfDocument, pageAnalyses[pageIdx] == nil else { return }
        DispatchQueue.global(qos: .userInitiated).async {
            let analysis = model.pdfEngine.analyzePage(document: document, pageIndex: pageIdx)
            DispatchQueue.main.async {
                pageAnalyses[pageIdx] = analysis
            }
        }
    }

    private func runOcrOnCurrentPage() {
        guard let document = pdfDocument else { return }
        let idx = currentPage - 1
        statusBannerText = "Running Vision OCR on page \(currentPage)..."
        DispatchQueue.global(qos: .userInitiated).async {
            let lines = model.pdfEngine.recognizeTextWithVisionOCR(document: document, pageIndex: idx)
            DispatchQueue.main.async {
                ocrLinesByPage[idx] = lines
                statusBannerText = "Vision OCR recognized \(lines.count) text lines on page \(currentPage)."
            }
        }
    }

    private func handleInteractiveTap(nx: CGFloat, ny: CGFloat, pageIdx: Int, lines: [PdfTextLine]) {
        if mode == .annotation {
            switch activeTool {
            case .eraser:
                if let hit = annotations.last(where: { $0.pageIndex == pageIdx && $0.rect.contains(x: nx, y: ny, pad: 0.03) }) {
                    applyMutation(.removeAnnotation(hit))
                }
            case .note:
                pendingNoteRect = NormRect(left: min(0.85, nx), top: min(0.90, ny), right: min(0.96, nx + 0.08), bottom: min(0.96, ny + 0.05))
                noteText = ""
                showNoteAlert = true
            case .freeText:
                pendingTextRect = NormRect(left: min(0.75, nx), top: min(0.90, ny), right: min(0.96, nx + 0.30), bottom: min(0.96, ny + 0.05))
                pendingExistingEdit = nil
                replaceTextInput = ""
                showReplaceAlert = true
            case .highlight, .underline, .strikeout:
                let hit = lines.first(where: { $0.rect.contains(x: nx, y: ny, pad: 0.02) })
                let rect = hit?.rect ?? NormRect(left: max(0.04, nx - 0.14), top: max(0.02, ny - 0.015), right: min(0.96, nx + 0.14), bottom: min(0.98, ny + 0.015))
                let item = PdfAnnotationItem(
                    pageIndex: pageIdx,
                    tool: activeTool,
                    rect: rect,
                    colorHex: activeAnnoColor,
                    textContent: hit?.text ?? "",
                    author: model.settingsStore.settings.defaultAuthorName
                )
                applyMutation(.addAnnotation(item))
            default:
                break
            }
        } else if mode == .textEdit {
            if awaitingMoveTap, let target = selectedEdit {
                awaitingMoveTap = false
                let nextRect = NormRect(left: nx, top: ny, right: min(0.98, nx + target.currentRect.width), bottom: min(0.98, ny + target.currentRect.height))
                var moved = target
                moved.currentRect = nextRect
                if moved.kind != .add { moved.kind = .move }
                applyMutation(.upsertTextEdit(previous: target, updated: moved))
                selectedEdit = moved
            } else if awaitingNewTextTap || isAddAnnotationSubMode {
                awaitingNewTextTap = false
                pendingTextRect = NormRect(left: min(0.72, nx), top: min(0.90, ny), right: min(0.96, nx + 0.34), bottom: min(0.96, ny + 0.05))
                pendingExistingEdit = nil
                replaceTextInput = ""
                showReplaceAlert = true
            } else if let hitEdit = textEdits.last(where: { $0.pageIndex == pageIdx && $0.currentRect.contains(x: nx, y: ny, pad: 0.02) }) {
                selectedEdit = hitEdit
                editFontSizePt = hitEdit.fontSizePt
                editColorHex = hitEdit.colorHex
            } else if let hitLine = lines.first(where: { $0.rect.contains(x: nx, y: ny, pad: 0.02) }) {
                selectedLine = hitLine
                editFontSizePt = hitLine.fontSizePt
                selectedEdit = textEdits.first(where: { $0.pageIndex == pageIdx && $0.targetLineId == hitLine.id })
            }
        }
    }

    private func commitPencilDrawingIfNeeded() {
        guard !pencilDrawing.strokes.isEmpty else { return }
        let pageIdx = max(0, currentPage - 1)
        let bounds = pencilDrawing.bounds
        guard bounds.width > 1 && bounds.height > 1 else { return }
        for stroke in pencilDrawing.strokes {
            let pts = stroke.path.map { pt in
                NormPoint(x: max(0, min(1, pt.location.x / 612.0)), y: max(0, min(1, pt.location.y / 792.0)))
            }
            if pts.count >= 2 {
                let norm = NormRect(
                    left: pts.map(\.x).min() ?? 0,
                    top: pts.map(\.y).min() ?? 0,
                    right: pts.map(\.x).max() ?? 1,
                    bottom: pts.map(\.y).max() ?? 1
                )
                applyMutation(.addAnnotation(PdfAnnotationItem(pageIndex: pageIdx, tool: .draw, rect: norm, points: pts, colorHex: activeAnnoColor)))
            }
        }
        pencilDrawing = PKDrawing()
    }

    private func applyMutation(_ action: PdfMutationAction) {
        switch action {
        case .addAnnotation(let item): annotations.append(item)
        case .removeAnnotation(let item): annotations.removeAll { $0.id == item.id }
        case .upsertTextEdit(let prev, let upd):
            if let p = prev, let idx = textEdits.firstIndex(where: { $0.id == p.id }) { textEdits[idx] = upd }
            else { textEdits.append(upd) }
        case .removeTextEdit(let rem): textEdits.removeAll { $0.id == rem.id }
        }
        undoStack.append(action)
        redoStack.removeAll()
    }

    private func performUndo() {
        guard let act = undoStack.popLast() else { return }
        switch act {
        case .addAnnotation(let item): annotations.removeAll { $0.id == item.id }
        case .removeAnnotation(let item): annotations.append(item)
        case .upsertTextEdit(let prev, let upd):
            if let p = prev, let idx = textEdits.firstIndex(where: { $0.id == upd.id }) { textEdits[idx] = p }
            else { textEdits.removeAll { $0.id == upd.id } }
        case .removeTextEdit(let rem): textEdits.append(rem)
        }
        redoStack.append(act)
    }

    private func performRedo() {
        guard let act = redoStack.popLast() else { return }
        switch act {
        case .addAnnotation(let item): annotations.append(item)
        case .removeAnnotation(let item): annotations.removeAll { $0.id == item.id }
        case .upsertTextEdit(let prev, let upd):
            if let p = prev, let idx = textEdits.firstIndex(where: { $0.id == p.id }) { textEdits[idx] = upd }
            else { textEdits.append(upd) }
        case .removeTextEdit(let rem): textEdits.removeAll { $0.id == rem.id }
        }
        undoStack.append(act)
    }

    private func saveInPlace() {
        let accessed = doc.workingURL.startAccessingSecurityScopedResource()
        defer { if accessed { doc.workingURL.stopAccessingSecurityScopedResource() } }
        let ok = model.pdfEngine.saveModifiedPdf(
            sourceURL: doc.workingURL,
            destinationURL: doc.workingURL,
            annotations: annotations,
            textEdits: textEdits
        )
        if ok {
            undoStack.removeAll()
            redoStack.removeAll()
            textEdits.removeAll()
            pdfDocument = PDFDocument(url: doc.workingURL)
            statusBannerText = "Saved PDF changes."
        } else {
            statusBannerText = "Could not overwrite file; use Save as."
        }
    }

    private func iPadThumbnailSidebar(document: PDFDocument) -> some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                ForEach(0..<pageCount, id: \.self) { idx in
                    let active = idx + 1 == currentPage
                    Button { currentPage = idx + 1 } label: {
                        VStack(spacing: 4) {
                            if let page = document.page(at: idx) {
                                Image(uiImage: page.thumbnail(of: CGSize(width: 120, height: 155), for: .mediaBox))
                                    .resizable()
                                    .scaledToFit()
                                    .frame(width: 112, height: 145)
                                    .background(Color.white)
                                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(active ? colors.accent : colors.border, lineWidth: active ? 2 : 1))
                            }
                            Text("\(idx + 1)")
                                .font(.system(size: 11, weight: active ? .bold : .regular))
                                .foregroundColor(active ? colors.accent : colors.onSurfaceMuted)
                        }
                    }.buttonStyle(.plain)
                }
            }
            .padding(12)
        }
        .frame(width: 160)
        .background(colors.surface)
    }

    private func colorSwatch(_ hex: UInt32) -> some View {
        let sel = activeAnnoColor == hex
        return Button { activeAnnoColor = hex } label: {
            Circle()
                .fill(Color(hex: hex))
                .frame(width: 24, height: 24)
                .overlay(Circle().stroke(sel ? colors.accent : colors.border, lineWidth: sel ? 2 : 1))
        }
    }

    private func textEditColorDot(_ hex: UInt32) -> some View {
        let sel = editColorHex == hex
        return Button { editColorHex = hex } label: {
            Circle()
                .fill(Color(hex: hex))
                .frame(width: 24, height: 24)
                .overlay(Circle().stroke(sel ? colors.accent : colors.border, lineWidth: sel ? 2 : 1))
        }
    }

    private func annoToolButton(_ tool: AnnotationTool, icon: String) -> some View {
        let sel = activeTool == tool
        return Button { activeTool = tool } label: {
            VStack(spacing: 2) {
                Image(systemName: icon).font(.system(size: 16))
                Text(tool.rawValue).font(.system(size: 10, weight: .medium))
            }
            .foregroundColor(sel ? colors.onAccentContainer : colors.onSurfaceMuted)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(sel ? colors.accentContainer : colors.surface)
            .cornerRadius(8)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - PDFKit Reader Representable + Interactive Canvas

struct PDFKitReaderRepresentable: UIViewRepresentable {
    let document: PDFDocument
    @Binding var currentPage: Int
    @Binding var zoomScale: CGFloat
    let layoutMode: PdfLayoutMode

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.document = document
        view.autoScales = true
        view.displayDirection = .vertical
        applyLayout(view)
        NotificationCenter.default.addObserver(
            context.coordinator,
            selector: #selector(Coordinator.pageChanged(_:)),
            name: .PDFViewPageChanged,
            object: view
        )
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {
        if uiView.document !== document {
            uiView.document = document
        }
        applyLayout(uiView)
        if let targetPage = document.page(at: max(0, currentPage - 1)), uiView.currentPage !== targetPage {
            uiView.go(to: targetPage)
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
        let parent: PDFKitReaderRepresentable
        init(parent: PDFKitReaderRepresentable) { self.parent = parent }

        @objc func pageChanged(_ note: Notification) {
            guard let pdfView = note.object as? PDFView,
                  let cur = pdfView.currentPage,
                  let doc = pdfView.document else { return }
            let idx = doc.index(for: cur) + 1
            if idx != parent.currentPage {
                DispatchQueue.main.async {
                    self.parent.currentPage = idx
                }
            }
        }
    }
}

struct PdfInteractivePageCanvas: View {
    let page: PDFPage?
    let pageIndex: Int
    let lines: [PdfTextLine]
    let annotations: [PdfAnnotationItem]
    let textEdits: [PdfTextEditItem]
    let selectedLineId: String?
    let mode: MobilePdfMode
    let activeTool: AnnotationTool
    let activeColorHex: UInt32
    let pencilCanvasActive: Bool
    @Binding var pencilDrawing: PKDrawing
    let colors: ClearOfficeColors
    let onTapPoint: (CGFloat, CGFloat) -> Void
    let onDragShape: (NormRect, [NormPoint]) -> Void

    @State private var dragPoints: [NormPoint] = []

    var body: some View {
        let pageAspect: CGFloat = {
            guard let b = page?.bounds(for: .mediaBox), b.height > 0 else { return 612.0 / 792.0 }
            return b.width / b.height
        }()

        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height

            ZStack(alignment: .topLeading) {
                Color.white

                if let p = page {
                    Image(uiImage: p.thumbnail(of: CGSize(width: 1100, height: 1100 / pageAspect), for: .mediaBox))
                        .resizable()
                        .scaledToFill()
                        .frame(width: w, height: h)
                }

                // Annotations vector overlay
                Canvas { ctx, size in
                    for anno in annotations {
                        let col = Color(hex: anno.colorHex)
                        let rx = anno.rect.left * size.width
                        let ry = anno.rect.top * size.height
                        let rw = max(6, anno.rect.width * size.width)
                        let rh = max(6, anno.rect.height * size.height)
                        let rect = CGRect(x: rx, y: ry, width: rw, height: rh)

                        switch anno.tool {
                        case .highlight:
                            ctx.fill(Path(rect), with: .color(col.opacity(0.42)))
                        case .underline:
                            var path = Path()
                            path.move(to: CGPoint(x: rx, y: ry + rh))
                            path.addLine(to: CGPoint(x: rx + rw, y: ry + rh))
                            ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                        case .strikeout:
                            var path = Path()
                            path.move(to: CGPoint(x: rx, y: ry + rh * 0.5))
                            path.addLine(to: CGPoint(x: rx + rw, y: ry + rh * 0.5))
                            ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                        case .rectangle:
                            ctx.stroke(Path(rect), with: .color(col), lineWidth: 2.5)
                        case .circle:
                            ctx.stroke(Path(ellipseIn: rect), with: .color(col), lineWidth: 2.5)
                        case .draw:
                            if anno.points.count >= 2 {
                                var path = Path()
                                path.move(to: CGPoint(x: anno.points[0].x * size.width, y: anno.points[0].y * size.height))
                                for pt in anno.points.dropFirst() {
                                    path.addLine(to: CGPoint(x: pt.x * size.width, y: pt.y * size.height))
                                }
                                ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                            }
                        case .arrow:
                            if let p1 = anno.points.first, let p2 = anno.points.last {
                                var path = Path()
                                path.move(to: CGPoint(x: p1.x * size.width, y: p1.y * size.height))
                                path.addLine(to: CGPoint(x: p2.x * size.width, y: p2.y * size.height))
                                ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                            }
                        default: break
                        }
                    }

                    if dragPoints.count >= 2 {
                        let col = Color(hex: activeColorHex)
                        var path = Path()
                        path.move(to: CGPoint(x: dragPoints[0].x * size.width, y: dragPoints[0].y * size.height))
                        for pt in dragPoints.dropFirst() {
                            path.addLine(to: CGPoint(x: pt.x * size.width, y: pt.y * size.height))
                        }
                        ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                    }
                }
                .frame(width: w, height: h)

                // Sticky notes & FreeText overlays
                ForEach(annotations.filter { $0.tool == .note || $0.tool == .freeText }) { anno in
                    if anno.tool == .note {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Note · \(anno.dateLabel)")
                                .font(.system(size: 10, weight: .semibold))
                            Text(anno.textContent)
                                .font(.system(size: 11))
                        }
                        .foregroundColor(Color(hex: 0x202124))
                        .padding(6)
                        .background(colors.highlightYellow)
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.warning, lineWidth: 1))
                        .cornerRadius(4)
                        .offset(x: anno.rect.left * w, y: anno.rect.top * h)
                    } else {
                        Text(anno.textContent)
                            .font(.system(size: 11))
                            .foregroundColor(Color(hex: anno.colorHex))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 2)
                            .background(Color.white.opacity(0.9))
                            .overlay(RoundedRectangle(cornerRadius: 3).stroke(colors.border, lineWidth: 1))
                            .offset(x: anno.rect.left * w, y: anno.rect.top * h)
                    }
                }

                // Selected existing PDF text + Text Edit overlays
                if mode == .textEdit {
                    if let selId = selectedLineId,
                       let line = lines.first(where: { $0.id == selId }) {
                        Rectangle()
                            .fill(colors.accent.opacity(0.16))
                            .overlay(Rectangle().stroke(colors.accent, lineWidth: 2))
                            .frame(width: max(80, line.rect.width * w), height: max(20, line.rect.height * h))
                            .offset(x: line.rect.left * w, y: line.rect.top * h)
                    }

                    ForEach(textEdits) { edit in
                        if edit.kind != .add {
                            Rectangle()
                                .fill(Color.white)
                                .frame(width: max(24, edit.originalRect.width * w), height: max(18, edit.originalRect.height * h))
                                .offset(x: edit.originalRect.left * w, y: edit.originalRect.top * h)
                        }
                        if edit.kind != .delete {
                            Text(edit.editedText)
                                .font(.system(size: edit.fontSizePt))
                                .foregroundColor(Color(hex: edit.colorHex))
                                .padding(.horizontal, 4)
                                .padding(.vertical, 2)
                                .background(edit.isAddedAnnotationStyle ? colors.highlightYellow : Color(hex: 0xF8F9FA))
                                .overlay(RoundedRectangle(cornerRadius: 3).stroke(edit.isAddedAnnotationStyle ? colors.warning : colors.accent, lineWidth: 1.5))
                                .offset(x: edit.currentRect.left * w, y: edit.currentRect.top * h)
                        }
                    }
                }

                if pencilCanvasActive {
                    PencilKitOverlay(drawing: $pencilDrawing)
                        .frame(width: w, height: h)
                }
            }
            .contentShape(Rectangle())
            .gesture(
                SpatialTapGesture()
                    .onEnded { val in
                        onTapPoint(val.location.x / max(1, w), val.location.y / max(1, h))
                    }
            )
            .simultaneousGesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { val in
                        guard mode == .annotation && (activeTool == .draw || activeTool == .rectangle || activeTool == .circle || activeTool == .arrow) && !pencilCanvasActive else { return }
                        let pt = NormPoint(x: max(0, min(1, val.location.x / max(1, w))), y: max(0, min(1, val.location.y / max(1, h))))
                        dragPoints.append(pt)
                    }
                    .onEnded { _ in
                        guard dragPoints.count >= 2 else { dragPoints = []; return }
                        let rect = NormRect(
                            left: dragPoints.map(\.x).min() ?? 0,
                            top: dragPoints.map(\.y).min() ?? 0,
                            right: dragPoints.map(\.x).max() ?? 1,
                            bottom: dragPoints.map(\.y).max() ?? 1
                        )
                        onDragShape(rect, dragPoints)
                        dragPoints = []
                    }
            )
        }
        .aspectRatio(pageAspect, contentMode: .fit)
        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.08), radius: 3, y: 1)
    }
}

struct PencilKitOverlay: UIViewRepresentable {
    @Binding var drawing: PKDrawing
    func makeUIView(context: Context) -> PKCanvasView {
        let canvas = PKCanvasView()
        canvas.backgroundColor = .clear
        canvas.isOpaque = false
        canvas.drawingPolicy = .anyInput
        canvas.tool = PKInkingTool(.pen, color: .systemBlue, width: 3)
        canvas.drawing = drawing
        return canvas
    }
    func updateUIView(_ uiView: PKCanvasView, context: Context) {
        if uiView.drawing != drawing {
            uiView.drawing = drawing
        }
    }
}

// MARK: - Screen 15: PDF Search

struct PdfMobileSearchView: View {
    let doc: OpenedDocument
    let pdfDocument: PDFDocument?
    @Binding var query: String
    let results: [PdfSearchMatch]
    let activeIndex: Int
    let colors: ClearOfficeColors
    let onPrev: () -> Void
    let onNext: () -> Void
    let onSelect: (Int) -> Void
    let onClose: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onClose) {
                    Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 40, height: 40)
                }.buttonStyle(.plain)

                HStack(spacing: 6) {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted)
                    TextField("Search in PDF...", text: $query)
                        .font(.system(size: 14))
                        .foregroundColor(colors.onSurface)
                    Text(results.isEmpty ? "0 / 0" : "\(activeIndex + 1) / \(results.count)")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.onSurfaceMuted)
                }
                .padding(.horizontal, 10)
                .frame(height: 36)
                .background(colors.surfaceSecondary)
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border, lineWidth: 1))

                Button(action: onPrev) { Image(systemName: "chevron.up").frame(width: 32, height: 32) }.disabled(results.isEmpty)
                Button(action: onNext) { Image(systemName: "chevron.down").frame(width: 32, height: 32) }.disabled(results.isEmpty)
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if let match = results.indices.contains(activeIndex) ? results[activeIndex] : nil,
               let page = pdfDocument?.page(at: match.pageIndex) {
                ZStack(alignment: .topTrailing) {
                    Image(uiImage: page.thumbnail(of: CGSize(width: 600, height: 220), for: .mediaBox))
                        .resizable()
                        .scaledToFit()
                        .frame(maxWidth: .infinity, maxHeight: 170)
                        .background(Color.white)
                    Text("p. \(match.pageIndex + 1)")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .padding(6)
                        .background(colors.surface)
                        .cornerRadius(4)
                        .padding(8)
                }
                .padding(12)
            }

            VStack(spacing: 0) {
                HStack {
                    Text(query.isEmpty ? "Enter text to search" : "\(results.count) matches in \(doc.displayName)")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(colors.onSurface)
                        .lineLimit(1)
                    Spacer()
                    if !results.isEmpty {
                        Text("Tap to jump").font(.system(size: 11, weight: .medium)).foregroundColor(colors.accent)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                Rectangle().fill(colors.border).frame(height: 1)

                List(Array(results.enumerated()), id: \.element.id) { idx, match in
                    let active = idx == activeIndex
                    Button { onSelect(idx) } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text(active ? "\(match.headingContext) (Active)" : match.headingContext)
                                    .font(.system(size: 11, weight: .medium))
                                    .foregroundColor(active ? colors.onAccentContainer : colors.onSurfaceMuted)
                                Spacer()
                                Text("Page \(match.pageIndex + 1)")
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundColor(active ? colors.onAccentContainer : colors.onSurfaceMuted)
                            }
                            Text(match.snippet)
                                .font(.system(size: 14))
                                .foregroundColor(active ? colors.onAccentContainer : colors.onSurface)
                        }
                        .padding(.vertical, 4)
                    }
                    .listRowBackground(active ? colors.accentContainer : colors.surface)
                }
                .listStyle(.plain)
            }
            .background(colors.surface)
            .cornerRadius(16)
        }
        .background(colors.appBackground)
    }
}

struct PdfContentsDrawerView: View {
    let pageCount: Int
    let currentPage: Int
    let outline: [PdfOutlineNode]
    let bookmarks: [Int]
    let annotations: [PdfAnnotationItem]
    let colors: ClearOfficeColors
    let onSelectPage: (Int) -> Void

    @State private var tab = 0

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Contents", selection: $tab) {
                    Text("Pages").tag(0)
                    Text("Outline").tag(1)
                    Text("Bookmarks").tag(2)
                    Text("Notes").tag(3)
                }
                .pickerStyle(.segmented)
                .padding()

                List {
                    if tab == 0 {
                        ForEach(1...pageCount, id: \.self) { p in
                            Button { onSelectPage(p) } label: {
                                HStack {
                                    Text("Page \(p)")
                                    Spacer()
                                    if p == currentPage { Image(systemName: "checkmark").foregroundColor(colors.accent) }
                                }
                            }
                        }
                    } else if tab == 1 {
                        ForEach(outline) { node in
                            Button { onSelectPage(node.pageIndex + 1) } label: {
                                HStack {
                                    Text(node.title).padding(.leading, CGFloat(node.depth * 12))
                                    Spacer()
                                    Text("p. \(node.pageIndex + 1)").foregroundColor(colors.accent)
                                }
                            }
                        }
                    } else if tab == 2 {
                        ForEach(bookmarks, id: \.self) { p in
                            Button { onSelectPage(p) } label: { Text("Bookmarked Page \(p)") }
                        }
                    } else {
                        ForEach(annotations) { anno in
                            Button { onSelectPage(anno.pageIndex + 1) } label: {
                                VStack(alignment: .leading) {
                                    Text(anno.tool.rawValue).font(.headline)
                                    if !anno.textContent.isEmpty { Text(anno.textContent).font(.caption) }
                                }
                            }
                        }
                    }
                }
                .listStyle(.plain)
            }
            .navigationTitle("Document Contents")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

struct PdfExportFile: FileDocument {
    static var readableContentTypes: [UTType] { [.pdf] }
    let data: Data

    init(url: URL, engine: ApplePdfEngine, annotations: [PdfAnnotationItem], textEdits: [PdfTextEditItem]) {
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("export_\(UUID().uuidString).pdf")
        _ = engine.saveModifiedPdf(sourceURL: url, destinationURL: tmp, annotations: annotations, textEdits: textEdits)
        self.data = (try? Data(contentsOf: tmp)) ?? (try? Data(contentsOf: url)) ?? Data()
        try? FileManager.default.removeItem(at: tmp)
    }

    init(configuration: ReadConfiguration) throws {
        self.data = configuration.file.regularFileContents ?? Data()
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}
