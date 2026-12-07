import SwiftUI
import AppKit
import ClearOfficeCore

struct MacWordViewerView: View {
    let doc: OpenedDocument
    let initialPage: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var loaded: WordDocumentModel? = nil
    @State private var currentPage = 1
    @State private var zoomScale: CGFloat = 1.0
    @State private var searchQuery = ""

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Text("\(doc.displayName) — \(loaded?.formatLabel ?? "DOCX")")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(colors.onSurface)
                Spacer()
                TextField("Find in document...", text: $searchQuery)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 220)
                Button { zoomScale = max(0.75, zoomScale - 0.15) } label: { Image(systemName: "minus.magnifyingglass") }
                Text("\(Int(zoomScale * 100))%").font(.system(size: 12, design: .monospaced))
                Button { zoomScale = min(2.0, zoomScale + 0.15) } label: { Image(systemName: "plus.magnifyingglass") }
                Divider().frame(height: 16)
                Button { if currentPage > 1 { currentPage -= 1 } } label: { Image(systemName: "chevron.left") }.disabled(currentPage <= 1)
                Text("Page \(currentPage) / \(loaded?.pageCount ?? 1)").font(.system(size: 12, design: .monospaced))
                Button { if currentPage < (loaded?.pageCount ?? 1) { currentPage += 1 } } label: { Image(systemName: "chevron.right") }.disabled(currentPage >= (loaded?.pageCount ?? 1))
            }
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            if let m = loaded {
                let blocks = m.pages[min(max(0, currentPage - 1), m.pages.count - 1)]
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        ForEach(blocks) { blk in
                            switch blk {
                            case .heading(_, let level, let text):
                                Text(text).font(.system(size: (level == 1 ? 22 : (level == 2 ? 18 : 16)) * zoomScale, weight: .semibold)).textSelection(.enabled)
                            case .paragraph(_, let text, let bold, let italic, let bullet):
                                Text(bullet ? "•  \(text)" : text)
                                    .font(.system(size: 13 * zoomScale, weight: bold ? .semibold : .regular))
                                    .italic(italic)
                                    .padding(.leading, bullet ? 12 : 0)
                                    .textSelection(.enabled)
                            case .table(_, let headers, let rows):
                                VStack(spacing: 0) {
                                    HStack {
                                        ForEach(Array(headers.enumerated()), id: \.offset) { _, h in
                                            Text(h).font(.system(size: 12 * zoomScale, weight: .bold)).frame(maxWidth: .infinity, alignment: .leading)
                                        }
                                    }.padding(8).background(colors.appBackground)
                                    ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                                        Divider()
                                        HStack {
                                            ForEach(0..<max(headers.count, row.count), id: \.self) { idx in
                                                Text(idx < row.count ? row[idx] : "").font(.system(size: 12 * zoomScale)).frame(maxWidth: .infinity, alignment: .leading)
                                            }
                                        }.padding(8)
                                    }
                                }.overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                            case .image(_, let name, let data):
                                if let ns = NSImage(data: data) {
                                    Image(nsImage: ns).resizable().scaledToFit().frame(maxHeight: 280).accessibilityLabel(name)
                                }
                            }
                        }
                    }
                    .padding(40)
                    .frame(maxWidth: 740, alignment: .leading)
                    .background(colors.surface)
                    .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                    .padding(24)
                }
                .background(colors.canvasBackground)
            } else {
                ProgressView("Loading Word document...").frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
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
    }
}

struct MacPowerPointViewerView: View {
    let doc: OpenedDocument
    let initialSlide: Int
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var loaded: PresentationModel? = nil
    @State private var currentSlide = 1
    @State private var zoomScale: CGFloat = 1.0
    @State private var fullscreen = false

    var body: some View {
        VStack(spacing: 0) {
            if !fullscreen {
                HStack(spacing: 10) {
                    Text("\(doc.displayName) — Slide \(currentSlide) / \(loaded?.slideCount ?? 1)")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(colors.onSurface)
                    Spacer()
                    Button { if currentSlide > 1 { currentSlide -= 1 } } label: { Image(systemName: "chevron.left") }.disabled(currentSlide <= 1)
                    Button { if currentSlide < (loaded?.slideCount ?? 1) { currentSlide += 1 } } label: { Image(systemName: "chevron.right") }.disabled(currentSlide >= (loaded?.slideCount ?? 1))
                    Divider().frame(height: 16)
                    Button("Present (F5)") { fullscreen = true }
                        .buttonStyle(.borderedProminent)
                }
                .padding(.horizontal, 12)
                .frame(height: 40)
                .background(colors.toolbarBackground)
                Rectangle().fill(colors.border).frame(height: 1)
            }

            if let m = loaded {
                HStack(spacing: 0) {
                    if !fullscreen {
                        ScrollView {
                            LazyVStack(spacing: 10) {
                                ForEach(m.slides) { slide in
                                    let active = slide.slideNumber == currentSlide
                                    Button { currentSlide = slide.slideNumber } label: {
                                        VStack(alignment: .leading, spacing: 4) {
                                            Text("Slide \(slide.slideNumber)").font(.system(size: 11, design: .monospaced)).foregroundColor(active ? colors.accent : colors.onSurfaceMuted)
                                            Text(slide.title).font(.system(size: 12, weight: .semibold)).lineLimit(1)
                                        }
                                        .padding(8)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .background(active ? colors.accentContainer : colors.surface)
                                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(active ? colors.accent : colors.border))
                                    }.buttonStyle(.plain)
                                }
                            }.padding(10)
                        }
                        .frame(width: 220)
                        .background(colors.surface)
                        Rectangle().fill(colors.border).frame(width: 1)
                    }

                    let slide = m.slides[min(max(0, currentSlide - 1), m.slides.count - 1)]
                    ZStack {
                        (fullscreen ? Color.black : colors.canvasBackground)
                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                Text(slide.headerLabel.uppercased()).font(.system(size: 11, weight: .bold)).foregroundColor(colors.pptInk)
                                Spacer()
                                if fullscreen {
                                    Button("Exit Presentation") { fullscreen = false }
                                }
                            }
                            Divider()
                            Text(slide.title).font(.system(size: 24, weight: .bold)).foregroundColor(colors.onSurface)
                            ForEach(Array(slide.bodyParagraphs.enumerated()), id: \.offset) { _, p in
                                Text("• \(p)").font(.system(size: 15)).foregroundColor(colors.onSurface)
                            }
                            if let firstImg = slide.images.first, let ns = NSImage(data: firstImg) {
                                Image(nsImage: ns).resizable().scaledToFit().frame(maxHeight: 240)
                            }
                            Spacer()
                            Divider()
                            Text("Slide \(slide.slideNumber) of \(m.slideCount)").font(.system(size: 11, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                        }
                        .padding(28)
                        .aspectRatio(16.0 / 9.0, contentMode: .fit)
                        .frame(maxWidth: 920)
                        .background(colors.surface)
                        .overlay(Rectangle().stroke(colors.border, lineWidth: 1))
                        .padding(24)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else {
                ProgressView("Loading presentation...").frame(maxWidth: .infinity, maxHeight: .infinity)
            }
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

struct MacSpreadsheetViewerView: View {
    let doc: OpenedDocument
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var workbook: WorkbookModel? = nil
    @State private var activeSheet = 0
    @State private var selectedCoord = CellCoordinate(0, 0)
    @State private var zoomScale: CGFloat = 1.0

    var body: some View {
        let sheet = workbook?.sheets[min(max(0, activeSheet), max(0, (workbook?.sheets.count ?? 1) - 1))]
        let activeCell = sheet?.cellAt(row: selectedCoord.row, col: selectedCoord.col)

        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Text("\(SpreadsheetEngine.columnLabel(for: selectedCoord.col))\(selectedCoord.row + 1)")
                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                    .padding(.horizontal, 8).padding(.vertical, 3)
                    .background(colors.surfaceSecondary)
                    .overlay(RoundedRectangle(cornerRadius: 4).stroke(colors.border))
                Text("fx").font(.system(size: 12, design: .monospaced)).foregroundColor(colors.onSurfaceMuted)
                Text(activeCell?.formula ?? activeCell?.displayValue ?? "").font(.system(size: 12, design: .monospaced))
                Spacer()
                Button("-") { zoomScale = max(0.75, zoomScale - 0.15) }
                Text("\(Int(zoomScale * 100))%").font(.system(size: 12, design: .monospaced))
                Button("+") { zoomScale = min(1.8, zoomScale + 0.15) }
            }
            .padding(.horizontal, 12)
            .frame(height: 38)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            if let sheet {
                let cols = min(50, max(6, sheet.colCount))
                let rows = min(500, max(15, sheet.rowCount))
                ScrollView([.horizontal, .vertical]) {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        HStack(spacing: 0) {
                            Text("").frame(width: 44 * zoomScale, height: 28 * zoomScale).background(colors.surfaceSecondary).border(colors.border, width: 0.5)
                            ForEach(0..<cols, id: \.self) { c in
                                Text(SpreadsheetEngine.columnLabel(for: c))
                                    .font(.system(size: 11 * zoomScale, weight: .semibold, design: .monospaced))
                                    .frame(width: 110 * zoomScale, height: 28 * zoomScale)
                                    .background(c == selectedCoord.col ? colors.xlsTint : colors.surfaceSecondary)
                                    .border(colors.border, width: 0.5)
                            }
                        }
                        ForEach(0..<rows, id: \.self) { r in
                            HStack(spacing: 0) {
                                Text("\(r + 1)")
                                    .font(.system(size: 11 * zoomScale, design: .monospaced))
                                    .frame(width: 44 * zoomScale, height: 28 * zoomScale)
                                    .background(r == selectedCoord.row ? colors.xlsTint : colors.surfaceSecondary)
                                    .border(colors.border, width: 0.5)
                                ForEach(0..<cols, id: \.self) { c in
                                    let cell = sheet.cellAt(row: r, col: c)
                                    let sel = r == selectedCoord.row && c == selectedCoord.col
                                    Text(cell?.displayValue ?? "")
                                        .font(.system(size: 12 * zoomScale))
                                        .lineLimit(1)
                                        .padding(.horizontal, 6)
                                        .frame(width: 110 * zoomScale, height: 28 * zoomScale, alignment: cell?.isNumeric == true ? .trailing : .leading)
                                        .background(sel ? colors.xlsTint : colors.surface)
                                        .border(sel ? colors.xlsInk : colors.border, width: sel ? 2 : 0.5)
                                        .onTapGesture { selectedCoord = CellCoordinate(r, c) }
                                }
                            }
                        }
                    }
                }
                .background(colors.surface)
            } else {
                ProgressView("Loading workbook...").frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            Rectangle().fill(colors.border).frame(height: 1)
            HStack(spacing: 4) {
                ForEach(Array((workbook?.sheets ?? []).enumerated()), id: \.offset) { idx, s in
                    Button(s.name) { activeSheet = idx; selectedCoord = CellCoordinate(0, 0) }
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(idx == activeSheet ? colors.xlsTint : Color.clear)
                        .foregroundColor(idx == activeSheet ? colors.xlsInk : colors.onSurface)
                        .cornerRadius(4)
                }
                Spacer()
            }
            .padding(.horizontal, 10)
            .frame(height: 32)
            .background(colors.toolbarBackground)
        }
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let wb = SpreadsheetEngine.load(url: doc.workingURL, displayName: doc.displayName)
                DispatchQueue.main.async {
                    workbook = wb
                    model.updateProgress(documentKey: doc.documentKey, pageOrSlide: 1, total: wb.sheets.count, extra: "Sheet: \(wb.sheets.first?.name ?? "Sheet1")")
                }
            }
        }
    }
}

struct MacImageViewerView: View {
    let doc: OpenedDocument
    @ObservedObject var model: ClearOfficeWorkspaceModel
    let colors: ClearOfficeColors

    @State private var loaded: LoadedImageModel? = nil
    @State private var zoomScale: CGFloat = 1.0
    @State private var rotationDeg: Double = 0

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Text(doc.displayName).font(.system(size: 13, weight: .bold)).foregroundColor(colors.onSurface)
                if let img = loaded {
                    Text("\(img.widthPx) × \(img.heightPx) px · \(FormatHelpers.formatSize(img.sizeBytes))")
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(colors.onSurfaceMuted)
                }
                Spacer()
                Button { rotationDeg = (rotationDeg + 90).truncatingRemainder(dividingBy: 360) } label: { Image(systemName: "rotate.right") }
                Button("Fit") { zoomScale = 1.0 }
                Button("-") { zoomScale = max(0.25, zoomScale - 0.25) }
                Text("\(Int(zoomScale * 100))%").font(.system(size: 12, design: .monospaced))
                Button("+") { zoomScale = min(5.0, zoomScale + 0.25) }
            }
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(colors.toolbarBackground)
            Rectangle().fill(colors.border).frame(height: 1)

            ZStack {
                colors.canvasBackground
                if let img = loaded {
                    Image(nsImage: NSImage(cgImage: img.cgImage, size: NSSize(width: img.widthPx, height: img.heightPx)))
                        .resizable()
                        .scaledToFit()
                        .scaleEffect(zoomScale)
                        .rotationEffect(.degrees(rotationDeg))
                        .padding(24)
                } else {
                    ProgressView("Decoding image...")
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .onAppear {
            DispatchQueue.global(qos: .userInitiated).async {
                let img = ImageEngine.load(url: doc.workingURL)
                DispatchQueue.main.async {
                    loaded = img
                    if let img {
                        model.updateProgress(documentKey: doc.documentKey, pageOrSlide: 1, total: 1, extra: "\(img.widthPx) × \(img.heightPx) px")
                    }
                }
            }
        }
    }
}
