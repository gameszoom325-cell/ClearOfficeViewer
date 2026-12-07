package com.clearoffice.viewer.data.storage

import android.content.Context
import android.content.SharedPreferences
import com.clearoffice.viewer.data.model.AppSettings
import com.clearoffice.viewer.data.model.DefaultZoomMode
import com.clearoffice.viewer.data.model.PdfLayoutMode
import com.clearoffice.viewer.data.model.SaveBehaviorMode
import com.clearoffice.viewer.data.model.ScreenOrientationMode
import com.clearoffice.viewer.data.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("clearoffice_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readSettings(): AppSettings {
        val theme = enumOrDefault(prefs.getString(KEY_THEME, null), ThemeMode.LIGHT)
        val zoom = enumOrDefault(prefs.getString(KEY_ZOOM, null), DefaultZoomMode.FIT_WIDTH)
        val layout = enumOrDefault(prefs.getString(KEY_PDF_LAYOUT, null), PdfLayoutMode.CONTINUOUS)
        val orientation = enumOrDefault(prefs.getString(KEY_ORIENTATION, null), ScreenOrientationMode.AUTO)
        val save = enumOrDefault(prefs.getString(KEY_SAVE_BEHAVIOR, null), SaveBehaviorMode.PROMPT)
        return AppSettings(
            themeMode = theme,
            defaultZoomMode = zoom,
            defaultPdfLayout = layout,
            rememberLastPage = prefs.getBoolean(KEY_REMEMBER_PAGE, true),
            screenOrientation = orientation,
            saveBehavior = save,
            trackRecentDocuments = prefs.getBoolean(KEY_TRACK_RECENT, true)
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putString(KEY_THEME, updated.themeMode.name)
            .putString(KEY_ZOOM, updated.defaultZoomMode.name)
            .putString(KEY_PDF_LAYOUT, updated.defaultPdfLayout.name)
            .putBoolean(KEY_REMEMBER_PAGE, updated.rememberLastPage)
            .putString(KEY_ORIENTATION, updated.screenOrientation.name)
            .putString(KEY_SAVE_BEHAVIOR, updated.saveBehavior.name)
            .putBoolean(KEY_TRACK_RECENT, updated.trackRecentDocuments)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ZOOM = "default_zoom"
        private const val KEY_PDF_LAYOUT = "default_pdf_layout"
        private const val KEY_REMEMBER_PAGE = "remember_last_page"
        private const val KEY_ORIENTATION = "screen_orientation"
        private const val KEY_SAVE_BEHAVIOR = "save_behavior"
        private const val KEY_TRACK_RECENT = "track_recent"
    }
}
