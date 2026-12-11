package com.clearoffice.viewer.engine.office

import android.util.Xml
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

data class SlideTableData(
    val headers: List<String>,
    val rows: List<List<String>>
)

data class SlidePageModel(
    val slideNumber: Int,
    val headerLabel: String,
    val title: String,
    val bodyParagraphs: List<String>,
    val calloutValue: String? = null,
    val calloutCaption: String? = null,
    val tables: List<SlideTableData> = emptyList(),
    val images: List<ByteArray> = emptyList(),
    val notes: String = ""
)

data class PresentationModel(
    val fileName: String,
    val formatLabel: String,
    val slides: List<SlidePageModel>,
    val slideAspectRatio: Float = 16f / 9f
) {
    val slideCount: Int get() = slides.size.coerceAtLeast(1)
}

object PowerPointEngine {

    fun load(file: File, displayName: String): PresentationModel {
        val ext = file.extension.lowercase(Locale.US)
        val slides = when {
            ext == "pptx" || isZipFile(file) -> parsePptx(file)
            else -> parseLegacyPpt(file)
        }

        val finalSlides = if (slides.isEmpty()) {
            listOf(
                SlidePageModel(
                    slideNumber = 1,
                    headerLabel = displayName,
                    title = displayName,
                    bodyParagraphs = listOf("No extractable text elements found in this deck.")
                )
            )
        } else {
            slides
        }

        return PresentationModel(
            fileName = displayName,
            formatLabel = if (ext == "ppt") "PPT" else "PPTX",
            slides = finalSlides,
            slideAspectRatio = if (ext == "pptx" || isZipFile(file)) readPptxSlideAspectRatio(file) else (4f / 3f)
        )
    }

    private fun readPptxSlideAspectRatio(file: File): Float {
        runCatching {
            ZipFile(file).use { zip ->
                val pres = zip.getEntry("ppt/presentation.xml") ?: return 16f / 9f
                val bytes = zip.getInputStream(pres).use { it.readBytes() }
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && localName(parser.name) == "sldSz") {
                        val cx = parser.getAttributeValue(null, "cx")?.toFloatOrNull()
                        val cy = parser.getAttributeValue(null, "cy")?.toFloatOrNull()
                        if (cx != null && cy != null && cy > 0f) {
                            return (cx / cy).coerceIn(0.5f, 3.0f)
                        }
                    }
                    ev = parser.next()
                }
            }
        }
        return 16f / 9f
    }

    private fun parsePptx(file: File): List<SlidePageModel> {
        val slides = mutableListOf<SlidePageModel>()
        ZipFile(file).use { zip ->
            val mediaMap = mutableMapOf<String, ByteArray>()
            val slideNames = mutableListOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                if (e.name.startsWith("ppt/media/")) {
                    zip.getInputStream(e).use { mediaMap[e.name.removePrefix("ppt/")] = it.readBytes() }
                } else if (e.name.matches(Regex("ppt/slides/slide\\d+\\.xml"))) {
                    slideNames.add(e.name)
                }
            }

            slideNames.sortBy { name ->
                Regex("slide(\\d+)\\.xml").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }

            slideNames.forEachIndexed { idx, slidePath ->
                val slideFileName = slidePath.substringAfterLast('/')
                val relsPath = "ppt/slides/_rels/$slideFileName.rels"
                val rels = readRels(zip, relsPath)

                val slideEntry = zip.getEntry(slidePath) ?: return@forEachIndexed
                val bytes = zip.getInputStream(slideEntry).use { it.readBytes() }
                val parsed = parseSlideXml(bytes, idx + 1, rels, mediaMap)

                // Read optional speaker notes
                val notesTarget = rels.values.firstOrNull { it.contains("notesSlide", ignoreCase = true) }
                val normalizedNotesPath = notesTarget?.let { t ->
                    when {
                        t.startsWith("../") -> "ppt/${t.removePrefix("../")}"
                        t.startsWith("ppt/") -> t
                        else -> "ppt/slides/$t"
                    }
                }
                val notesText = normalizedNotesPath?.let { path ->
                    zip.getEntry(path)?.let { ne ->
                        parsePlainXmlText(zip.getInputStream(ne).use { it.readBytes() })
                    }
                }.orEmpty()

                slides.add(parsed.copy(notes = notesText))
            }
        }
        return slides
    }

    private fun parseSlideXml(
        xmlBytes: ByteArray,
        slideNumber: Int,
        rels: Map<String, String>,
        mediaMap: Map<String, ByteArray>
    ): SlidePageModel {
        val textRuns = mutableListOf<String>()
        val slideImages = mutableListOf<ByteArray>()
        val tables = mutableListOf<SlideTableData>()

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var inParagraph = false
        val paraSb = StringBuilder()
        var currentTableRows: MutableList<List<String>>? = null
        var currentRow: MutableList<String>? = null
        var currentCellSb: StringBuilder? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = localName(parser.name)
                    when (name) {
                        "tbl" -> currentTableRows = mutableListOf()
                        "tr" -> if (currentTableRows != null) currentRow = mutableListOf()
                        "tc" -> if (currentRow != null) currentCellSb = StringBuilder()
                        "p" -> {
                            inParagraph = true
                            paraSb.clear()
                        }
                        "t" -> {
                            val txt = readTextInsideTag(parser)
                            if (currentCellSb != null) {
                                currentCellSb.append(txt)
                            } else if (inParagraph) {
                                paraSb.append(txt)
                            }
                        }
                        "blip" -> {
                            val embed = attr(parser, "embed")
                            val target = embed?.let { rels[it] }
                            if (target != null) {
                                val normalized = target.removePrefix("../").trimStart('/')
                                mediaMap[normalized]?.let { slideImages.add(it) }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = localName(parser.name)
                    when (name) {
                        "p" -> {
                            val txt = paraSb.toString().trim()
                            if (txt.isNotEmpty() && currentCellSb == null) {
                                textRuns.add(txt)
                            } else if (currentCellSb != null && txt.isNotEmpty()) {
                                currentCellSb.append(' ')
                            }
                            inParagraph = false
                        }
                        "tc" -> {
                            currentRow?.add(currentCellSb?.toString()?.trim().orEmpty())
                            currentCellSb = null
                        }
                        "tr" -> {
                            currentRow?.let { if (it.isNotEmpty()) currentTableRows?.add(it) }
                            currentRow = null
                        }
                        "tbl" -> {
                            currentTableRows?.let { rows ->
                                if (rows.isNotEmpty()) {
                                    tables.add(SlideTableData(rows.first(), rows.drop(1)))
                                }
                            }
                            currentTableRows = null
                        }
                    }
                }
            }
            event = parser.next()
        }

        val cleaned = textRuns.distinct().filter { it.isNotBlank() }
        val title = cleaned.firstOrNull() ?: "Slide $slideNumber"
        val rest = if (cleaned.size > 1) cleaned.drop(1) else emptyList()

        // Heuristic: detect short metric/KPI line if one looks like "$33.4M" or "34%"
        val kpiIdx = rest.indexOfFirst { it.length <= 16 && it.any { ch -> ch.isDigit() } && !it.endsWith(".") }
        val calloutVal = if (kpiIdx >= 0 && rest.size >= 2) rest[kpiIdx] else null
        val calloutCap = if (calloutVal != null && kpiIdx + 1 < rest.size && rest[kpiIdx + 1].length <= 28) rest[kpiIdx + 1] else null
        val body = rest.filterIndexed { idx, _ -> idx != kpiIdx && (calloutCap == null || idx != kpiIdx + 1) }

        return SlidePageModel(
            slideNumber = slideNumber,
            headerLabel = if (slideNumber == 1) "Presentation Overview" else "Slide Deck",
            title = title,
            bodyParagraphs = body,
            calloutValue = calloutVal,
            calloutCaption = calloutCap,
            tables = tables,
            images = slideImages
        )
    }

    private fun parseLegacyPpt(file: File): List<SlidePageModel> {
        runCatching {
            file.inputStream().use { input ->
                val show = HSLFSlideShow(input)
                val out = mutableListOf<SlidePageModel>()
                show.slides.forEachIndexed { idx, slide ->
                    val texts = mutableListOf<String>()
                    for (shape in slide.shapes) {
                        if (shape is HSLFTextShape) {
                            val t = shape.text?.trim()
                            if (!t.isNullOrEmpty()) {
                                texts.addAll(t.lines().map { it.trim() }.filter { it.isNotEmpty() })
                            }
                        }
                    }
                    val title = texts.firstOrNull() ?: "Slide ${idx + 1}"
                    val body = if (texts.size > 1) texts.drop(1) else emptyList()
                    out.add(
                        SlidePageModel(
                            slideNumber = idx + 1,
                            headerLabel = "PowerPoint 97-2003",
                            title = title,
                            bodyParagraphs = body
                        )
                    )
                }
                if (out.isNotEmpty()) return out
            }
        }
        return emptyList()
    }

    private fun parsePlainXmlText(xmlBytes: ByteArray): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && localName(parser.name) == "t") {
                val txt = readTextInsideTag(parser).trim()
                if (txt.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(txt)
                }
            }
            ev = parser.next()
        }
        return sb.toString()
    }

    private fun readRels(zip: ZipFile, path: String): Map<String, String> {
        val entry = zip.getEntry(path) ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && localName(parser.name) == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) map[id] = target
            }
            ev = parser.next()
        }
        return map
    }

    private fun readTextInsideTag(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT -> sb.append(parser.text.orEmpty())
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun attr(parser: XmlPullParser, localAttr: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (localName(parser.getAttributeName(i)) == localAttr) return parser.getAttributeValue(i)
        }
        return null
    }

    private fun localName(raw: String?): String = raw?.substringAfter(':') ?: ""

    private fun isZipFile(file: File): Boolean {
        return runCatching {
            file.inputStream().use {
                val sig = ByteArray(2)
                it.read(sig) == 2 && sig[0] == 'P'.code.toByte() && sig[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }
}
