package com.clearoffice.viewer.data.model

import java.util.Locale

enum class DocumentKind(val shortLabel: String, val filterLabel: String) {
    PDF("PDF", "PDF"),
    WORD("DOCX", "Word"),
    POWERPOINT("PPTX", "PowerPoint"),
    EXCEL("XLSX", "Excel"),
    XML("XML", "XML"),
    IMAGE("IMG", "Images"),
    HTML("HTML", "HTML"),
    UNKNOWN("FILE", "Other");

    companion object {
        val supportedExtensions: Set<String> = setOf(
            "pdf",
            "doc", "docx",
            "ppt", "pptx",
            "xls", "xlsx", "csv",
            "xml",
            "png", "jpg", "jpeg", "webp", "bmp", "gif",
            "htm", "html"
        )

        val imageExtensions: Set<String> = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")

        fun fromFileName(fileName: String, mimeType: String? = null): DocumentKind {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            return when (ext) {
                "pdf" -> PDF
                "doc", "docx" -> WORD
                "ppt", "pptx" -> POWERPOINT
                "xls", "xlsx", "csv" -> EXCEL
                "xml" -> XML
                "png", "jpg", "jpeg", "webp", "bmp", "gif" -> IMAGE
                "htm", "html" -> HTML
                else -> fromMimeType(mimeType)
            }
        }

        fun fromMimeType(mimeType: String?): DocumentKind {
            val m = mimeType?.lowercase(Locale.US).orEmpty()
            return when {
                m == "application/pdf" -> PDF
                m.contains("wordprocessingml") || m == "application/msword" -> WORD
                m.contains("presentationml") || m == "application/vnd.ms-powerpoint" -> POWERPOINT
                m.contains("spreadsheetml") || m == "application/vnd.ms-excel" || m.contains("csv") -> EXCEL
                m == "application/xml" || m == "text/xml" || m.endsWith("+xml") -> XML
                m.startsWith("image/") -> IMAGE
                m.contains("html") -> HTML
                else -> UNKNOWN
            }
        }

        fun isSupportedFileName(fileName: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            return ext in supportedExtensions
        }
    }
}
