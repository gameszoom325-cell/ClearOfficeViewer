package com.clearoffice.viewer.engine.office

import android.util.Xml
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

sealed interface WordBlock {
    data class Heading(val level: Int, val text: String, val overline: String? = null) : WordBlock
    data class Paragraph(val text: String, val isBold: Boolean = false, val isItalic: Boolean = false, val isBullet: Boolean = false) : WordBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : WordBlock
    data class ImageBlock(val name: String, val bytes: ByteArray) : WordBlock {
        override fun equals(other: Any?): Boolean = other is ImageBlock && name == other.name && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = name.hashCode() * 31 + bytes.contentHashCode()
    }
    data class PageBreakMarker(val pageNumber: Int) : WordBlock
}

data class WordDocumentModel(
    val title: String,
    val formatLabel: String,
    val pages: List<List<WordBlock>>,
    val plainTextForSearch: String
) {
    val pageCount: Int get() = pages.size.coerceAtLeast(1)
}

object WordEngine {

    fun load(file: File, displayName: String): WordDocumentModel {
        val ext = file.extension.lowercase(Locale.US)
        val rawBlocks = when {
            ext == "docx" || isZipFile(file) -> parseDocx(file)
            isRtfFile(file) -> parseRtf(file)
            else -> parseLegacyDoc(file)
        }

        val blocks = if (rawBlocks.isEmpty()) {
            listOf(WordBlock.Paragraph("(No extractable text found in $displayName)"))
        } else {
            rawBlocks
        }

        val paginated = paginateBlocks(blocks)
        val searchText = blocks.joinToString("\n") { b ->
            when (b) {
                is WordBlock.Heading -> b.text
                is WordBlock.Paragraph -> b.text
                is WordBlock.TableBlock -> (listOf(b.headers) + b.rows).flatten().joinToString(" ")
                is WordBlock.ImageBlock -> b.name
                is WordBlock.PageBreakMarker -> ""
            }
        }

        return WordDocumentModel(
            title = displayName,
            formatLabel = if (ext == "doc") "DOC" else "DOCX",
            pages = paginated,
            plainTextForSearch = searchText
        )
    }

    private fun parseDocx(file: File): List<WordBlock> {
        val blocks = mutableListOf<WordBlock>()
        ZipFile(file).use { zip ->
            val relsMap = readRels(zip, "word/_rels/document.xml.rels")
            val mediaMap = mutableMapOf<String, ByteArray>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (!e.isDirectory && e.name.startsWith("word/media/")) {
                    zip.getInputStream(e).use { s ->
                        mediaMap[e.name.removePrefix("word/")] = s.readBytes()
                    }
                }
            }

            val docEntry = zip.getEntry("word/document.xml") ?: return blocks
            val xmlBytes = zip.getInputStream(docEntry).use { it.readBytes() }
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

            var event = parser.eventType
            var currentPageNum = 1
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (localName(parser.name)) {
                        "p" -> {
                            val parsed = parseParagraphElement(parser, relsMap, mediaMap, currentPageNum)
                            blocks.addAll(parsed.blocks)
                            currentPageNum = parsed.nextPageNumber
                        }
                        "tbl" -> {
                            parseTableElement(parser)?.let { blocks.add(it) }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return blocks
    }

    private data class ParsedParagraphResult(val blocks: List<WordBlock>, val nextPageNumber: Int)

    private fun parseParagraphElement(
        parser: XmlPullParser,
        relsMap: Map<String, String>,
        mediaMap: Map<String, ByteArray>,
        pageCounterStart: Int
    ): ParsedParagraphResult {
        val out = mutableListOf<WordBlock>()
        val textSb = StringBuilder()
        var styleVal = ""
        var isBullet = false
        var hasBold = false
        var hasItalic = false
        var sawPageBreak = false
        var nextPage = pageCounterStart

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val name = localName(parser.name)
                    when (name) {
                        "pStyle" -> styleVal = attr(parser, "val").orEmpty()
                        "numPr" -> isBullet = true
                        "b" -> if (attr(parser, "val") != "0") hasBold = true
                        "i" -> if (attr(parser, "val") != "0") hasItalic = true
                        "br" -> {
                            if (attr(parser, "type") == "page") {
                                sawPageBreak = true
                            } else {
                                textSb.append('\n')
                            }
                        }
                        "tab" -> textSb.append("    ")
                        "t", "instrText" -> {
                            if (name == "t") {
                                val t = readTextInsideTag(parser)
                                textSb.append(t)
                                depth--
                            }
                        }
                        "blip" -> {
                            val embedId = attr(parser, "embed")
                            val relTarget = embedId?.let { relsMap[it] }?.trimStart('/')
                            if (relTarget != null) {
                                val mediaKey = relTarget.removePrefix("word/")
                                val bytes = mediaMap[mediaKey]
                                if (bytes != null) {
                                    out.add(WordBlock.ImageBlock(mediaKey.substringAfterLast('/'), bytes))
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        val text = textSb.toString().trim()
        if (text.isNotEmpty()) {
            val headingLevel = when {
                styleVal.equals("Title", true) || styleVal.equals("Heading1", true) || styleVal == "1" -> 1
                styleVal.equals("Heading2", true) || styleVal == "2" -> 2
                styleVal.equals("Heading3", true) || styleVal.equals("Subtitle", true) || styleVal == "3" -> 3
                else -> 0
            }
            if (headingLevel > 0) {
                out.add(WordBlock.Heading(headingLevel, text))
            } else {
                out.add(WordBlock.Paragraph(text, isBold = hasBold, isItalic = hasItalic, isBullet = isBullet))
            }
        }

        if (sawPageBreak) {
            nextPage++
            out.add(WordBlock.PageBreakMarker(nextPage))
        }
        return ParsedParagraphResult(out, nextPage)
    }

    private fun parseTableElement(parser: XmlPullParser): WordBlock.TableBlock? {
        val rows = mutableListOf<List<String>>()
        var currentRow: MutableList<String>? = null
        var currentCellSb: StringBuilder? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (localName(parser.name)) {
                        "tr" -> currentRow = mutableListOf()
                        "tc" -> currentCellSb = StringBuilder()
                        "p" -> if (currentCellSb != null && currentCellSb.isNotEmpty()) currentCellSb.append(' ')
                        "t" -> {
                            val txt = readTextInsideTag(parser)
                            currentCellSb?.append(txt)
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "tc" -> {
                            currentRow?.add(currentCellSb?.toString()?.trim().orEmpty())
                            currentCellSb = null
                        }
                        "tr" -> {
                            currentRow?.let { if (it.any { c -> c.isNotBlank() }) rows.add(it) }
                            currentRow = null
                        }
                    }
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        if (rows.isEmpty()) return null
        val headers = rows.first()
        val body = if (rows.size > 1) rows.drop(1) else emptyList()
        return WordBlock.TableBlock(headers = headers, rows = body)
    }

    private fun parseLegacyDoc(file: File): List<WordBlock> {
        // First try Apache POI HWPFDocument
        runCatching {
            file.inputStream().use { input ->
                val doc = HWPFDocument(input)
                val extractor = WordExtractor(doc)
                val paras = extractor.paragraphText
                    .map { it.replace("\r", "").trim() }
                    .filter { it.isNotEmpty() }
                if (paras.isNotEmpty()) {
                    return paras.mapIndexed { idx, p ->
                        if (idx == 0 && p.length < 72) WordBlock.Heading(1, p)
                        else WordBlock.Paragraph(p)
                    }
                }
            }
        }

        // Fallback: extract printable ASCII/UTF-16LE runs from OLE2 stream
        val bytes = file.readBytes()
        val runs = mutableListOf<String>()
        val asciiSb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126 || c == 10 || c == 13) {
                asciiSb.append(c.toChar())
            } else {
                if (asciiSb.length >= 12) {
                    val s = asciiSb.toString().trim()
                    if (s.count { it.isLetterOrDigit() } >= 6) runs.add(s)
                }
                asciiSb.clear()
            }
        }
        return runs.distinct().take(180).map { WordBlock.Paragraph(it) }
    }

    private fun parseRtf(file: File): List<WordBlock> {
        val raw = file.readText()
        val cleaned = raw
            .replace(Regex("\\{\\\\\\*\\\\[^}]+\\}"), "")
            .replace(Regex("\\\\par[d]?\\b"), "\n")
            .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
            .replace("{", "")
            .replace("}", "")
        return cleaned.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { idx, line ->
                if (idx == 0 && line.length < 72) WordBlock.Heading(1, line)
                else WordBlock.Paragraph(line)
            }
    }

    private fun paginateBlocks(blocks: List<WordBlock>): List<List<WordBlock>> {
        val pages = mutableListOf<MutableList<WordBlock>>()
        var current = mutableListOf<WordBlock>()
        var weight = 0

        for (block in blocks) {
            if (block is WordBlock.PageBreakMarker) {
                if (current.isNotEmpty()) {
                    pages.add(current)
                    current = mutableListOf()
                    weight = 0
                }
                continue
            }
            val blockWeight = when (block) {
                is WordBlock.Heading -> 3
                is WordBlock.Paragraph -> (block.text.length / 95).coerceAtLeast(1) + 1
                is WordBlock.TableBlock -> (block.rows.size + 2).coerceAtMost(10)
                is WordBlock.ImageBlock -> 8
                is WordBlock.PageBreakMarker -> 0
            }
            if (weight + blockWeight > 22 && current.isNotEmpty()) {
                pages.add(current)
                current = mutableListOf()
                weight = 0
            }
            current.add(block)
            weight += blockWeight
        }
        if (current.isNotEmpty()) pages.add(current)
        if (pages.isEmpty()) pages.add(mutableListOf())
        return pages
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
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = target
                }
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
            val name = localName(parser.getAttributeName(i))
            if (name == localAttr) return parser.getAttributeValue(i)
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

    private fun isRtfFile(file: File): Boolean {
        return runCatching {
            file.inputStream().use {
                val sig = ByteArray(5)
                it.read(sig) == 5 && String(sig).startsWith("{\\rtf")
            }
        }.getOrDefault(false)
    }
}
