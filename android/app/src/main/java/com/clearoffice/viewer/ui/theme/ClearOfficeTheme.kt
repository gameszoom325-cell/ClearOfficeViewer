package com.clearoffice.viewer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.clearoffice.viewer.data.model.ThemeMode

@Composable
fun ClearOfficeTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val palette = if (isDark) DarkClearOfficePalette else LightClearOfficePalette
    val typography = ClearOfficeTypography()

    val materialScheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentContainer,
            onPrimaryContainer = palette.onAccentContainer,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceSecondary,
            onSurfaceVariant = palette.onSurfaceSecondary,
            outline = palette.border,
            error = palette.error,
            onError = palette.onError
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentContainer,
            onPrimaryContainer = palette.onAccentContainer,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceSecondary,
            onSurfaceVariant = palette.onSurfaceSecondary,
            outline = palette.border,
            error = palette.error,
            onError = palette.onError
        )
    }

    CompositionLocalProvider(
        LocalClearOfficeColors provides palette,
        LocalClearOfficeTypography provides typography
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}

object ClearOffice {
    val colors: ClearOfficePalette
        @Composable get() = LocalClearOfficeColors.current

    val type: ClearOfficeTypography
        @Composable get() = LocalClearOfficeTypography.current
}
