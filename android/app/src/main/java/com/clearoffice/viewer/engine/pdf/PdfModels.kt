package com.clearoffice.viewer.engine.pdf

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.Immutable

@Immutable
data class NormPoint(
    val x: Float,
    val y: Float
)

@Immutable
data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.01f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.01f)

    fun contains(x: Float, y: Float, pad: Float = 0.015f): Boolean {
        return x >= (left - pad) && x <= (right + pad) && y >= (top - pad) && y <= (bottom + pad)
    }

    fun intersects(other: NormRect): Boolean {
        return left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top
    }
}

enum class AnnotationTool(val label: String) {
    SELECT("Select"),
    HIGHLIGHT("Highlight"),
    UNDERLINE("Underline"),
    STRIKEOUT("Strike"),
    FREE_TEXT("Add text"),
    NOTE("Note"),
    DRAW("Draw"),
    RECT("Rect"),
    CIRCLE("Circle"),
    ARROW("Arrow"),
    ERASER("Eraser")
}

@Immutable
data class PdfAnnotationItem(
    val id: String,
    val pageIndex: Int,
    val tool: AnnotationTool,
    val rect: NormRect,
    val points: List<NormPoint> = emptyList(),
    val colorArgb: Long,
    val textContent: String = "",
    val dateLabel: String = "",
    val existingPdfName: String? = null
)

enum class TextEditKind {
    REPLACE,
    ADD,
    DELETE,
    MOVE
}

@Immutable
data class PdfTextEditItem(
    val id: String,
    val pageIndex: Int,
    val kind: TextEditKind,
    val targetLineId: String?,
    val originalRect: NormRect,
    val currentRect: NormRect,
    val originalText: String,
    val editedText: String,
    val fontSizePt: Float,
    val colorArgb: Long,
    val isAddedAnnotationStyle: Boolean = false
)

@Immutable
data class PdfWordBox(
    val text: String,
    val rect: NormRect
)

@Immutable
data class PdfTextLine(
    val id: String,
    val pageIndex: Int,
    val text: String,
    val rect: NormRect,
    val fontSizePt: Float,
    val words: List<PdfWordBox>
)

@Immutable
data class PdfOutlineNode(
    val title: String,
    val pageIndex: Int,
    val depth: Int
)

@Immutable
data class PdfSearchMatch(
    val id: String,
    val pageIndex: Int,
    val lineId: String,
    val headingContext: String,
    val snippet: String,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int,
    val rect: NormRect
)

@Immutable
data class PdfPageAnalysis(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val lines: List<PdfTextLine>,
    val existingAnnotations: List<PdfAnnotationItem>
) {
    val isLikelyScannedImageOnly: Boolean
        get() = lines.isEmpty()
}

data class LoadedPdfDocument(
    val pageCount: Int,
    val outline: List<PdfOutlineNode>,
    val userBookmarks: Set<Int> = emptySet(),
    val isEncryptedOrRestricted: Boolean = false
)

sealed interface PdfMutationAction {
    data class AddAnnotation(val item: PdfAnnotationItem) : PdfMutationAction
    data class RemoveAnnotation(val item: PdfAnnotationItem) : PdfMutationAction
    data class UpsertTextEdit(val previous: PdfTextEditItem?, val updated: PdfTextEditItem) : PdfMutationAction
    data class RemoveTextEdit(val removed: PdfTextEditItem) : PdfMutationAction
}

data class RenderedPdfBitmap(
    val pageIndex: Int,
    val bitmap: Bitmap,
    val widthPx: Int,
    val heightPx: Int
)

class PdfRendererHolder(
    val pfd: ParcelFileDescriptor,
    val renderer: android.graphics.pdf.PdfRenderer
) : AutoCloseable {
    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}
