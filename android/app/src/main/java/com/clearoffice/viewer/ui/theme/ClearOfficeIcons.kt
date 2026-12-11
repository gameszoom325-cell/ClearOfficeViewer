package com.clearoffice.viewer.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.model.DocumentKind

/**
 * Exact geometric document + verified badge logo from the Stitch mobile home header.
 */
@Composable
fun ClearOfficeLogo(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    accentColor: Color = ClearOffice.colors.accent,
    checkColor: Color = if (ClearOffice.colors.isDark) Color(0xFF202124) else Color(0xFFFFFFFF)
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 28f
        val sy = this.size.height / 28f

        drawRoundRect(
            color = accentColor,
            topLeft = Offset(3f * sx, 2f * sy),
            size = Size(18f * sx, 24f * sy),
            cornerRadius = CornerRadius(2f * sx, 2f * sy),
            style = Stroke(width = 2f * sx)
        )

        drawLine(accentColor, Offset(8f * sx, 9f * sy), Offset(16f * sx, 9f * sy), strokeWidth = 2f * sx, cap = StrokeCap.Round)
        drawLine(accentColor, Offset(8f * sx, 14f * sy), Offset(16f * sx, 14f * sy), strokeWidth = 2f * sx, cap = StrokeCap.Round)
        drawLine(accentColor, Offset(8f * sx, 19f * sy), Offset(13f * sx, 19f * sy), strokeWidth = 2f * sx, cap = StrokeCap.Round)

        drawRoundRect(
            color = accentColor,
            topLeft = Offset(15f * sx, 13f * sy),
            size = Size(10f * sx, 12f * sy),
            cornerRadius = CornerRadius(1.5f * sx, 1.5f * sy)
        )

        val checkPath = Path().apply {
            moveTo(18f * sx, 19f * sy)
            lineTo(20f * sx, 21f * sy)
            lineTo(23f * sx, 17f * sy)
        }
        drawPath(
            path = checkPath,
            color = checkColor,
            style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun FormatBadgeColors(kind: DocumentKind): Pair<Color, Color> {
    val c = ClearOffice.colors
    return when (kind) {
        DocumentKind.PDF -> c.pdfTint to c.pdfInk
        DocumentKind.WORD -> c.docTint to c.docInk
        DocumentKind.POWERPOINT -> c.pptTint to c.pptInk
        DocumentKind.EXCEL -> c.xlsTint to c.xlsInk
        DocumentKind.XML -> Color(0xFFE6F4F8) to Color(0xFF0E7490)
        DocumentKind.IMAGE -> c.imgTint to c.imgInk
        DocumentKind.HTML, DocumentKind.UNKNOWN -> c.surfaceSecondary to c.onSurfaceSecondary
    }
}

fun formatIconFor(kind: DocumentKind): ImageVector = when (kind) {
    DocumentKind.PDF -> Icons.Outlined.PictureAsPdf
    DocumentKind.WORD -> Icons.Outlined.Description
    DocumentKind.POWERPOINT -> Icons.Outlined.Slideshow
    DocumentKind.EXCEL -> Icons.Outlined.TableChart
    DocumentKind.XML -> Icons.Outlined.Code
    DocumentKind.IMAGE -> Icons.Outlined.Image
    DocumentKind.HTML, DocumentKind.UNKNOWN -> Icons.Outlined.InsertDriveFile
}

@Composable
fun FormatBadgeBox(
    kind: DocumentKind,
    modifier: Modifier = Modifier,
    boxSize: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    val (tint, ink) = FormatBadgeColors(kind)
    Box(
        modifier = modifier
            .size(boxSize)
            .clip(RoundedCornerShape(8.dp))
            .background(tint),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = formatIconFor(kind),
            contentDescription = kind.shortLabel,
            tint = ink,
            modifier = Modifier.size(iconSize)
        )
    }
}
