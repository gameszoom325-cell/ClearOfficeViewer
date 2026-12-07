package com.clearoffice.viewer.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clearoffice.viewer.ClearOfficeApplication
import com.clearoffice.viewer.data.model.AppSettings
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.HistoryRecord
import com.clearoffice.viewer.data.model.SortOrder
import com.clearoffice.viewer.data.model.StorageLocationSummary
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class PrimaryTab {
    HOME, FILES, HISTORY, SETTINGS
}

sealed interface AppRoute {
    data class Main(val tab: PrimaryTab) : AppRoute
    data class RecentDocuments(val initialFilter: DocumentKind? = null) : AppRoute
    data class Viewer(val doc: OpenedDocumentInfo, val initialPage: Int = 1) : AppRoute
}

class ClearOfficeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ClearOfficeApplication
    val settings: StateFlow<AppSettings> = app.settingsRepo.settings
    val pdfEngine get() = app.pdfEngine
    val fileScanner get() = app.fileScanner

    private val _route = MutableStateFlow<AppRoute>(AppRoute.Main(PrimaryTab.HOME))
    val route: StateFlow<AppRoute> = _route.asStateFlow()

    private val backStack = mutableListOf<AppRoute>()

    private val _history = MutableStateFlow<List<HistoryRecord>>(emptyList())
    val history: StateFlow<List<HistoryRecord>> = _history.asStateFlow()

    private val _deviceDocuments = MutableStateFlow<List<DeviceFileItem>>(emptyList())
    val deviceDocuments: StateFlow<List<DeviceFileItem>> = _deviceDocuments.asStateFlow()

    private val _storageLocations = MutableStateFlow<List<StorageLocationSummary>>(emptyList())
    val storageLocations: StateFlow<List<StorageLocationSummary>> = _storageLocations.asStateFlow()

    private val _currentBrowserDir = MutableStateFlow<String?>(null)
    val currentBrowserDir: StateFlow<String?> = _currentBrowserDir.asStateFlow()

    private val _browserFiles = MutableStateFlow<List<DeviceFileItem>>(emptyList())
    val browserFiles: StateFlow<List<DeviceFileItem>> = _browserFiles.asStateFlow()

    private val _homeIsGrid = MutableStateFlow(false)
    val homeIsGrid: StateFlow<Boolean> = _homeIsGrid.asStateFlow()

    private val _recentIsGrid = MutableStateFlow(false)
    val recentIsGrid: StateFlow<Boolean> = _recentIsGrid.asStateFlow()

    private val _hasAllFilesAccess = MutableStateFlow(app.fileScanner.hasAllFilesAccess())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        refreshLibraryAndStorage()
    }

    fun refreshLibraryAndStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            _hasAllFilesAccess.value = app.fileScanner.hasAllFilesAccess()
            _history.value = app.historyDb.getAllEntries()
            _storageLocations.value = app.fileScanner.getStorageLocations()
            _deviceDocuments.value = app.fileScanner.scanAllDeviceDocuments()
            val dir = _currentBrowserDir.value
            if (dir != null) {
                _browserFiles.value = app.fileScanner.listDirectory(dir)
            } else {
                // Pre-populate default folder files (Downloads or Documents or Imported)
                val docsDir = app.fileScanner.getStorageLocations()
                    .firstOrNull { it.id == "documents" }?.directoryPath
                if (docsDir != null) {
                    _browserFiles.value = app.fileScanner.listDirectory(docsDir)
                }
            }
        }
    }

    fun selectTab(tab: PrimaryTab) {
        backStack.clear()
        _route.value = AppRoute.Main(tab)
    }

    fun openRecentDocumentsScreen(initialFilter: DocumentKind? = null) {
        backStack.add(_route.value)
        _route.value = AppRoute.RecentDocuments(initialFilter)
    }

    fun toggleHomeGrid() {
        _homeIsGrid.value = !_homeIsGrid.value
    }

    fun toggleRecentGrid() {
        _recentIsGrid.value = !_recentIsGrid.value
    }

    fun browseDirectory(path: String?) {
        _currentBrowserDir.value = path
        viewModelScope.launch(Dispatchers.IO) {
            _browserFiles.value = if (path != null) {
                app.fileScanner.listDirectory(path)
            } else {
                val docsDir = app.fileScanner.getStorageLocations()
                    .firstOrNull { it.id == "documents" }?.directoryPath
                if (docsDir != null) app.fileScanner.listDirectory(docsDir) else emptyList()
            }
        }
    }

    fun navigateUpDirectory(): Boolean {
        val current = _currentBrowserDir.value ?: return false
        val rootPath = android.os.Environment.getExternalStorageDirectory().absolutePath
        if (current == rootPath || current == app.fileScanner.importedDirectory().absolutePath) {
            browseDirectory(null)
            return true
        }
        val parent = File(current).parentFile
        if (parent != null && parent.exists() && parent.canRead()) {
            browseDirectory(parent.absolutePath)
        } else {
            browseDirectory(null)
        }
        return true
    }

    fun openUri(uri: Uri, persistImportCopy: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val prepared = app.fileScanner.prepareDocumentForOpening(uri, persistImportCopy = persistImportCopy)
            if (prepared == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Unable to read the selected document.", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            openPreparedDocument(prepared)
        }
    }

    fun openMultipleUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var firstDoc: OpenedDocumentInfo? = null
            for ((index, u) in uris.withIndex()) {
                val info = app.fileScanner.prepareDocumentForOpening(u, persistImportCopy = true)
                if (info != null) {
                    if (settings.value.trackRecentDocuments) {
                        app.historyDb.recordDocumentOpen(
                            documentKey = info.documentKey,
                            uriString = info.uri.toString(),
                            localPath = info.localFile.absolutePath,
                            displayName = info.displayName,
                            extension = info.extension,
                            kind = info.kind,
                            sizeBytes = info.sizeBytes
                        )
                    }
                    if (index == 0) firstDoc = info
                }
            }
            _history.value = app.historyDb.getAllEntries()
            _storageLocations.value = app.fileScanner.getStorageLocations()
            _deviceDocuments.value = app.fileScanner.scanAllDeviceDocuments()

            if (firstDoc != null) {
                val startPage = resolveInitialPage(firstDoc.documentKey)
                withContext(Dispatchers.Main) {
                    pushRoute(AppRoute.Viewer(firstDoc, startPage))
                }
            }
        }
    }

    fun openDeviceFile(item: DeviceFileItem) {
        if (item.isDirectory && item.filePath != null) {
            browseDirectory(item.filePath)
            return
        }
        openUri(item.uri, persistImportCopy = false)
    }

    fun openHistoryEntry(entry: HistoryRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            val local = entry.localPath?.let { File(it) }
            val prepared = when {
                local != null && local.exists() -> OpenedDocumentInfo(
                    documentKey = entry.documentKey,
                    uri = Uri.parse(entry.uriString),
                    localFile = local,
                    displayName = entry.displayName,
                    extension = entry.extension,
                    kind = entry.kind,
                    sizeBytes = local.length(),
                    canWriteOriginal = local.canWrite()
                )
                else -> app.fileScanner.prepareDocumentForOpening(Uri.parse(entry.uriString), persistImportCopy = false)
            }
            if (prepared == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "File is no longer accessible: ${entry.displayName}", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            openPreparedDocument(prepared)
        }
    }

    private suspend fun openPreparedDocument(doc: OpenedDocumentInfo) {
        val prev = app.historyDb.getByKey(doc.documentKey)
        val initialPage = if (settings.value.rememberLastPage && prev != null) {
            prev.lastPageOrSlide.coerceAtLeast(1)
        } else {
            1
        }

        if (settings.value.trackRecentDocuments) {
            app.historyDb.recordDocumentOpen(
                documentKey = doc.documentKey,
                uriString = doc.uri.toString(),
                localPath = doc.localFile.absolutePath,
                displayName = doc.displayName,
                extension = doc.extension,
                kind = doc.kind,
                sizeBytes = doc.sizeBytes,
                totalPagesOrSlides = prev?.totalPagesOrSlides ?: 1,
                extraSummary = prev?.extraSummary.orEmpty()
            )
            _history.value = app.historyDb.getAllEntries()
        }

        withContext(Dispatchers.Main) {
            pushRoute(AppRoute.Viewer(doc, initialPage))
        }
    }

    private fun resolveInitialPage(documentKey: String): Int {
        if (!settings.value.rememberLastPage) return 1
        return app.historyDb.getByKey(documentKey)?.lastPageOrSlide?.coerceAtLeast(1) ?: 1
    }

    fun updateDocumentProgress(
        documentKey: String,
        pageOrSlide: Int,
        totalPagesOrSlides: Int,
        extraSummary: String = ""
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyDb.updateProgress(documentKey, pageOrSlide, totalPagesOrSlides, extraSummary)
            _history.value = app.historyDb.getAllEntries()
        }
    }

    fun notifySavedPdf(documentKey: String, savedFile: File, destUri: Uri?) {
        viewModelScope.launch(Dispatchers.IO) {
            val size = savedFile.length()
            app.historyDb.updateDocumentLocation(
                documentKey = documentKey,
                uriString = (destUri ?: Uri.fromFile(savedFile)).toString(),
                localPath = savedFile.absolutePath,
                sizeBytes = size
            )
            _history.value = app.historyDb.getAllEntries()
            _storageLocations.value = app.fileScanner.getStorageLocations()
            _deviceDocuments.value = app.fileScanner.scanAllDeviceDocuments()
        }
    }

    fun removeFromHistory(documentKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyDb.removeEntry(documentKey)
            _history.value = app.historyDb.getAllEntries()
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyDb.clearAll()
            _history.value = emptyList()
        }
    }

    fun togglePin(documentKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.historyDb.togglePin(documentKey)
            _history.value = app.historyDb.getAllEntries()
        }
    }

    fun importFileCopy(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val info = app.fileScanner.prepareDocumentForOpening(uri, persistImportCopy = true)
            if (info != null) {
                refreshLibraryAndStorage()
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Imported ${info.displayName}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun shareFile(localFile: File?, uriString: String, mimeHint: String = "*/*") {
        try {
            val shareUri: Uri = if (localFile != null && localFile.exists()) {
                FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", localFile)
            } else {
                Uri.parse(uriString)
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeHint
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, "Share document").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            Toast.makeText(app, "Unable to share this file.", Toast.LENGTH_SHORT).show()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        app.settingsRepo.update(transform)
    }

    fun navigateBack(): Boolean {
        val current = _route.value
        if (backStack.isNotEmpty()) {
            _route.value = backStack.removeAt(backStack.lastIndex)
            return true
        }
        return when (current) {
            is AppRoute.Viewer -> {
                _route.value = AppRoute.Main(PrimaryTab.HOME)
                true
            }
            is AppRoute.RecentDocuments -> {
                _route.value = AppRoute.Main(PrimaryTab.HOME)
                true
            }
            is AppRoute.Main -> {
                if (current.tab == PrimaryTab.FILES && navigateUpDirectory()) {
                    true
                } else if (current.tab != PrimaryTab.HOME) {
                    _route.value = AppRoute.Main(PrimaryTab.HOME)
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun pushRoute(next: AppRoute) {
        val cur = _route.value
        if (cur !is AppRoute.Viewer) {
            backStack.add(cur)
        }
        _route.value = next
    }

    companion object {
        fun sortHistory(items: List<HistoryRecord>, order: SortOrder): List<HistoryRecord> {
            return when (order) {
                SortOrder.LAST_OPENED -> items.sortedWith(compareByDescending<HistoryRecord> { it.pinned }.thenByDescending { it.lastOpenedEpochMs })
                SortOrder.NAME_ASC -> items.sortedWith(compareBy<HistoryRecord> { it.displayName.lowercase() })
                SortOrder.SIZE_DESC -> items.sortedByDescending { it.sizeBytes }
                SortOrder.TYPE -> items.sortedWith(compareBy<HistoryRecord> { it.kind.shortLabel }.thenBy { it.displayName.lowercase() })
            }
        }

        fun sortDeviceFiles(items: List<DeviceFileItem>, order: SortOrder): List<DeviceFileItem> {
            val dirs = items.filter { it.isDirectory }.sortedBy { it.displayName.lowercase() }
            val files = when (order) {
                SortOrder.LAST_OPENED -> items.filter { !it.isDirectory }.sortedByDescending { it.lastModifiedEpochMs }
                SortOrder.NAME_ASC -> items.filter { !it.isDirectory }.sortedBy { it.displayName.lowercase() }
                SortOrder.SIZE_DESC -> items.filter { !it.isDirectory }.sortedByDescending { it.sizeBytes }
                SortOrder.TYPE -> items.filter { !it.isDirectory }.sortedWith(compareBy<DeviceFileItem> { it.kind.shortLabel }.thenBy { it.displayName.lowercase() })
            }
            return dirs + files
        }
    }
}
