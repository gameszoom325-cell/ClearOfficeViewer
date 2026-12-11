package com.clearoffice.viewer

import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.engine.office.SpreadsheetEngine
import com.clearoffice.viewer.engine.office.XmlEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearOfficeEngineUnitTest {

    @Test
    fun documentKindClassifiesAllSupportedExtensionsIncludingXml() {
        assertEquals(DocumentKind.PDF, DocumentKind.fromFileName("manual.pdf"))
        assertEquals(DocumentKind.WORD, DocumentKind.fromFileName("spec.docx"))
        assertEquals(DocumentKind.POWERPOINT, DocumentKind.fromFileName("slides.pptx"))
        assertEquals(DocumentKind.EXCEL, DocumentKind.fromFileName("budget.xlsx"))
        assertEquals(DocumentKind.XML, DocumentKind.fromFileName("layout.xml"))
        assertEquals(DocumentKind.XML, DocumentKind.fromFileName("unknown", "application/xml"))
        assertEquals(DocumentKind.IMAGE, DocumentKind.fromFileName("diagram.png"))
        assertTrue(DocumentKind.isSupportedFileName("manifest.xml"))
    }

    @Test
    fun xmlEnginePrettyFormatsIndentedXml() {
        val raw = "<root><item id=\"10\"><label>ClearOffice</label></item></root>"
        val (formatted, wellFormed) = XmlEngine.tryPrettyFormat(raw)
        assertTrue(wellFormed)
        assertTrue(formatted.contains("<item id=\"10\">"))
        assertTrue(formatted.lines().size >= 4)
    }

    @Test
    fun spreadsheetEngineParsesColumnReferencesCorrectly() {
        assertEquals("A", SpreadsheetEngine.columnIndexToLabel(0))
        assertEquals("Z", SpreadsheetEngine.columnIndexToLabel(25))
        assertEquals("AA", SpreadsheetEngine.columnIndexToLabel(26))
        assertEquals(0 to 0, SpreadsheetEngine.parseCellReference("A1"))
        assertEquals(99 to 26, SpreadsheetEngine.parseCellReference("AA100"))
    }
}
