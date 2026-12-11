package com.clearoffice.viewer.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PdfEngine(private val context: Context) {

    private val renderLock = Any()
    // Byte-budgeted LRU cache (~44 MB in KB) so high-res pages stay crisp without OOM
    private val bitmapCache = object : LruCache<String, Bitmap>(44 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.allocationByteCount / 1024)
    }

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun openRenderer(file: File): PdfRendererHolder {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        return PdfRendererHolder(pfd, renderer)
    }

    fun clearBitmapCache() {
        bitmapCache.evictAll()
    }

    fun getPageAspectRatio(holder: PdfRendererHolder, pageIndex: Int): Float = synchronized(renderLock) {
        if (pageIndex < 0 || pageIndex >= holder.renderer.pageCount) return@synchronized 612f / 792f
        holder.renderer.openPage(pageIndex).use { page ->
            page.width.toFloat() / max(1, page.height).toFloat()
        }
    }

    fun renderPageBitmap(
        holder: PdfRendererHolder,
        pageIndex: Int,
        targetWidthPx: Int
    ): Bitmap? {
        // Bucket width to nearest 64px so pinch zooming reuses nearby cached bitmaps smoothly
        val bucketedWidth = ((targetWidthPx + 31) / 64) * 64
        val safeWidth = bucketedWidth.coerceIn(240, 3200)
        val cacheKey = "${holder.hashCode()}_p${pageIndex}_w$safeWidth"
        bitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        return synchronized(renderLock) {
            if (pageIndex < 0 || pageIndex >= holder.renderer.pageCount) return@synchronized null
            holder.renderer.openPage(pageIndex).use { page ->
                val aspect = page.height.toFloat() / max(1, page.width).toFloat()
                val targetHeight = max(1, (safeWidth * aspect).roundToInt()).coerceAtMost(4400)
                val bitmap = Bitmap.createBitmap(safeWidth, targetHeight, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmapCache.put(cacheKey, bitmap)
                bitmap
            }
        }
    }

    /**
     * Renders a razor-sharp cropped tile directly from vector PDF instructions for deep zoom (>= 2x),
     * avoiding multi-hundred-megabyte full-page bitmaps while keeping text crystal clear.
     */
    fun renderPageTileBitmap(
        holder: PdfRendererHolder,
        pageIndex: Int,
        virtualFullWidthPx: Int,
        normLeft: Float,
        normTop: Float,
        normRight: Float,
        normBottom: Float,
        maxTileDimPx: Int = 2048
    ): Bitmap? {
        val nW = (normRight - normLeft).coerceIn(0.02f, 1.0f)
        val nH = (normBottom - normTop).coerceIn(0.02f, 1.0f)
        return synchronized(renderLock) {
            if (pageIndex < 0 || pageIndex >= holder.renderer.pageCount) return@synchronized null
            holder.renderer.openPage(pageIndex).use { page ->
                val aspect = page.height.toFloat() / max(1, page.width).toFloat()
                val virtualFullH = virtualFullWidthPx * aspect
                var tileW = max(64, (virtualFullWidthPx * nW).roundToInt())
                var tileH = max(64, (virtualFullH * nH).roundToInt())
                if (tileW > maxTileDimPx || tileH > maxTileDimPx) {
                    val downScale = min(maxTileDimPx / tileW.toFloat(), maxTileDimPx / tileH.toFloat())
                    tileW = max(64, (tileW * downScale).roundToInt())
                    tileH = max(64, (tileH * downScale).roundToInt())
                }

                val scaleX = tileW / (page.width.toFloat() * nW)
                val scaleY = tileH / (page.height.toFloat() * nH)
                val matrix = Matrix().apply {
                    postTranslate(-normLeft * page.width.toFloat(), -normTop * page.height.toFloat())
                    postScale(scaleX, scaleY)
                }

                val bitmap = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }

    fun inspectDocument(file: File): Pair<LoadedPdfDocument, List<PdfAnnotationItem>> {
        val existingAnnotations = mutableListOf<PdfAnnotationItem>()
        PDDocument.load(file).use { doc ->
            val outlineNodes = mutableListOf<PdfOutlineNode>()
            val rootOutline = doc.documentCatalog?.documentOutline
            var child = rootOutline?.firstChild
            while (child != null) {
                collectOutline(doc, child, 0, outlineNodes)
                child = child.nextSibling
            }

            for (idx in 0 until doc.numberOfPages) {
                val page = doc.getPage(idx)
                existingAnnotations.addAll(readPageAnnotations(page, idx))
            }

            return LoadedPdfDocument(
                pageCount = doc.numberOfPages,
                outline = outlineNodes
            ) to existingAnnotations
        }
    }

    fun analyzePage(file: File, pageIndex: Int): PdfPageAnalysis {
        PDDocument.load(file).use { doc ->
            if (pageIndex < 0 || pageIndex >= doc.numberOfPages) {
                return PdfPageAnalysis(pageIndex, 612f, 792f, emptyList(), emptyList())
            }
            val page = doc.getPage(pageIndex)
            val mediaBox = page.cropBox ?: page.mediaBox ?: PDRectangle.LETTER
            val w = mediaBox.width.coerceAtLeast(1f)
            val h = mediaBox.height.coerceAtLeast(1f)

            val stripper = CoordinateTextStripper(pageIndex, w, h)
            stripper.startPage = pageIndex + 1
            stripper.endPage = pageIndex + 1
            stripper.getText(doc)

            val annos = readPageAnnotations(page, pageIndex)
            return PdfPageAnalysis(
                pageIndex = pageIndex,
                widthPt = w,
                heightPt = h,
                lines = stripper.collectedLines,
                existingAnnotations = annos
            )
        }
    }

    fun searchDocument(file: File, query: String): List<PdfSearchMatch> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val matches = mutableListOf<PdfSearchMatch>()
        PDDocument.load(file).use { doc ->
            for (pageIndex in 0 until doc.numberOfPages) {
                val page = doc.getPage(pageIndex)
                val box = page.cropBox ?: page.mediaBox ?: PDRectangle.LETTER
                val stripper = CoordinateTextStripper(pageIndex, box.width.coerceAtLeast(1f), box.height.coerceAtLeast(1f))
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                stripper.getText(doc)

                var lastHeading = "Page ${pageIndex + 1}"
                for (line in stripper.collectedLines) {
                    val lineText = line.text.trim()
                    if (lineText.length in 4..64 && !lineText.endsWith(".")) {
                        lastHeading = lineText
                    }
                    var searchFrom = 0
                    while (true) {
                        val hit = lineText.indexOf(trimmed, startIndex = searchFrom, ignoreCase = true)
                        if (hit < 0) break
                        val snippetStart = (hit - 28).coerceAtLeast(0)
                        val snippetEnd = (hit + trimmed.length + 38).coerceAtMost(lineText.length)
                        val prefix = if (snippetStart > 0) "..." else ""
                        val suffix = if (snippetEnd < lineText.length) "..." else ""
                        val rawSlice = lineText.substring(snippetStart, snippetEnd)
                        val snippet = "$prefix$rawSlice$suffix"
                        val offsetInSnippet = prefix.length + (hit - snippetStart)
                        val hitRect = findSubRectForSpan(line, hit, hit + trimmed.length)
                        matches.add(
                            PdfSearchMatch(
                                id = "m_${pageIndex}_${line.id}_$hit",
                                pageIndex = pageIndex,
                                lineId = line.id,
                                headingContext = lastHeading,
                                snippet = snippet,
                                matchStartInSnippet = offsetInSnippet,
                                matchEndInSnippet = offsetInSnippet + trimmed.length,
                                rect = hitRect
                            )
                        )
                        searchFrom = hit + trimmed.length.coerceAtLeast(1)
                    }
                }
            }
        }
        return matches
    }

    fun saveChangesToFile(
        sourceFile: File,
        outputFile: File,
        annotations: List<PdfAnnotationItem>,
        removedExistingNamesByPage: Map<Int, Set<String>>,
        textEdits: List<PdfTextEditItem>
    ) {
        val tempOut = File(outputFile.parentFile ?: context.cacheDir, "tmp_${UUID.randomUUID()}.pdf")
        PDDocument.load(sourceFile).use { doc ->
            val editsByPage = textEdits.groupBy { it.pageIndex }
            val annosByPage = annotations.groupBy { it.pageIndex }

            for (pageIndex in 0 until doc.numberOfPages) {
                val page = doc.getPage(pageIndex)
                val crop = page.cropBox ?: page.mediaBox ?: PDRectangle.LETTER
                val w = crop.width
                val h = crop.height

                // 1. Remove deleted existing annotations
                val removedNames = removedExistingNamesByPage[pageIndex].orEmpty()
                if (removedNames.isNotEmpty()) {
                    val currentAnnos = page.annotations.toMutableList()
                    currentAnnos.removeAll { it.annotationName in removedNames }
                    page.annotations = currentAnnos
                }

                // 2. Apply text edits & visual vector additions in content stream
                val pageEdits = editsByPage[pageIndex].orEmpty()
                val newAnnos = annosByPage[pageIndex].orEmpty().filter { it.existingPdfName == null }
                val inkOrFreeDrawAnnos = newAnnos.filter {
                    it.tool == AnnotationTool.FREE_TEXT || it.tool == AnnotationTool.DRAW
                }

                if (pageEdits.isNotEmpty() || inkOrFreeDrawAnnos.isNotEmpty()) {
                    PDPageContentStream(
                        doc,
                        page,
                        PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        for (edit in pageEdits) {
                            if (edit.kind == TextEditKind.REPLACE ||
                                edit.kind == TextEditKind.DELETE ||
                                edit.kind == TextEditKind.MOVE
                            ) {
                                val maskX = crop.lowerLeftX + edit.originalRect.left * w - 2f
                                val maskY = crop.lowerLeftY + (1f - edit.originalRect.bottom) * h - 2f
                                val maskW = (edit.originalRect.width * w) + 4f
                                val maskH = (edit.originalRect.height * h) + 4f
                                cs.setNonStrokingColor(255, 255, 255)
                                cs.addRect(maskX, maskY, maskW, maskH)
                                cs.fill()
                            }

                            if (edit.kind != TextEditKind.DELETE && edit.editedText.isNotBlank()) {
                                val rgb = argbToRgbInts(edit.colorArgb)
                                if (edit.isAddedAnnotationStyle) {
                                    val boxX = crop.lowerLeftX + edit.currentRect.left * w - 3f
                                    val boxY = crop.lowerLeftY + (1f - edit.currentRect.bottom) * h - 3f
                                    val boxW = max(90f, edit.currentRect.width * w + 8f)
                                    val boxH = max(edit.fontSizePt + 8f, edit.currentRect.height * h + 6f)
                                    cs.setNonStrokingColor(254, 240, 138)
                                    cs.addRect(boxX, boxY, boxW, boxH)
                                    cs.fill()
                                }
                                cs.setNonStrokingColor(rgb.first, rgb.second, rgb.third)
                                val safeText = toWinAnsiSafe(edit.editedText)
                                val lines = safeText.split("\n")
                                var lineY = crop.lowerLeftY + (1f - edit.currentRect.top) * h - edit.fontSizePt
                                val startX = crop.lowerLeftX + edit.currentRect.left * w
                                for (ln in lines) {
                                    cs.beginText()
                                    cs.setFont(PDType1Font.HELVETICA, edit.fontSizePt)
                                    cs.newLineAtOffset(startX, lineY)
                                    cs.showText(ln)
                                    cs.endText()
                                    lineY -= (edit.fontSizePt * 1.25f)
                                }
                            }
                        }

                        // Render added free-text / freehand ink visually into page content so all viewers display it identically
                        for (anno in newAnnos) {
                            val rgb = argbToRgbInts(anno.colorArgb)
                            if (anno.tool == AnnotationTool.FREE_TEXT && anno.textContent.isNotBlank()) {
                                val startX = crop.lowerLeftX + anno.rect.left * w
                                val baselineY = crop.lowerLeftY + (1f - anno.rect.top) * h - 11f
                                cs.setNonStrokingColor(rgb.first, rgb.second, rgb.third)
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, 11f)
                                cs.newLineAtOffset(startX, baselineY)
                                cs.showText(toWinAnsiSafe(anno.textContent.replace('\n', ' ')))
                                cs.endText()
                            } else if (anno.tool == AnnotationTool.DRAW && anno.points.size >= 2) {
                                cs.setStrokingColor(rgb.first, rgb.second, rgb.third)
                                cs.setLineWidth(2.0f)
                                val p0 = anno.points.first()
                                cs.moveTo(crop.lowerLeftX + p0.x * w, crop.lowerLeftY + (1f - p0.y) * h)
                                for (i in 1 until anno.points.size) {
                                    val pt = anno.points[i]
                                    cs.lineTo(crop.lowerLeftX + pt.x * w, crop.lowerLeftY + (1f - pt.y) * h)
                                }
                                cs.stroke()
                            }
                        }
                    }
                }

                // 3. Add PDF annotation objects (/Annots)
                if (newAnnos.isNotEmpty()) {
                    val pageAnnos = page.annotations.toMutableList()
                    for (anno in newAnnos) {
                        val pdRect = toPdRect(crop, anno.rect)
                        val pdColor = toPdColor(anno.colorArgb)
                        val created: PDAnnotation? = when (anno.tool) {
                            AnnotationTool.HIGHLIGHT -> PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
                                rectangle = pdRect
                                setQuadPoints(toQuadPoints(pdRect))
                                color = pdColor
                                contents = anno.textContent
                            }
                            AnnotationTool.UNDERLINE -> PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE).apply {
                                rectangle = pdRect
                                setQuadPoints(toQuadPoints(pdRect))
                                color = pdColor
                                contents = anno.textContent
                            }
                            AnnotationTool.STRIKEOUT -> PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT).apply {
                                rectangle = pdRect
                                setQuadPoints(toQuadPoints(pdRect))
                                color = pdColor
                                contents = anno.textContent
                            }
                            AnnotationTool.NOTE -> PDAnnotationText().apply {
                                rectangle = PDRectangle(pdRect.lowerLeftX, pdRect.upperRightY - 22f, 22f, 22f)
                                color = pdColor
                                contents = anno.textContent
                                titlePopup = "ClearOfficeViewer"
                            }
                            AnnotationTool.RECT -> PDAnnotationSquareCircle(PDAnnotationSquareCircle.SUB_TYPE_SQUARE).apply {
                                rectangle = pdRect
                                color = pdColor
                                borderStyle = PDBorderStyleDictionary().apply { width = 2f }
                            }
                            AnnotationTool.CIRCLE -> PDAnnotationSquareCircle(PDAnnotationSquareCircle.SUB_TYPE_CIRCLE).apply {
                                rectangle = pdRect
                                color = pdColor
                                borderStyle = PDBorderStyleDictionary().apply { width = 2f }
                            }
                            AnnotationTool.ARROW -> PDAnnotationLine().apply {
                                rectangle = pdRect
                                color = pdColor
                                val p1 = anno.points.firstOrNull() ?: NormPoint(anno.rect.left, anno.rect.bottom)
                                val p2 = anno.points.lastOrNull() ?: NormPoint(anno.rect.right, anno.rect.top)
                                setLine(
                                    floatArrayOf(
                                        crop.lowerLeftX + p1.x * w,
                                        crop.lowerLeftY + (1f - p1.y) * h,
                                        crop.lowerLeftX + p2.x * w,
                                        crop.lowerLeftY + (1f - p2.y) * h
                                    )
                                )
                                endPointEndingStyle = PDAnnotationLine.LE_OPEN_ARROW
                                borderStyle = PDBorderStyleDictionary().apply { width = 2f }
                            }
                            AnnotationTool.DRAW -> PDAnnotationMarkup().apply {
                                cosObject.setName(COSName.SUBTYPE, "Ink")
                                rectangle = pdRect
                                color = pdColor
                                val innerPath = COSArray()
                                anno.points.forEach { pt ->
                                    innerPath.add(COSFloat(crop.lowerLeftX + pt.x * w))
                                    innerPath.add(COSFloat(crop.lowerLeftY + (1f - pt.y) * h))
                                }
                                val outerInkList = COSArray().apply { add(innerPath) }
                                cosObject.setItem(COSName.INKLIST, outerInkList)
                            }
                            AnnotationTool.FREE_TEXT -> PDAnnotationText().apply {
                                rectangle = pdRect
                                color = pdColor
                                contents = anno.textContent
                                titlePopup = "Added text"
                            }
                            AnnotationTool.SELECT, AnnotationTool.ERASER -> null
                        }
                        if (created != null) {
                            created.annotationName = anno.id
                            pageAnnos.add(created)
                        }
                    }
                    page.annotations = pageAnnos
                }
            }
            doc.save(tempOut)
        }

        if (tempOut.exists()) {
            tempOut.copyTo(outputFile, overwrite = true)
            tempOut.delete()
            clearBitmapCache()
        }
    }

    private fun collectOutline(
        doc: PDDocument,
        item: PDOutlineItem,
        depth: Int,
        out: MutableList<PdfOutlineNode>
    ) {
        val pageIdx = resolveOutlinePage(doc, item)
        out.add(PdfOutlineNode(title = item.title ?: "Bookmark", pageIndex = pageIdx, depth = depth))
        var child = item.firstChild
        while (child != null) {
            collectOutline(doc, child, depth + 1, out)
            child = child.nextSibling
        }
    }

    private fun resolveOutlinePage(doc: PDDocument, item: PDOutlineItem): Int {
        return runCatching {
            val dest = item.destination ?: (item.action as? PDActionGoTo)?.destination
            if (dest is PDPageDestination) {
                val p = dest.page
                if (p != null) {
                    val idx = doc.pages.indexOf(p)
                    if (idx >= 0) return idx
                }
                val num = dest.retrievePageNumber()
                if (num >= 0) return num
            }
            0
        }.getOrDefault(0)
    }

    private fun readPageAnnotations(page: PDPage, pageIndex: Int): List<PdfAnnotationItem> {
        val crop = page.cropBox ?: page.mediaBox ?: PDRectangle.LETTER
        val w = crop.width.coerceAtLeast(1f)
        val h = crop.height.coerceAtLeast(1f)
        val dateFallback = SimpleDateFormat("MMM d", Locale.US).format(Date())

        return page.annotations.mapIndexedNotNull { idx, anno ->
            val r = anno.rectangle ?: return@mapIndexedNotNull null
            val norm = fromPdRect(crop, r)
            val colorArgb = pdColorToArgb(anno.color)
            val subType = anno.subtype ?: ""
            val tool = when {
                subType.equals("Highlight", true) -> AnnotationTool.HIGHLIGHT
                subType.equals("Underline", true) -> AnnotationTool.UNDERLINE
                subType.equals("StrikeOut", true) -> AnnotationTool.STRIKEOUT
                subType.equals("Text", true) -> AnnotationTool.NOTE
                subType.equals("FreeText", true) -> AnnotationTool.FREE_TEXT
                subType.equals("Ink", true) -> AnnotationTool.DRAW
                subType.equals("Square", true) -> AnnotationTool.RECT
                subType.equals("Circle", true) -> AnnotationTool.CIRCLE
                subType.equals("Line", true) -> AnnotationTool.ARROW
                else -> return@mapIndexedNotNull null
            }
            val nm = anno.annotationName ?: "pdf_existing_${pageIndex}_$idx"
            if (anno.annotationName == null) {
                anno.annotationName = nm
            }
            PdfAnnotationItem(
                id = nm,
                pageIndex = pageIndex,
                tool = tool,
                rect = norm,
                colorArgb = colorArgb,
                textContent = anno.contents ?: "",
                dateLabel = dateFallback,
                existingPdfName = nm
            )
        }
    }

    private fun toPdRect(crop: PDRectangle, norm: NormRect): PDRectangle {
        val x1 = crop.lowerLeftX + norm.left * crop.width
        val x2 = crop.lowerLeftX + norm.right * crop.width
        val yTop = crop.lowerLeftY + (1f - norm.top) * crop.height
        val yBottom = crop.lowerLeftY + (1f - norm.bottom) * crop.height
        return PDRectangle(min(x1, x2), min(yTop, yBottom), max(6f, abs(x2 - x1)), max(6f, abs(yTop - yBottom)))
    }

    private fun fromPdRect(crop: PDRectangle, rect: PDRectangle): NormRect {
        val left = ((rect.lowerLeftX - crop.lowerLeftX) / crop.width).coerceIn(0f, 1f)
        val right = ((rect.upperRightX - crop.lowerLeftX) / crop.width).coerceIn(0f, 1f)
        val top = (1f - (rect.upperRightY - crop.lowerLeftY) / crop.height).coerceIn(0f, 1f)
        val bottom = (1f - (rect.lowerLeftY - crop.lowerLeftY) / crop.height).coerceIn(0f, 1f)
        return NormRect(min(left, right), min(top, bottom), max(left, right), max(top, bottom))
    }

    private fun toQuadPoints(r: PDRectangle): FloatArray {
        return floatArrayOf(
            r.lowerLeftX, r.upperRightY,
            r.upperRightX, r.upperRightY,
            r.lowerLeftX, r.lowerLeftY,
            r.upperRightX, r.lowerLeftY
        )
    }

    private fun toPdColor(argb: Long): PDColor {
        val c = argb.toInt()
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return PDColor(floatArrayOf(r, g, b), PDDeviceRGB.INSTANCE)
    }

    private fun pdColorToArgb(pdColor: PDColor?): Long {
        val comps = pdColor?.components ?: return 0xFFFEF08AL
        return if (comps.size >= 3) {
            val r = (comps[0].coerceIn(0f, 1f) * 255).roundToInt()
            val g = (comps[1].coerceIn(0f, 1f) * 255).roundToInt()
            val b = (comps[2].coerceIn(0f, 1f) * 255).roundToInt()
            (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
        } else {
            0xFFFEF08AL
        }
    }

    private fun argbToRgbInts(argb: Long): Triple<Int, Int, Int> {
        val c = argb.toInt()
        return Triple((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
    }

    private fun toWinAnsiSafe(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '\u2014', '\u2013' -> sb.append('-')
                '\u2018', '\u2019' -> sb.append('\'')
                '\u201C', '\u201D' -> sb.append('"')
                '\u2022' -> sb.append('*')
                '\n' -> sb.append('\n')
                else -> if (ch.code in 32..126 || ch.code in 160..255) sb.append(ch) else sb.append(' ')
            }
        }
        return sb.toString()
    }

    private fun findSubRectForSpan(line: PdfTextLine, startChar: Int, endChar: Int): NormRect {
        if (line.words.isEmpty() || line.text.isEmpty()) return line.rect
        val totalLen = line.text.length.coerceAtLeast(1).toFloat()
        val fStart = (startChar / totalLen).coerceIn(0f, 0.98f)
        val fEnd = (endChar / totalLen).coerceIn(fStart + 0.02f, 1f)
        val w = line.rect.right - line.rect.left
        return NormRect(
            left = line.rect.left + w * fStart,
            top = line.rect.top,
            right = line.rect.left + w * fEnd,
            bottom = line.rect.bottom
        )
    }

    private class CoordinateTextStripper(
        private val pageIndex: Int,
        private val pageWidthPt: Float,
        private val pageHeightPt: Float
    ) : PDFTextStripper() {
        val collectedLines = mutableListOf<PdfTextLine>()
        private var lineCounter = 0

        init {
            sortByPosition = true
        }

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            val clean = text?.trim()
            if (clean.isNullOrEmpty() || textPositions.isNullOrEmpty()) return

            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = 0f
            var maxY = 0f
            var fontSum = 0f

            for (pos in textPositions) {
                val x = pos.xDirAdj
                val yBottom = pos.yDirAdj
                val h = max(pos.heightDir, pos.fontSizeInPt * 0.85f)
                val yTop = yBottom - h
                val xRight = x + max(pos.widthDirAdj, 2f)
                minX = min(minX, x)
                minY = min(minY, yTop)
                maxX = max(maxX, xRight)
                maxY = max(maxY, yBottom + h * 0.18f)
                fontSum += pos.fontSizeInPt.takeIf { it > 0f } ?: 11f
            }

            if (minX >= maxX || minY >= maxY) return

            val avgFont = (fontSum / textPositions.size.coerceAtLeast(1)).coerceIn(7f, 36f)
            val normRect = NormRect(
                left = (minX / pageWidthPt).coerceIn(0f, 1f),
                top = (minY / pageHeightPt).coerceIn(0f, 1f),
                right = (maxX / pageWidthPt).coerceIn(0f, 1f),
                bottom = (maxY / pageHeightPt).coerceIn(0f, 1f)
            )

            // Build word boxes cleanly
            val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }.mapIndexed { idx, w ->
                val count = clean.split(Regex("\\s+")).size.coerceAtLeast(1)
                val slice = (normRect.right - normRect.left) / count
                PdfWordBox(
                    text = w,
                    rect = NormRect(
                        left = normRect.left + slice * idx,
                        top = normRect.top,
                        right = (normRect.left + slice * (idx + 1)).coerceAtMost(normRect.right),
                        bottom = normRect.bottom
                    )
                )
            }

            collectedLines.add(
                PdfTextLine(
                    id = "line_${pageIndex}_${lineCounter++}",
                    pageIndex = pageIndex,
                    text = clean,
                    rect = normRect,
                    fontSizePt = avgFont,
                    words = words
                )
            )
        }
    }
}
