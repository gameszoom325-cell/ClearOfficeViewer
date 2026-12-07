package com.clearoffice.viewer.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ClearOfficePalette(
    val isDark: Boolean,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceSecondary: Color,
    val onSurfaceSecondary: Color,
    val textSecondary: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val pdfTint: Color = Color(0xFFFCE8E6),
    val pdfInk: Color = Color(0xFFC5221F),
    val docTint: Color = Color(0xFFE8F0FE),
    val docInk: Color = Color(0xFF1967D2),
    val pptTint: Color = Color(0xFFFEEFE3),
    val pptInk: Color = Color(0xFFC2410C),
    val xlsTint: Color = Color(0xFFE6F4EA),
    val xlsInk: Color = Color(0xFF137333),
    val imgTint: Color = Color(0xFFF3E8FD),
    val imgInk: Color = Color(0xFF7627BB),
    val highlightYellow: Color = Color(0xFFFEF08A),
    val highlightGreen: Color = Color(0xFFBBF7D0),
    val highlightBlue: Color = Color(0xFFBFDBFE),
    val error: Color = Color(0xFFD93025),
    val onError: Color = Color(0xFFFFFFFF),
    val success: Color = Color(0xFF137333),
    val onSuccess: Color = Color(0xFFFFFFFF),
    val warning: Color = Color(0xFFB06000),
    val onWarning: Color = Color(0xFFFFFFFF)
)

val LightClearOfficePalette = ClearOfficePalette(
    isDark = false,
    background = Color(0xFFF3F4F6),
    onBackground = Color(0xFF202124),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF202124),
    surfaceSecondary = Color(0xFFF8F9FA),
    onSurfaceSecondary = Color(0xFF5F6368),
    textSecondary = Color(0xFF6B7280),
    border = Color(0xFFDADCE0),
    accent = Color(0xFF356AC3),
    onAccent = Color(0xFFFFFFFF),
    accentContainer = Color(0xFFD8E2FF),
    onAccentContainer = Color(0xFF001A41)
)

val DarkClearOfficePalette = ClearOfficePalette(
    isDark = true,
    background = Color(0xFF202124),
    onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF292A2D),
    onSurface = Color(0xFFE8EAED),
    surfaceSecondary = Color(0xFF252629),
    onSurfaceSecondary = Color(0xFF9AA0A6),
    textSecondary = Color(0xFF9AA0A6),
    border = Color(0xFF3C4043),
    accent = Color(0xFF7BAAF7),
    onAccent = Color(0xFF001A41),
    accentContainer = Color(0xFF002E69),
    onAccentContainer = Color(0xFFD8E2FF)
)

val LocalClearOfficeColors = staticCompositionLocalOf { LightClearOfficePalette }
