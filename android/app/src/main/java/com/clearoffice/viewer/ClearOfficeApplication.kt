package com.clearoffice.viewer

import android.app.Application
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.data.storage.HistoryDatabaseHelper
import com.clearoffice.viewer.data.storage.SettingsRepository
import com.clearoffice.viewer.engine.pdf.PdfEngine

class ClearOfficeApplication : Application() {
    val historyDb: HistoryDatabaseHelper by lazy { HistoryDatabaseHelper(this) }
    val settingsRepo: SettingsRepository by lazy { SettingsRepository(this) }
    val fileScanner: DeviceFileScanner by lazy { DeviceFileScanner(this) }
    val pdfEngine: PdfEngine by lazy { PdfEngine(this) }
}
