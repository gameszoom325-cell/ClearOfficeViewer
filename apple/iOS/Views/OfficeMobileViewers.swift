import SwiftUI
import UIKit
import ClearOfficeCore

// MARK: - Screen 6: Word Document Viewer (iOS)

struct WordMobileViewerView: View {
    let doc: OpenedDocument
    let initialPage: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onBack: () -> Void

    @State private var loaded: WordDocumentModel? = nil
    @State private var currentPage = 1
    @State private var zoomScale: CGFloat = 1.0
    @State private var readingMode = true
    @State private var searchOpen = false
    @State private var searchQuery = ""

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 40, height: 40)
                }.buttonStyle(.plain)

                VStack(alignment: .leading, spacing: 1) {
                    Text(doc.displayName).font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurface).lineLimit(1)
                    Text("\(loaded?.formatLabel ?? "DOCX") · Page \(currentPage) of \(loaded?.pageCount ?? 1)")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.docInk)
                }
                Spacer()

                Button { searchOpen.toggle() } label: {
                    Image(systemName: "magnifyingglass").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)

                Button { readingMode.toggle() } label: {
                    Image(systemName: "book.pages")
                        .foregroundColor(readingMode ? colors.accent : colors.onSurfaceMuted)
                        .frame(width: 36, height: 36)
                        .background(readingMode ? colors.accentContainer : Color.clear)
                        .cornerRadius(8)
                }.buttonStyle(.plain)
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if searchOpen {
                MobileInlineSearchField(query: $searchQuery, placeholder: "Find in Word document...", colors: colors) {
                    searchQuery = ""; searchOpen = false
                }
            }

            if let m = loaded {
                let pageBlocks = m.pages[min(max(0, currentPage - 1), m.pages.count - 1)]
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(doc.displayName.uppercased())
                                .font(.system(size: 11, weight: .medium))
                                .foregroundColor(colors.docInk)
                            Rectangle().fill(colors.docInk).frame(height: 2)
                        }

                        ForEach(pageBlocks) { block in
                            switch block {
                            case .heading(_, let level, let text):
                                let size: CGFloat = level == 1 ? 22 : (level == 2 ? 18 : 16)
                                Text(text)
                                    .font(.system(size: size * zoomScale, weight: .semibold))
                                    .foregroundColor(colors.onSurface)
                                    .textSelection(.enabled)
                            case .paragraph(_, let text, let bold, let italic, let bullet):
                                Text(bullet ? "•  \(text)" : text)
                                    .font(.system(size: 14 * zoomScale, weight: bold ? .semibold : .regular))
                                    .italic(italic)
                                    .foregroundColor(colors.onSurface)
                                    .padding(.leading, bullet ? 8 : 0)
                                    .textSelection(.enabled)
                            case .table(_, let headers, let rows):
                                WordMobileTableView(headers: headers, rows: rows, zoom: zoomScale, colors: colors)
                            case .image(_, let name, let data):
                                if let ui = UIImage(data: data) {
                                    Image(uiImage: ui)
                                        .resizable()
                                        .scaledToFit()
                                        .frame(maxHeight: 220)
                                        .accessibilityLabel(name)
                                }
                            }
                        }
                    }
                    .padding(readingMode ? 20 : 24)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(colors.surface)
                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
                    .padding(readingMode ? 12 : 16)
                }
                .gesture(
                    MagnificationGesture()
                        .onChanged { val in
                            zoomScale = max(0.75, min(2.0, val))
                        }
                )
            } else {
                ProgressView("Loading Word document...")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            Rectangle().fill(colors.border).frame(height: 1)
            HStack {
                HStack(spacing: 4) {
                    Button { if currentPage > 1 { currentPage -= 1 } } label: { Image(systemName: "chevron.left").frame(width: 32, height: 32) }.disabled(currentPage <= 1)
                    Text("\(currentPage) / \(loaded?.pageCount ?? 1)").font(.system(size: 12, weight: .medium, design: .monospaced))
                    Button { if currentPage < (loaded?.pageCount ?? 1) { currentPage += 1 } } label: { Image(systemName: "chevron.right").frame(width: 32, height: 32) }.disabled(currentPage >= (loaded?.pageCount ?? 1))
                }
                Spacer()
                HStack(spacing: 8) {
                    Button { zoomScale = max(0.75, zoomScale - 0.15) } label: {
                        Image(systemName: "minus").frame(width: 30, height: 30).overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border))
                    }
                    Text("\(Int(zoomScale * 100))%").font(.system(size: 12, weight: .medium, design: .monospaced))
                    Button { zoomScale = min(2.0, zoomScale + 0.15) } label: {
                        Image(systemName: "plus").frame(width: 30, height: 30).overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border))
                    }
                }
            }
            .padding(.horizontal, 16)
            .frame(height: 54)
            .background(colors.surface)
        }
        .background(colors.appBackground)
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let res = WordEngine.load(url: doc.workingURL, displayName: doc.displayName)
                DispatchQueue.main.async {
                    loaded = res
                    currentPage = min(max(1, initialPage), res.pageCount)
                    model.updateProgress(documentKey: doc.documentKey, pageOrSlide: currentPage, total: res.pageCount)
                }
            }
        }
        .onChange(of: currentPage) { p in
            model.updateProgress(documentKey: doc.documentKey, pageOrSlide: p, total: loaded?.pageCount ?? 1)
        }
    }
}

private struct WordMobileTableView: View {
    let headers: [String]
    let rows: [[String]]
    let zoom: CGFloat
    let colors: ClearOfficeColors

    var body: some View {
        VStack(spacing: 0) {
            if !headers.isEmpty {
                HStack {
                    ForEach(Array(headers.enumerated()), id: \.offset) { _, h in
                        Text(h).font(.system(size: 11 * zoom, weight: .semibold)).foregroundColor(colors.onSurface).frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(.horizontal, 10).padding(.vertical, 8)
                .background(colors.surfaceSecondary)
                Rectangle().fill(colors.border).frame(height: 1)
            }
            ForEach(Array(rows.enumerated()), id: \.offset) { rIdx, row in
                HStack {
                    ForEach(0..<max(headers.count, row.count), id: \.self) { cIdx in
                        Text(cIdx < row.count ? row[cIdx] : "")
                            .font(.system(size: 12 * zoom))
                            .foregroundColor(colors.onSurface)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(.horizontal, 10).padding(.vertical, 8)
                if rIdx < rows.count - 1 {
                    Rectangle().fill(colors.border).frame(height: 1)
                }
            }
        }
        .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border, lineWidth: 1))
    }
}

// MARK: - Screen 7: PowerPoint Viewer (iOS)

struct PowerPointMobileViewerView: View {
    let doc: OpenedDocument
    let initialSlide: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onBack: () -> Void

    @State private var loaded: PresentationModel? = nil
    @State private var currentSlide = 1
    @State private var isPresenting = false
    @State private var showNotes = false
    @State private var zoomScale: CGFloat = 1.0

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 40, height: 40)
                }.buttonStyle(.plain)

                VStack(alignment: .leading, spacing: 1) {
                    Text(doc.displayName).font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurface).lineLimit(1)
                    Text("Slide \(currentSlide) of \(loaded?.slideCount ?? 1)")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.pptInk)
                }
                Spacer()

                Button { isPresenting = true } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "play.display")
                        Text("Present").font(.system(size: 11, weight: .medium))
                    }
                    .foregroundColor(colors.onAccent)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(colors.accent)
                    .cornerRadius(6)
                }.buttonStyle(.plain)

                Button { showNotes.toggle() } label: {
                    Image(systemName: "note.text").foregroundColor(colors.onSurfaceMuted).frame(width: 36, height: 36)
                }.buttonStyle(.plain)
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if let m = loaded {
                let slide = m.slides[min(max(0, currentSlide - 1), m.slides.count - 1)]
                VStack(spacing: 16) {
                    Spacer()
                    SlideCardView(slide: slide, totalSlides: m.slideCount, fileName: doc.displayName, colors: colors)
                        .scaleEffect(zoomScale)
                        .gesture(
                            DragGesture(minimumDistance: 35)
                                .onEnded { val in
                                    if val.translation.width < -50 && currentSlide < m.slideCount { currentSlide += 1 }
                                    else if val.translation.width > 50 && currentSlide > 1 { currentSlide -= 1 }
                                }
                        )
                    Spacer()

                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Slides").font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurfaceMuted)
                            Spacer()
                            Text("\(m.slideCount) total").font(.system(size: 12, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                        }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(Array(m.slides.enumerated()), id: \.offset) { idx, s in
                                    let active = (idx + 1) == currentSlide
                                    Button { currentSlide = idx + 1 } label: {
                                        VStack(alignment: .leading, spacing: 4) {
                                            Text("\(idx + 1)").font(.system(size: 11, design: .monospaced)).foregroundColor(active ? colors.accent : colors.onSurfaceMuted)
                                            Text(s.title).font(.system(size: 11, weight: .medium)).foregroundColor(colors.onSurface).lineLimit(1)
                                        }
                                        .padding(6)
                                        .frame(width: 96, height: 54, alignment: .topLeading)
                                        .background(colors.surface)
                                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(active ? colors.accent : colors.border, lineWidth: active ? 2 : 1))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                }
                .padding(14)
            } else {
                ProgressView("Loading presentation...")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            Rectangle().fill(colors.border).frame(height: 1)
            HStack {
                HStack(spacing: 6) {
                    Image(systemName: "rectangle.stack")
                    Text("Slides").font(.system(size: 12, weight: .medium))
                }.foregroundColor(colors.onSurface)
                Spacer()
                HStack(spacing: 6) {
                    Button { if currentSlide > 1 { currentSlide -= 1 } } label: { Image(systemName: "chevron.left").frame(width: 32, height: 32) }.disabled(currentSlide <= 1)
                    Text("\(currentSlide) / \(loaded?.slideCount ?? 1)")
                        .font(.system(size: 12, weight: .medium, design: .monospaced))
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(colors.surfaceSecondary)
                        .overlay(RoundedRectangle(cornerRadius: 6).stroke(colors.border))
                    Button { if currentSlide < (loaded?.slideCount ?? 1) { currentSlide += 1 } } label: { Image(systemName: "chevron.right").frame(width: 32, height: 32) }.disabled(currentSlide >= (loaded?.slideCount ?? 1))
                }
                Spacer()
                Button(zoomScale <= 1.02 ? "Fit" : "\(Int(zoomScale * 100))%") {
                    zoomScale = zoomScale < 1.2 ? 1.35 : 1.0
                }.font(.system(size: 12, weight: .medium, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
            }
            .padding(.horizontal, 16)
            .frame(height: 54)
            .background(colors.surface)
        }
        .background(colors.appBackground)
        .fullScreenCover(isPresented: $isPresenting) {
            if let m = loaded {
                let slide = m.slides[min(max(0, currentSlide - 1), m.slides.count - 1)]
                ZStack {
                    Color(hex: 0x111214).ignoresSafeArea()
                    SlideCardView(slide: slide, totalSlides: m.slideCount, fileName: doc.displayName, colors: colors)
                        .padding(16)
                    VStack {
                        HStack {
                            Spacer()
                            Button { isPresenting = false } label: {
                                Image(systemName: "xmark.circle.fill").font(.system(size: 28)).foregroundColor(.white)
                            }
                        }
                        .padding()
                        Spacer()
                        HStack(spacing: 28) {
                            Button { if currentSlide > 1 { currentSlide -= 1 } } label: {
                                Image(systemName: "chevron.left.circle.fill").font(.system(size: 36)).foregroundColor(.white)
                            }
                            Button { if currentSlide < m.slideCount { currentSlide += 1 } } label: {
                                Image(systemName: "chevron.right.circle.fill").font(.system(size: 36)).foregroundColor(.white)
                            }
                        }
                        .padding()
                    }
                }
            }
        }
        .alert("Speaker Notes", isPresented: $showNotes) {
            Button("Close", role: .cancel) {}
        } message: {
            let notes = loaded?.slides[min(max(0, currentSlide - 1), (loaded?.slides.count ?? 1) - 1)].notes ?? ""
            Text(notes.isEmpty ? "No speaker notes for this slide." : notes)
        }
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let m = PowerPointEngine.load(url: doc.workingURL, displayName: doc.displayName)
                DispatchQueue.main.async {
                    loaded = m
                    currentSlide = min(max(1, initialSlide), m.slideCount)
                    model.updateProgress(documentKey: doc.documentKey, pageOrSlide: currentSlide, total: m.slideCount)
                }
            }
        }
        .onChange(of: currentSlide) { s in
            model.updateProgress(documentKey: doc.documentKey, pageOrSlide: s, total: loaded?.slideCount ?? 1)
        }
    }
}

private struct SlideCardView: View {
    let slide: SlidePageModel
    let totalSlides: Int
    let fileName: String
    let colors: ClearOfficeColors

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(slide.headerLabel.uppercased()).font(.system(size: 11, weight: .medium)).foregroundColor(colors.pptInk)
                Spacer()
                Text(String(format: "%02d", slide.slideNumber)).font(.system(size: 12, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
            }
            Rectangle().fill(colors.border).frame(height: 1)

            HStack(alignment: .center, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(slide.title).font(.system(size: 17, weight: .semibold)).foregroundColor(colors.onSurface).lineLimit(2)
                    ForEach(Array(slide.bodyParagraphs.prefix(4).enumerated()), id: \.offset) { _, p in
                        Text(p).font(.system(size: 12)).foregroundColor(colors.onSurfaceMuted).lineLimit(2)
                    }
                }
                Spacer()
                if let val = slide.calloutValue {
                    VStack(spacing: 2) {
                        Text(val).font(.system(size: 20, weight: .bold)).foregroundColor(colors.accent)
                        if let cap = slide.calloutCaption {
                            Text(cap).font(.system(size: 10, weight: .medium)).foregroundColor(colors.onSurfaceMuted)
                        }
                    }
                    .padding(10)
                    .background(colors.surfaceSecondary)
                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(colors.border))
                }
            }

            if let firstImg = slide.images.first, let ui = UIImage(data: firstImg) {
                Image(uiImage: ui).resizable().scaledToFit().frame(maxHeight: 80)
            }

            Spacer()
            Rectangle().fill(colors.border).frame(height: 1)
            HStack {
                Text(fileName).font(.system(size: 11)).foregroundColor(colors.onSurfaceMuted).lineLimit(1)
                Spacer()
                Text("\(slide.slideNumber) / \(totalSlides)").font(.system(size: 11, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
            }
        }
        .padding(14)
        .aspectRatio(16.0 / 9.0, contentMode: .fit)
        .background(colors.surface)
        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.08), radius: 3, y: 1)
    }
}

// MARK: - Screen 8: Excel Spreadsheet Viewer (iOS)

struct SpreadsheetMobileViewerView: View {
    let doc: OpenedDocument
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors
    let onBack: () -> Void

    @State private var workbook: WorkbookModel? = nil
    @State private var activeSheetIdx = 0
    @State private var selectedCoord = CellCoordinate(0, 0)
    @State private var zoomScale: CGFloat = 1.0

    var body: some View {
        let sheet = workbook?.sheets[min(max(0, activeSheetIdx), max(0, (workbook?.sheets.count ?? 1) - 1))]
        let activeCell = sheet?.cellAt(row: selectedCoord.row, col: selectedCoord.col)
        let ref = "\(SpreadsheetEngine.columnLabel(for: selectedCoord.col))\(selectedCoord.row + 1)"

        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onBack) {
                    Image(systemName: "arrow.left").foregroundColor(colors.onSurface).frame(width: 40, height: 40)
                }.buttonStyle(.plain)

                VStack(alignment: .leading, spacing: 1) {
                    Text(doc.displayName).font(.system(size: 14, weight: .medium)).foregroundColor(colors.onSurface).lineLimit(1)
                    Text("\(workbook?.formatLabel ?? "XLSX") · \(workbook?.sheets.count ?? 1) sheets · \(Int(zoomScale * 100))%")
                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                        .foregroundColor(colors.xlsInk)
                }
                Spacer()
                Button("\(Int(zoomScale * 100))%") {
                    zoomScale = zoomScale < 1.15 ? 1.25 : (zoomScale < 1.4 ? 1.5 : 1.0)
                }.font(.system(size: 12, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
            }
            .padding(.horizontal, 8)
            .frame(height: 56)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            // Formula bar
            HStack(spacing: 8) {
                Text(ref)
                    .font(.system(size: 12, weight: .medium, design: .monospaced))
                    .padding(.horizontal, 8).padding(.vertical, 2)
                    .background(colors.surfaceSecondary)
                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border))
                Text("fx").font(.system(size: 12, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                Text(activeCell?.formula ?? activeCell?.displayValue ?? "(empty)")
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundColor(colors.onSurface)
                    .lineLimit(1)
                Spacer()
            }
            .padding(.horizontal, 12).padding(.vertical, 8)
            .background(colors.surface)
            Rectangle().fill(colors.border).frame(height: 1)

            if let sheet {
                let cols = min(40, max(4, sheet.colCount))
                let rows = min(500, max(10, sheet.rowCount))
                let colW: CGFloat = 100 * zoomScale
                let rowH: CGFloat = 34 * zoomScale

                ScrollView([.horizontal, .vertical]) {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        // Header Row
                        HStack(spacing: 0) {
                            Text("")
                                .frame(width: 40 * zoomScale, height: rowH)
                                .background(colors.surfaceSecondary)
                                .border(colors.border, width: 0.5)
                            ForEach(0..<cols, id: \.self) { c in
                                let selCol = c == selectedCoord.col
                                Text(SpreadsheetEngine.columnLabel(for: c))
                                    .font(.system(size: 12 * zoomScale, weight: .medium, design: .monospaced))
                                    .foregroundColor(selCol ? colors.xlsInk : colors.onSurfaceMuted)
                                    .frame(width: colW, height: rowH)
                                    .background(selCol ? colors.xlsTint : colors.surfaceSecondary)
                                    .border(colors.border, width: 0.5)
                            }
                        }

                        ForEach(0..<rows, id: \.self) { r in
                            let selRow = r == selectedCoord.row
                            HStack(spacing: 0) {
                                Text("\(r + 1)")
                                    .font(.system(size: 11 * zoomScale, design: .monospaced))
                                    .foregroundColor(selRow ? colors.xlsInk : colors.onSurfaceMuted)
                                    .frame(width: 40 * zoomScale, height: rowH)
                                    .background(selRow ? colors.xlsTint : colors.surfaceSecondary)
                                    .border(colors.border, width: 0.5)

                                ForEach(0..<cols, id: \.self) { c in
                                    let cell = sheet.cellAt(row: r, col: c)
                                    let active = selRow && c == selectedCoord.col
                                    Text(cell?.displayValue ?? "")
                                        .font(.system(size: 12 * zoomScale, weight: (r == 0 || active) ? .semibold : .regular))
                                        .foregroundColor(active ? colors.xlsInk : colors.onSurface)
                                        .lineLimit(1)
                                        .padding(.horizontal, 6)
                                        .frame(width: colW, height: rowH, alignment: cell?.isNumeric == true ? .trailing : .leading)
                                        .background(active ? colors.xlsTint : colors.surface)
                                        .border(active ? colors.xlsInk : colors.border, width: active ? 2 : 0.5)
                                        .onTapGesture {
                                            selectedCoord = CellCoordinate(r, c)
                                        }
                                }
                            }
                        }
                    }
                }
                .background(colors.surface)
            } else {
                ProgressView("Loading workbook...")
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            // Bottom Sheet Tabs + Aggregates
            Rectangle().fill(colors.border).frame(height: 1)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(Array((workbook?.sheets ?? []).enumerated()), id: \.offset) { idx, sh in
                        let active = idx == activeSheetIdx
                        Button {
                            activeSheetIdx = idx
                            selectedCoord = CellCoordinate(0, 0)
                        } label: {
                            Text(sh.name)
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(active ? colors.xlsInk : colors.onSurfaceMuted)
                                .padding(.horizontal, 12).padding(.vertical, 8)
                                .overlay(Rectangle().fill(active ? colors.xlsInk : Color.clear).frame(height: 2), alignment: .bottom)
                        }.buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 8)
            }
            .background(colors.surface)

            Rectangle().fill(colors.border).frame(height: 1)
            let nums = (0..<(sheet?.rowCount ?? 0)).compactMap { sheet?.cellAt(row: $0, col: selectedCoord.col)?.numericValue }
            HStack {
                Text(nums.isEmpty ? "ROWS: \(sheet?.rowCount ?? 0)" : String(format: "SUM: %,.2f", nums.reduce(0, +)))
                Spacer()
                Text(nums.isEmpty ? "COLS: \(sheet?.colCount ?? 0)" : String(format: "AVG: %,.2f", nums.reduce(0, +) / Double(nums.count)))
            }
            .font(.system(size: 11, design: .monospaced))
            .foregroundColor(colors.onSurfaceMuted)
            .padding(.horizontal, 16)
            .frame(height: 36)
            .background(colors.surfaceSecondary)
        }
        .background(colors.appBackground)
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let wb = SpreadsheetEngine.load(url: doc.workingURL, displayName: doc.displayName)
                DispatchQueue.main.async {
                    workbook = wb
                    let firstName = wb.sheets.first?.name ?? "Sheet1"
                    model.updateProgress(documentKey: doc.documentKey, pageOrSlide: 1, total: wb.sheets.count, extra: "Sheet: \(firstName)")
                }
            }
        }
    }
}

// MARK: - Screen 10: Image Viewer (iOS Dark Theater)

struct ImageMobileViewerView: View {
    let doc: OpenedDocument
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let onBack: () -> Void

    @State private var loaded: LoadedImageModel? = nil
    @State private var zoomScale: CGFloat = 1.0
    @State private var rotationDeg: Double = 0
    @State private var fullscreen = false
    @State private var showInfo = false

    private let bgDark = Color(hex: 0x202124)
    private let surfaceDark = Color(hex: 0x292A2D)
    private let borderDark = Color(hex: 0x3C4043)
    private let textPrimary = Color(hex: 0xE8EAED)
    private let textMuted = Color(hex: 0x9AA0A6)
    private let accentDark = Color(hex: 0x7BAAF7)
    private let accentContainerDark = Color(hex: 0x002E69)

    var body: some View {
        VStack(spacing: 0) {
            if !fullscreen {
                HStack(spacing: 4) {
                    Button(action: onBack) {
                        Image(systemName: "arrow.left").foregroundColor(textPrimary).frame(width: 40, height: 40)
                    }.buttonStyle(.plain)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(doc.displayName).font(.system(size: 14, weight: .medium)).foregroundColor(textPrimary).lineLimit(1)
                        if let img = loaded {
                            Text("\(img.widthPx) × \(img.heightPx) px · \(FormatHelpers.formatSize(img.sizeBytes))")
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundColor(textMuted)
                        }
                    }
                    Spacer()
                    Button { showInfo = true } label: {
                        Image(systemName: "info.circle").foregroundColor(textMuted).frame(width: 36, height: 36)
                    }.buttonStyle(.plain)
                }
                .padding(.horizontal, 8)
                .frame(height: 56)
                .background(surfaceDark)
                Rectangle().fill(borderDark).frame(height: 1)
            }

            ZStack {
                bgDark
                if let img = loaded {
                    Image(uiImage: UIImage(cgImage: img.cgImage))
                        .resizable()
                        .scaledToFit()
                        .scaleEffect(zoomScale)
                        .rotationEffect(.degrees(rotationDeg))
                        .padding(fullscreen ? 0 : 8)
                        .onTapGesture(count: 2) { zoomScale = zoomScale > 1.1 ? 1.0 : 2.0 }
                        .onTapGesture { if fullscreen { fullscreen = false } }
                        .gesture(MagnificationGesture().onChanged { zoomScale = max(0.5, min(5.0, $0)) })
                } else {
                    ProgressView().tint(accentDark)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            if !fullscreen {
                Rectangle().fill(borderDark).frame(height: 1)
                HStack {
                    Text("1 / 1").font(.system(size: 12, design: .monospaced)).foregroundColor(textMuted)
                    Spacer()
                    HStack(spacing: 12) {
                        Button { rotationDeg = (rotationDeg + 90).truncatingRemainder(dividingBy: 360) } label: {
                            Image(systemName: "rotate.right").foregroundColor(textPrimary)
                        }
                        Button { zoomScale = 1.0 } label: {
                            Image(systemName: "arrow.up.left.and.arrow.down.right")
                                .foregroundColor(accentDark)
                                .padding(6)
                                .background(accentContainerDark)
                                .cornerRadius(6)
                        }
                        Button("\(Int(zoomScale * 100))%") { fullscreen = true }
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundColor(textPrimary)
                    }
                }
                .padding(.horizontal, 16)
                .frame(height: 54)
                .background(surfaceDark)
            }
        }
        .background(bgDark.ignoresSafeArea())
        .alert("Image Info", isPresented: $showInfo) {
            Button("Close", role: .cancel) {}
        } message: {
            if let img = loaded {
                Text("\(doc.displayName)\n\(img.widthPx) × \(img.heightPx) px · \(img.formatLabel)\n\(img.cameraDescription ?? "")")
            }
        }
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let res = ImageEngine.load(url: doc.workingURL)
                DispatchQueue.main.async {
                    loaded = res
                    if let res {
                        model.updateProgress(documentKey: doc.documentKey, pageOrSlide: 1, total: 1, extra: "\(res.widthPx) × \(res.heightPx) px")
                    }
                }
            }
        }
    }
}
