package com.clearoffice.viewer.engine.office

import android.util.Xml
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.max

data class SpreadsheetCell(
    val rowIndex: Int,
    val colIndex: Int,
    val ref: String,
    val displayValue: String,
    val formula: String? = null,
    val numericValue: Double? = null,
    val isNumeric: Boolean = false
)

data class WorksheetModel(
    val name: String,
    val rowCount: Int,
    val colCount: Int,
    val cells: Map<Pair<Int, Int>, SpreadsheetCell>,
    val colWidthsDp: List<Float> = emptyList()
) {
    fun cellAt(row: Int, col: Int): SpreadsheetCell? = cells[row to col]
    fun widthDpForCol(col: Int): Float = colWidthsDp.getOrElse(col) { 108f }
}

data class WorkbookModel(
    val fileName: String,
    val formatLabel: String,
    val sheets: List<WorksheetModel>
)

object SpreadsheetEngine {

    fun load(file: File, displayName: String): WorkbookModel {
        val ext = file.extension.lowercase(Locale.US)
        val sheets = when {
            ext == "csv" -> listOf(parseCsv(file))
            ext == "xls" -> parseLegacyXls(file)
            else -> parseXlsx(file)
        }
        val finalSheets = if (sheets.isEmpty()) {
            listOf(WorksheetModel("Sheet1", 1, 1, emptyMap()))
        } else {
            sheets
        }
        return WorkbookModel(
            fileName = displayName,
            formatLabel = ext.uppercase(Locale.US).ifBlank { "XLSX" },
            sheets = finalSheets
        )
    }

    fun columnIndexToLabel(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    fun parseCellReference(ref: String): Pair<Int, Int>? {
        val m = Regex("^([A-Z]+)(\\d+)$").find(ref.uppercase(Locale.US)) ?: return null
        val colStr = m.groupValues[1]
        val rowNum = m.groupValues[2].toIntOrNull() ?: return null
        var col = 0
        for (ch in colStr) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (rowNum - 1) to (col - 1)
    }

    private fun parseCsv(file: File): WorksheetModel {
        val text = file.readText()
        val parsedRows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cellSb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            cellSb.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cellSb.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(cellSb.toString())
                    cellSb.clear()
                }
                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    currentRow.add(cellSb.toString())
                    cellSb.clear()
                    parsedRows.add(currentRow.toList())
                    currentRow.clear()
                }
                else -> cellSb.append(ch)
            }
            i++
        }
        if (cellSb.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cellSb.toString())
            parsedRows.add(currentRow.toList())
        }

        val cells = LinkedHashMap<Pair<Int, Int>, SpreadsheetCell>()
        var maxCols = 1
        parsedRows.forEachIndexed { r, cols ->
            maxCols = max(maxCols, cols.size)
            cols.forEachIndexed { c, raw ->
                val trimmed = raw.trim()
                val num = parseNumeric(trimmed)
                cells[r to c] = SpreadsheetCell(
                    rowIndex = r,
                    colIndex = c,
                    ref = "${columnIndexToLabel(c)}${r + 1}",
                    displayValue = trimmed,
                    numericValue = num,
                    isNumeric = num != null
                )
            }
        }
        val widths = computeColumnWidths(maxCols, cells)
        return WorksheetModel(
            name = "CSV",
            rowCount = max(parsedRows.size, 1),
            colCount = maxCols,
            cells = cells,
            colWidthsDp = widths
        )
    }

    private fun parseLegacyXls(file: File): List<WorksheetModel> {
        val result = mutableListOf<WorksheetModel>()
        file.inputStream().use { input ->
            val wb = HSSFWorkbook(input)
            val formatter = DataFormatter(Locale.US)
            for (s in 0 until wb.numberOfSheets) {
                val sheet = wb.getSheetAt(s)
                val cells = LinkedHashMap<Pair<Int, Int>, SpreadsheetCell>()
                var maxRow = 0
                var maxCol = 0
                for (row in sheet) {
                    val rIdx = row.rowNum
                    maxRow = max(maxRow, rIdx + 1)
                    for (cell in row) {
                        val cIdx = cell.columnIndex
                        maxCol = max(maxCol, cIdx + 1)
                        val display = runCatching { formatter.formatCellValue(cell) }.getOrDefault("")
                        val formula = if (cell.cellType == CellType.FORMULA) "=${cell.cellFormula}" else null
                        val num = when {
                            cell.cellType == CellType.NUMERIC -> cell.numericCellValue
                            cell.cellType == CellType.FORMULA && cell.cachedFormulaResultType == CellType.NUMERIC -> cell.numericCellValue
                            else -> parseNumeric(display)
                        }
                        if (display.isNotEmpty() || formula != null) {
                            cells[rIdx to cIdx] = SpreadsheetCell(
                                rowIndex = rIdx,
                                colIndex = cIdx,
                                ref = "${columnIndexToLabel(cIdx)}${rIdx + 1}",
                                displayValue = display,
                                formula = formula,
                                numericValue = num,
                                isNumeric = num != null
                            )
                        }
                    }
                }
                val finalCols = max(maxCol, 1)
                result.add(
                    WorksheetModel(
                        name = sheet.sheetName ?: "Sheet${s + 1}",
                        rowCount = max(maxRow, 1),
                        colCount = finalCols,
                        cells = cells,
                        colWidthsDp = computeColumnWidths(finalCols, cells)
                    )
                )
            }
        }
        return result
    }

    private fun parseXlsx(file: File): List<WorksheetModel> {
        val sheets = mutableListOf<WorksheetModel>()
        ZipFile(file).use { zip ->
            val sharedStrings = readSharedStrings(zip)
            val wbRels = readRels(zip, "xl/_rels/workbook.xml.rels")
            val sheetDefs = readWorkbookSheets(zip, wbRels)

            for ((sheetName, entryPath) in sheetDefs) {
                val entry = zip.getEntry(entryPath) ?: continue
                val xmlBytes = zip.getInputStream(entry).use { it.readBytes() }
                sheets.add(parseWorksheetXml(sheetName, xmlBytes, sharedStrings))
            }
        }
        return sheets
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val list = mutableListOf<String>()
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var inSi = false
        val sb = StringBuilder()
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "si" -> {
                            inSi = true
                            sb.clear()
                        }
                        "t" -> if (inSi) sb.append(readTextInsideTag(parser))
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "si") {
                        list.add(sb.toString())
                        inSi = false
                    }
                }
            }
            ev = parser.next()
        }
        return list
    }

    private fun readWorkbookSheets(zip: ZipFile, rels: Map<String, String>): List<Pair<String, String>> {
        val entry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var ev = parser.eventType
        var idx = 1
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && localName(parser.name) == "sheet") {
                val name = parser.getAttributeValue(null, "name") ?: "Sheet$idx"
                val rid = attr(parser, "id")
                val target = rid?.let { rels[it] }?.trimStart('/')
                val normalized = when {
                    target == null -> "xl/worksheets/sheet$idx.xml"
                    target.startsWith("xl/") -> target
                    else -> "xl/$target"
                }
                out.add(name to normalized)
                idx++
            }
            ev = parser.next()
        }
        return out
    }

    private fun parseWorksheetXml(
        sheetName: String,
        xmlBytes: ByteArray,
        sharedStrings: List<String>
    ): WorksheetModel {
        val cells = LinkedHashMap<Pair<Int, Int>, SpreadsheetCell>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var maxRow = 1
        var maxCol = 1
        var currentRef = ""
        var currentType = ""
        var formulaText: String? = null
        var valueText: String? = null
        var inCell = false

        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "c" -> {
                            inCell = true
                            currentRef = parser.getAttributeValue(null, "r") ?: ""
                            currentType = parser.getAttributeValue(null, "t") ?: ""
                            formulaText = null
                            valueText = null
                        }
                        "f" -> if (inCell) formulaText = "=" + readTextInsideTag(parser)
                        "v" -> if (inCell) valueText = readTextInsideTag(parser)
                        "t" -> if (inCell && currentType == "inlineStr") valueText = readTextInsideTag(parser)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "c" && inCell) {
                        inCell = false
                        val coords = parseCellReference(currentRef)
                        if (coords != null) {
                            val (r, c) = coords
                            maxRow = max(maxRow, r + 1)
                            maxCol = max(maxCol, c + 1)

                            val resolved = when (currentType) {
                                "s" -> {
                                    val sIdx = valueText?.toIntOrNull()
                                    if (sIdx != null && sIdx in sharedStrings.indices) sharedStrings[sIdx] else valueText.orEmpty()
                                }
                                "b" -> if (valueText == "1") "TRUE" else "FALSE"
                                else -> formatRawValue(valueText.orEmpty())
                            }
                            val isStringCell = currentType == "s" || currentType == "inlineStr" || currentType == "b" || currentType == "str"
                            val num = if (isStringCell) null else (parseNumeric(resolved) ?: valueText?.toDoubleOrNull())
                            if (resolved.isNotEmpty() || formulaText != null) {
                                cells[r to c] = SpreadsheetCell(
                                    rowIndex = r,
                                    colIndex = c,
                                    ref = currentRef,
                                    displayValue = resolved,
                                    formula = formulaText,
                                    numericValue = num,
                                    isNumeric = num != null
                                )
                            }
                        }
                    }
                }
            }
            ev = parser.next()
        }

        return WorksheetModel(
            name = sheetName,
            rowCount = maxRow,
            colCount = maxCol,
            cells = cells,
            colWidthsDp = computeColumnWidths(maxCol, cells)
        )
    }

    private fun computeColumnWidths(
        colCount: Int,
        cells: Map<Pair<Int, Int>, SpreadsheetCell>
    ): List<Float> {
        val count = colCount.coerceIn(1, 200)
        val widths = FloatArray(count) { 88f }
        for ((key, cell) in cells) {
            val col = key.second
            if (col in 0 until count) {
                val est = (cell.displayValue.length * 7.8f + 22f).coerceIn(72f, 260f)
                if (est > widths[col]) widths[col] = est
            }
        }
        return widths.toList()
    }

    private fun formatRawValue(raw: String): String {
        if (raw.isEmpty()) return ""
        val d = raw.toDoubleOrNull() ?: return raw
        return if (d % 1.0 == 0.0 && kotlin.math.abs(d) < 1e12) {
            d.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
        }
    }

    private fun parseNumeric(raw: String): Double? {
        val cleaned = raw.trim()
            .replace("$", "")
            .replace(",", "")
            .replace("%", "")
            .replace("M", "")
            .replace("+", "")
        return cleaned.toDoubleOrNull()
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
}
