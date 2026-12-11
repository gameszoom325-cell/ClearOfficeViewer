package com.clearoffice.viewer.engine.office

import java.io.File
import java.io.StringReader
import java.io.StringWriter
import java.nio.charset.Charset
import javax.xml.XMLConstants
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.stream.StreamResult
import javax.xml.transform.stream.StreamSource

data class XmlDocumentModel(
    val fileName: String,
    val lines: List<String>,
    val rootElementName: String,
    val elementCount: Int,
    val sizeBytes: Long,
    val isWellFormed: Boolean,
    val isTruncated: Boolean,
    val fullTextForCopy: String
)

object XmlEngine {

    private const val MAX_BYTES_TO_FORMAT = 6 * 1024 * 1024
    private const val MAX_DISPLAY_LINES = 25000

    fun load(file: File, displayName: String): XmlDocumentModel {
        val sizeBytes = file.length()
        val (rawText, readTruncated) = readUtfTextBounded(file)
        val trimmed = rawText.trimStart('\uFEFF')

        val (formatted, wellFormed) = tryPrettyFormat(trimmed)
        val rawLines = formatted.split('\n').map { it.trimEnd('\r') }
        val isTruncated = readTruncated || rawLines.size > MAX_DISPLAY_LINES
        val lines = if (rawLines.size > MAX_DISPLAY_LINES) rawLines.take(MAX_DISPLAY_LINES) else rawLines

        val rootMatch = Regex("<([A-Za-z_][\\w:.-]*)").find(trimmed.replaceFirst(Regex("^<\\?[^>]*\\?>\\s*"), ""))
        val rootName = rootMatch?.groupValues?.getOrNull(1) ?: "xml"
        val elementCount = Regex("<[A-Za-z_][\\w:.-]*").findAll(formatted).count()

        return XmlDocumentModel(
            fileName = displayName,
            lines = lines,
            rootElementName = rootName,
            elementCount = elementCount,
            sizeBytes = sizeBytes,
            isWellFormed = wellFormed,
            isTruncated = isTruncated,
            fullTextForCopy = lines.joinToString("\n")
        )
    }

    internal fun tryPrettyFormat(xml: String): Pair<String, Boolean> {
        if (xml.isBlank()) return "" to true
        return runCatching {
            val factory = TransformerFactory.newInstance()
            runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }

            val transformer = factory.newTransformer().apply {
                setOutputProperty(OutputKeys.INDENT, "yes")
                setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, if (xml.trimStart().startsWith("<?xml")) "no" else "yes")
                setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
            }

            val writer = StringWriter()
            transformer.transform(StreamSource(StringReader(xml)), StreamResult(writer))
            val out = writer.toString()
                .replace(Regex("(?m)^\\s*$\\n?"), "")
                .trimEnd()
            if (out.isNotBlank()) out to true else xml to false
        }.getOrElse {
            fallbackIndentXml(xml) to false
        }
    }

    private fun fallbackIndentXml(raw: String): String {
        val compact = raw.replace("\r\n", "\n")
        if (compact.lines().size > 2) return compact
        val normalized = compact.replace(Regex(">\\s*<"), ">\n<")
        val sb = StringBuilder()
        var indent = 0
        for (line in normalized.lines()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("</")) indent = (indent - 1).coerceAtLeast(0)
            sb.append("  ".repeat(indent)).append(t).append('\n')
            val isOpening = t.startsWith("<") &&
                !t.startsWith("</") &&
                !t.startsWith("<?") &&
                !t.startsWith("<!") &&
                !t.endsWith("/>") &&
                !t.contains("</")
            if (isOpening) indent++
        }
        return sb.toString().trimEnd()
    }

    private fun readUtfTextBounded(file: File): Pair<String, Boolean> {
        val truncated = file.length() > MAX_BYTES_TO_FORMAT
        file.inputStream().use { input ->
            val cap = if (truncated) MAX_BYTES_TO_FORMAT else file.length().toInt().coerceAtLeast(0)
            val buffer = ByteArray(cap)
            var total = 0
            while (total < cap) {
                val read = input.read(buffer, total, cap - total)
                if (read <= 0) break
                total += read
            }
            val slice = if (total == buffer.size) buffer else buffer.copyOf(total)
            val charset: Charset = when {
                slice.size >= 2 && slice[0] == 0xFE.toByte() && slice[1] == 0xFF.toByte() -> Charsets.UTF_16BE
                slice.size >= 2 && slice[0] == 0xFF.toByte() && slice[1] == 0xFE.toByte() -> Charsets.UTF_16LE
                else -> Charsets.UTF_8
            }
            return String(slice, charset) to truncated
        }
    }
}
