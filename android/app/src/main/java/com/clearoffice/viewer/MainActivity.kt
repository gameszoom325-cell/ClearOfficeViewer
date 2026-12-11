package com.clearoffice.viewer

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.ScreenOrientationMode
import com.clearoffice.viewer.data.model.ThemeMode
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.ui.AppRoute
import com.clearoffice.viewer.ui.ClearOfficeViewModel
import com.clearoffice.viewer.ui.PrimaryTab
import com.clearoffice.viewer.ui.components.StitchBottomNavBar
import com.clearoffice.viewer.ui.screens.FileBrowserScreen
import com.clearoffice.viewer.ui.screens.HistoryScreen
import com.clearoffice.viewer.ui.screens.HomeScreen
import com.clearoffice.viewer.ui.screens.ImageViewerScreen
import com.clearoffice.viewer.ui.screens.PdfViewerScreen
import com.clearoffice.viewer.ui.screens.PowerPointViewerScreen
import com.clearoffice.viewer.ui.screens.RecentDocumentsScreen
import com.clearoffice.viewer.ui.screens.SettingsScreen
import com.clearoffice.viewer.ui.screens.SpreadsheetViewerScreen
import com.clearoffice.viewer.ui.screens.WordViewerScreen
import com.clearoffice.viewer.ui.screens.XmlViewerScreen
import com.clearoffice.viewer.ui.theme.ClearOffice
import com.clearoffice.viewer.ui.theme.ClearOfficeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ClearOfficeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val route by viewModel.route.collectAsState()
            val history by viewModel.history.collectAsState()
            val deviceDocuments by viewModel.deviceDocuments.collectAsState()
            val storageLocations by viewModel.storageLocations.collectAsState()
            val currentBrowserDir by viewModel.currentBrowserDir.collectAsState()
            val browserFiles by viewModel.browserFiles.collectAsState()
            val homeIsGrid by viewModel.homeIsGrid.collectAsState()
            val recentIsGrid by viewModel.recentIsGrid.collectAsState()
            val hasAllFilesAccess by viewModel.hasAllFilesAccess.collectAsState()

            // Sync Screen Orientation preference cleanly
            LaunchedEffect(settings.screenOrientation) {
                requestedOrientation = when (settings.screenOrientation) {
                    ScreenOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }

            // Runtime permissions / SAF pickers
            val openDocumentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) viewModel.openUri(uri, persistImportCopy = false)
            }

            val importMultipleLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris: List<Uri> ->
                if (uris.isNotEmpty()) viewModel.openMultipleUris(uris)
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshLibraryAndStorage()
            }

            val manageAllFilesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                viewModel.refreshLibraryAndStorage()
            }

            fun requestDeviceStorageAccess() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val manageIntent = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    runCatching { manageAllFilesLauncher.launch(manageIntent) }
                        .onFailure {
                            manageAllFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                } else {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        )
                    )
                }
            }

            // Refresh library whenever user switches back to main tabs
            LaunchedEffect(route) {
                if (route is AppRoute.Main) {
                    viewModel.refreshLibraryAndStorage()
                }
            }

            // System back button navigation
            BackHandler(enabled = route !is AppRoute.Main || (route as? AppRoute.Main)?.tab != PrimaryTab.HOME || currentBrowserDir != null) {
                viewModel.navigateBack()
            }

            ClearOfficeTheme(themeMode = settings.themeMode) {
                val systemDark = isSystemInDarkTheme()
                val isImageTheater = (route as? AppRoute.Viewer)?.doc?.kind == DocumentKind.IMAGE
                val darkIcons = when {
                    isImageTheater -> false
                    settings.themeMode == ThemeMode.DARK -> false
                    settings.themeMode == ThemeMode.LIGHT -> true
                    else -> !systemDark
                }
                val view = LocalView.current
                DisposableEffect(view, darkIcons) {
                    val window = this@MainActivity.window
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = darkIcons
                    controller.isAppearanceLightNavigationBars = darkIcons
                    onDispose {}
                }

                when (val cur = route) {
                    is AppRoute.Main -> {
                        Scaffold(
                            containerColor = ClearOffice.colors.background,
                            bottomBar = {
                                StitchBottomNavBar(
                                    currentTab = cur.tab,
                                    onSelectTab = viewModel::selectTab
                                )
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = innerPadding.calculateBottomPadding())
                            ) {
                                when (cur.tab) {
                                    PrimaryTab.HOME -> HomeScreen(
                                        history = history,
                                        deviceDocuments = deviceDocuments,
                                        isGrid = homeIsGrid,
                                        onToggleGrid = viewModel::toggleHomeGrid,
                                        onQuickAccessKind = { kind -> viewModel.openRecentDocumentsScreen(kind) },
                                        onOpenRecentAll = { viewModel.openRecentDocumentsScreen(null) },
                                        onOpenFilesTab = { viewModel.selectTab(PrimaryTab.FILES) },
                                        onLaunchFilePicker = { openDocumentLauncher.launch(arrayOf("*/*")) },
                                        onLaunchImportPicker = { importMultipleLauncher.launch(arrayOf("*/*")) },
                                        onOpenHistory = viewModel::openHistoryEntry,
                                        onOpenDeviceFile = viewModel::openDeviceFile,
                                        onTogglePin = viewModel::togglePin,
                                        onRemoveHistory = viewModel::removeFromHistory,
                                        onShareFile = { f, uri -> viewModel.shareFile(f, uri) },
                                        onImportCopy = viewModel::importFileCopy
                                    )

                                    PrimaryTab.FILES -> FileBrowserScreen(
                                        storageLocations = storageLocations,
                                        currentDirPath = currentBrowserDir,
                                        folderFiles = browserFiles,
                                        deviceDocuments = deviceDocuments,
                                        hasAllFilesAccess = hasAllFilesAccess,
                                        onRequestStoragePermission = ::requestDeviceStorageAccess,
                                        onSelectLocation = viewModel::browseDirectory,
                                        onNavigateUp = { viewModel.navigateUpDirectory() },
                                        onImportPicker = { importMultipleLauncher.launch(arrayOf("*/*")) },
                                        onOpenFile = viewModel::openDeviceFile,
                                        onImportCopy = viewModel::importFileCopy,
                                        onShareFile = { f, uri -> viewModel.shareFile(f, uri) }
                                    )

                                    PrimaryTab.HISTORY -> HistoryScreen(
                                        history = history,
                                        onOpenHistory = viewModel::openHistoryEntry,
                                        onRemoveEntry = viewModel::removeFromHistory,
                                        onClearAll = viewModel::clearAllHistory
                                    )

                                    PrimaryTab.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        onUpdateSettings = viewModel::updateSettings
                                    )
                                }
                            }
                        }
                    }

                    is AppRoute.RecentDocuments -> {
                        RecentDocumentsScreen(
                            initialFilter = cur.initialFilter,
                            history = history,
                            deviceDocuments = deviceDocuments,
                            isGrid = recentIsGrid,
                            onToggleGrid = viewModel::toggleRecentGrid,
                            onBack = { viewModel.navigateBack() },
                            onOpenHistory = viewModel::openHistoryEntry,
                            onOpenDeviceFile = viewModel::openDeviceFile,
                            onTogglePin = viewModel::togglePin,
                            onRemoveHistory = viewModel::removeFromHistory,
                            onShareFile = { f, uri -> viewModel.shareFile(f, uri) }
                        )
                    }

                    is AppRoute.Viewer -> {
                        val doc = cur.doc
                        when (doc.kind) {
                            DocumentKind.PDF -> PdfViewerScreen(
                                doc = doc,
                                initialPage = cur.initialPage,
                                settings = settings,
                                pdfEngine = viewModel.pdfEngine,
                                fileScanner = viewModel.fileScanner,
                                onProgressChanged = { page, total ->
                                    viewModel.updateDocumentProgress(doc.documentKey, page, total)
                                },
                                onSavedPdf = { file, destUri ->
                                    viewModel.notifySavedPdf(doc.documentKey, file, destUri)
                                },
                                onBack = { viewModel.navigateBack() },
                                onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString(), "application/pdf") }
                            )

                            DocumentKind.WORD -> WordViewerScreen(
                                doc = doc,
                                initialPage = cur.initialPage,
                                onProgressChanged = { page, total ->
                                    viewModel.updateDocumentProgress(doc.documentKey, page, total)
                                },
                                onBack = { viewModel.navigateBack() },
                                onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString()) }
                            )

                            DocumentKind.POWERPOINT -> PowerPointViewerScreen(
                                doc = doc,
                                initialSlide = cur.initialPage,
                                onProgressChanged = { slide, total ->
                                    viewModel.updateDocumentProgress(doc.documentKey, slide, total)
                                },
                                onBack = { viewModel.navigateBack() },
                                onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString()) }
                            )

                            DocumentKind.EXCEL -> SpreadsheetViewerScreen(
                                doc = doc,
                                onProgressChanged = { sheetCount, summary ->
                                    viewModel.updateDocumentProgress(doc.documentKey, 1, sheetCount, summary)
                                },
                                onBack = { viewModel.navigateBack() },
                                onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString()) }
                            )

                            DocumentKind.IMAGE -> {
                                val siblingImages = remember(deviceDocuments, doc.documentKey) {
                                    deviceDocuments.filter { !it.isDirectory && it.kind == DocumentKind.IMAGE }
                                }
                                ImageViewerScreen(
                                    doc = doc,
                                    siblingImages = siblingImages,
                                    onOpenSiblingImage = viewModel::openDeviceFile,
                                    onProgressChanged = { dims ->
                                        viewModel.updateDocumentProgress(doc.documentKey, 1, 1, dims)
                                    },
                                    onBack = { viewModel.navigateBack() },
                                    onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString(), "image/*") }
                                )
                            }

                            DocumentKind.XML -> XmlViewerScreen(
                                doc = doc,
                                onProgressChanged = { summary ->
                                    viewModel.updateDocumentProgress(doc.documentKey, 1, 1, summary)
                                },
                                onBack = { viewModel.navigateBack() },
                                onShare = { viewModel.shareFile(doc.localFile, doc.uri.toString(), "application/xml") }
                            )

                            DocumentKind.HTML, DocumentKind.UNKNOWN -> HtmlFallbackViewer(
                                doc = doc,
                                onBack = { viewModel.navigateBack() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
        if (uri != null) {
            viewModel.openUri(uri, persistImportCopy = false)
        }
    }
}

@Composable
private fun HtmlFallbackViewer(
    doc: OpenedDocumentInfo,
    onBack: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .navigationBarsPadding()
    ) {
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.onSurface)
                    }
                    Text(doc.displayName, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }
        }
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewClient = WebViewClient()
                    settings.javaScriptEnabled = false
                    loadUrl(Uri.fromFile(doc.localFile).toString())
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
