package com.clearoffice.viewer.data.model

enum class ThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System")
}

enum class DefaultZoomMode(val label: String, val scale: Float) {
    FIT_WIDTH("Fit to width", 1.0f),
    ZOOM_100("100%", 1.0f),
    ZOOM_125("125%", 1.25f),
    ZOOM_150("150%", 1.50f)
}

enum class PdfLayoutMode(val label: String) {
    CONTINUOUS("Continuous vertical scroll"),
    SINGLE_PAGE("Single page")
}

enum class ScreenOrientationMode(val label: String) {
    AUTO("Auto-rotate"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

enum class SaveBehaviorMode(val label: String) {
    PROMPT("Prompt before overwriting original"),
    OVERWRITE("Overwrite original when possible"),
    SAVE_AS_COPY("Always save as new copy")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val defaultZoomMode: DefaultZoomMode = DefaultZoomMode.FIT_WIDTH,
    val defaultPdfLayout: PdfLayoutMode = PdfLayoutMode.CONTINUOUS,
    val rememberLastPage: Boolean = true,
    val screenOrientation: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    val saveBehavior: SaveBehaviorMode = SaveBehaviorMode.PROMPT,
    val trackRecentDocuments: Boolean = true
)
