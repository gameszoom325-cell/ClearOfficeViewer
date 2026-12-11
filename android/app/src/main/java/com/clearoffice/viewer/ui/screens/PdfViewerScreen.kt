package com.clearoffice.viewer.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ArrowOutward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.StrikethroughS
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearoffice.viewer.data.model.AppSettings
import com.clearoffice.viewer.data.model.PdfLayoutMode
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.pdf.AnnotationTool
import com.clearoffice.viewer.engine.pdf.LoadedPdfDocument
import com.clearoffice.viewer.engine.pdf.NormPoint
import com.clearoffice.viewer.engine.pdf.NormRect
import com.clearoffice.viewer.engine.pdf.PdfAnnotationItem
import com.clearoffice.viewer.engine.pdf.PdfEngine
import com.clearoffice.viewer.engine.pdf.PdfMutationAction
import com.clearoffice.viewer.engine.pdf.PdfPageAnalysis
import com.clearoffice.viewer.engine.pdf.PdfRendererHolder
import com.clearoffice.viewer.engine.pdf.PdfSearchMatch
import com.clearoffice.viewer.engine.pdf.PdfTextEditItem
import com.clearoffice.viewer.engine.pdf.PdfTextLine
import com.clearoffice.viewer.engine.pdf.TextEditKind
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class PdfViewMode {
    READER,
    ANNOTATION,
    TEXT_EDIT,
    SEARCH
}

private enum class DrawerTab(val label: String) {
    THUMBNAILS("Pages"),
    CONTENTS("Contents"),
    BOOKMARKS("Bookmarks"),
    ANNOTATIONS("Notes")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    doc: OpenedDocumentInfo,
    initialPage: Int,
    settings: AppSettings,
    pdfEngine: PdfEngine,
    fileScanner: DeviceFileScanner,
    onProgressChanged: (page: Int, totalPages: Int) -> Unit,
    onSavedPdf: (savedFile: File, destUri: Uri?) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var viewMode by remember(doc.documentKey) { mutableStateOf(PdfViewMode.READER) }
    var layoutMode by remember(doc.documentKey) { mutableStateOf(settings.defaultPdfLayout) }
    var currentPage by remember(doc.documentKey) { mutableIntStateOf(initialPage.coerceAtLeast(1)) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(settings.defaultZoomMode.scale) }
    var rotationDeg by remember(doc.documentKey) { mutableFloatStateOf(0f) }

    var holder by remember(doc.documentKey) { mutableStateOf<PdfRendererHolder?>(null) }
    var docMeta by remember(doc.documentKey) { mutableStateOf<LoadedPdfDocument?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var renderEpoch by remember { mutableIntStateOf(0) }

    val pageAnalyses = remember(doc.documentKey) { mutableStateMapOf<Int, PdfPageAnalysis>() }
    val annotations = remember(doc.documentKey) { mutableStateListOf<PdfAnnotationItem>() }
    val removedExistingByPage = remember(doc.documentKey) { mutableStateMapOf<Int, MutableSet<String>>() }
    val textEdits = remember(doc.documentKey) { mutableStateListOf<PdfTextEditItem>() }
    val userBookmarks = remember(doc.documentKey) { mutableStateListOf<Int>() }

    val undoStack = remember(doc.documentKey) { mutableStateListOf<PdfMutationAction>() }
    val redoStack = remember(doc.documentKey) { mutableStateListOf<PdfMutationAction>() }

    // Annotation Mode state
    var activeTool by remember { mutableStateOf(AnnotationTool.HIGHLIGHT) }
    var activeAnnoColor by remember { mutableStateOf(0xFFFEF08AL) } // highlight-yellow

    // Text Editing Mode state
    var isAddAnnotationTextSubMode by remember { mutableStateOf(false) }
    var selectedTextLine by remember { mutableStateOf<PdfTextLine?>(null) }
    var selectedTextEdit by remember { mutableStateOf<PdfTextEditItem?>(null) }
    var editFontSizePt by remember { mutableFloatStateOf(11f) }
    var editColorArgb by remember { mutableStateOf(0xFF202124L) }
    var awaitingMoveTap by remember { mutableStateOf(false) }
    var awaitingNewTextTap by remember { mutableStateOf(false) }

    // Search Mode state
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PdfSearchMatch>>(emptyList()) }
    var activeSearchIdx by remember { mutableIntStateOf(0) }
    var isSearching by remember { mutableStateOf(false) }

    // Dialogs & Drawers
    var showEditChoiceMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showContentsDrawer by remember { mutableStateOf(false) }
    var drawerTab by remember { mutableStateOf(DrawerTab.THUMBNAILS) }
    var showNoteDialogFor by remember { mutableStateOf<Pair<Int, NormRect>?>(null) }
    var noteInput by remember { mutableStateOf("") }
    var showFreeTextDialogFor by remember { mutableStateOf<Triple<Int, NormRect, PdfTextEditItem?>?>(null) }
    var textEditInput by remember { mutableStateOf("") }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showZoomMenu by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var viewportRootBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    val listState = rememberLazyListState()
    val singleVScrollState = rememberScrollState()
    val hScrollState = rememberScrollState()
    val density = LocalDensity.current

    val unsavedCount = undoStack.size

    // Open PdfRenderer + inspect PDF structure on IO thread
    DisposableEffect(doc.localFile.absolutePath) {
        onDispose {
            holder?.close()
            holder = null
        }
    }

    LaunchedEffect(doc.localFile.absolutePath, renderEpoch) {
        loadError = null
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val h = pdfEngine.openRenderer(doc.localFile)
                val (meta, existingAnnos) = pdfEngine.inspectDocument(doc.localFile)
                Triple(h, meta, existingAnnos)
            }
        }
        opened.onSuccess { (newHolder, meta, existingAnnos) ->
            holder?.close()
            holder = newHolder
            docMeta = meta
            if (renderEpoch == 0) {
                annotations.clear()
                annotations.addAll(existingAnnos)
            }
            val safePage = currentPage.coerceIn(1, meta.pageCount.coerceAtLeast(1))
            currentPage = safePage
            onProgressChanged(safePage, meta.pageCount)
            if (layoutMode == PdfLayoutMode.CONTINUOUS && safePage > 1) {
                listState.scrollToItem(safePage - 1)
            }
        }.onFailure { err ->
            loadError = err.message ?: "Unable to open PDF."
        }
    }

    // Extract text coordinates lazily for the active page so selection, editing & search work smoothly
    LaunchedEffect(currentPage, viewMode, renderEpoch, docMeta) {
        val idx = currentPage - 1
        if (docMeta != null && idx >= 0 && !pageAnalyses.containsKey(idx)) {
            val analysis = withContext(Dispatchers.IO) {
                runCatching { pdfEngine.analyzePage(doc.localFile, idx) }.getOrNull()
            }
            if (analysis != null) {
                pageAnalyses[idx] = analysis
            }
        }
    }

    LaunchedEffect(currentPage, docMeta?.pageCount) {
        val meta = docMeta ?: return@LaunchedEffect
        onProgressChanged(currentPage, meta.pageCount)
    }

    // Back handler inside submodes returns cleanly to Reader
    BackHandler(enabled = viewMode != PdfViewMode.READER) {
        viewMode = PdfViewMode.READER
        awaitingMoveTap = false
        awaitingNewTextTap = false
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        if (destUri != null) {
            scope.launch {
                isSaving = true
                val tempDest = File(context.cacheDir, "save_as_${UUID.randomUUID()}.pdf")
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        pdfEngine.saveChangesToFile(
                            sourceFile = doc.localFile,
                            outputFile = tempDest,
                            annotations = annotations.toList(),
                            removedExistingNamesByPage = removedExistingByPage.mapValues { it.value.toSet() },
                            textEdits = textEdits.toList()
                        )
                        fileScanner.copyIntoUri(tempDest, destUri)
                    }.getOrDefault(false)
                }
                if (tempDest.exists()) tempDest.delete()
                isSaving = false
                if (ok) {
                    Toast.makeText(context, "Saved copy successfully", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Failed to save PDF copy", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun performSaveOverwrite() {
        scope.launch {
            isSaving = true
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    pdfEngine.saveChangesToFile(
                        sourceFile = doc.localFile,
                        outputFile = doc.localFile,
                        annotations = annotations.toList(),
                        removedExistingNamesByPage = removedExistingByPage.mapValues { it.value.toSet() },
                        textEdits = textEdits.toList()
                    )
                    if (doc.uri.scheme == "content") {
                        fileScanner.copyIntoUri(doc.localFile, doc.uri)
                    } else {
                        true
                    }
                }.getOrDefault(false)
            }
            isSaving = false
            if (ok) {
                undoStack.clear()
                redoStack.clear()
                textEdits.clear()
                removedExistingByPage.clear()
                pageAnalyses.clear()
                renderEpoch++
                onSavedPdf(doc.localFile, doc.uri)
                Toast.makeText(context, "Saved PDF changes", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Save failed; try Save as", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun applyMutation(action: PdfMutationAction) {
        when (action) {
            is PdfMutationAction.AddAnnotation -> annotations.add(action.item)
            is PdfMutationAction.RemoveAnnotation -> {
                annotations.removeAll { it.id == action.item.id }
                if (action.item.existingPdfName != null) {
                    removedExistingByPage.getOrPut(action.item.pageIndex) { mutableSetOf() }
                        .add(action.item.existingPdfName)
                }
            }
            is PdfMutationAction.UpsertTextEdit -> {
                if (action.previous != null) {
                    val idx = textEdits.indexOfFirst { it.id == action.previous.id }
                    if (idx >= 0) textEdits[idx] = action.updated else textEdits.add(action.updated)
                } else {
                    textEdits.add(action.updated)
                }
            }
            is PdfMutationAction.RemoveTextEdit -> {
                textEdits.removeAll { it.id == action.removed.id }
            }
        }
        undoStack.add(action)
        redoStack.clear()
    }

    fun performUndo() {
        val action = undoStack.removeLastOrNull() ?: return
        when (action) {
            is PdfMutationAction.AddAnnotation -> annotations.removeAll { it.id == action.item.id }
            is PdfMutationAction.RemoveAnnotation -> {
                annotations.add(action.item)
                if (action.item.existingPdfName != null) {
                    removedExistingByPage[action.item.pageIndex]?.remove(action.item.existingPdfName)
                }
            }
            is PdfMutationAction.UpsertTextEdit -> {
                if (action.previous != null) {
                    val idx = textEdits.indexOfFirst { it.id == action.updated.id }
                    if (idx >= 0) textEdits[idx] = action.previous
                } else {
                    textEdits.removeAll { it.id == action.updated.id }
                }
            }
            is PdfMutationAction.RemoveTextEdit -> textEdits.add(action.removed)
        }
        redoStack.add(action)
    }

    fun performRedo() {
        val action = redoStack.removeLastOrNull() ?: return
        when (action) {
            is PdfMutationAction.AddAnnotation -> annotations.add(action.item)
            is PdfMutationAction.RemoveAnnotation -> {
                annotations.removeAll { it.id == action.item.id }
                if (action.item.existingPdfName != null) {
                    removedExistingByPage.getOrPut(action.item.pageIndex) { mutableSetOf() }
                        .add(action.item.existingPdfName)
                }
            }
            is PdfMutationAction.UpsertTextEdit -> {
                if (action.previous != null) {
                    val idx = textEdits.indexOfFirst { it.id == action.previous.id }
                    if (idx >= 0) textEdits[idx] = action.updated else textEdits.add(action.updated)
                } else {
                    textEdits.add(action.updated)
                }
            }
            is PdfMutationAction.RemoveTextEdit -> textEdits.removeAll { it.id == action.removed.id }
        }
        undoStack.add(action)
    }

    // Live Search Execution
    LaunchedEffect(searchQuery, viewMode) {
        if (viewMode == PdfViewMode.SEARCH) {
            val q = searchQuery.trim()
            if (q.length >= 2) {
                isSearching = true
                val found = withContext(Dispatchers.IO) {
                    runCatching { pdfEngine.searchDocument(doc.localFile, q) }.getOrDefault(emptyList())
                }
                searchResults = found
                activeSearchIdx = 0
                if (found.isNotEmpty()) {
                    currentPage = found.first().pageIndex + 1
                }
                isSearching = false
            } else {
                searchResults = emptyList()
                activeSearchIdx = 0
            }
        }
    }

    // RENDER BASED ON ACTIVE STITCH SCREEN MODE
    when (viewMode) {
        PdfViewMode.SEARCH -> {
            // SCREEN 15: PDF Search
            PdfSearchScreen(
                doc = doc,
                pdfEngine = pdfEngine,
                holder = holder,
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                results = searchResults,
                activeIndex = activeSearchIdx,
                isSearching = isSearching,
                onPrevMatch = {
                    if (searchResults.isNotEmpty()) {
                        activeSearchIdx = if (activeSearchIdx > 0) activeSearchIdx - 1 else searchResults.lastIndex
                        currentPage = searchResults[activeSearchIdx].pageIndex + 1
                    }
                },
                onNextMatch = {
                    if (searchResults.isNotEmpty()) {
                        activeSearchIdx = (activeSearchIdx + 1) % searchResults.size
                        currentPage = searchResults[activeSearchIdx].pageIndex + 1
                    }
                },
                onSelectMatch = { idx ->
                    activeSearchIdx = idx
                    currentPage = searchResults[idx].pageIndex + 1
                },
                onClose = { viewMode = PdfViewMode.READER }
            )
        }

        PdfViewMode.READER, PdfViewMode.ANNOTATION, PdfViewMode.TEXT_EDIT -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c.background)
            ) {
                // TOP TOOLBAR FOR CURRENT MODE
                when (viewMode) {
                    PdfViewMode.READER -> {
                        // SCREEN 11 & 14: PDF Reader Top Bar
                        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to library", tint = c.onSurface, modifier = Modifier.size(22.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(doc.displayName, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "Page $currentPage of ${docMeta?.pageCount ?: 1} · ${(zoomScale * 100).roundToInt()}%",
                                                style = t.monoSm,
                                                color = c.textSecondary,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { viewMode = PdfViewMode.SEARCH }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Outlined.Search, "Search PDF", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                                        }
                                        val isBookmarked = currentPage in userBookmarks
                                        IconButton(
                                            onClick = {
                                                if (isBookmarked) userBookmarks.remove(currentPage)
                                                else userBookmarks.add(currentPage)
                                            },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                                contentDescription = "Bookmark page $currentPage",
                                                tint = if (isBookmarked) c.accent else c.onSurfaceSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Box {
                                            IconButton(onClick = { showEditChoiceMenu = true }, modifier = Modifier.size(36.dp)) {
                                                Icon(Icons.Outlined.BorderColor, "Annotate or edit PDF", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                                            }
                                            DropdownMenu(
                                                expanded = showEditChoiceMenu,
                                                onDismissRequest = { showEditChoiceMenu = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Annotate PDF (Highlight, Draw, Notes)") },
                                                    leadingIcon = { Icon(Icons.Outlined.Highlight, null) },
                                                    onClick = {
                                                        showEditChoiceMenu = false
                                                        viewMode = PdfViewMode.ANNOTATION
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Edit PDF text (Replace, Add, Move, Delete)") },
                                                    leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                                                    onClick = {
                                                        showEditChoiceMenu = false
                                                        viewMode = PdfViewMode.TEXT_EDIT
                                                    }
                                                )
                                            }
                                        }
                                        Box {
                                            IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(36.dp)) {
                                                Icon(Icons.Outlined.MoreVert, "More options", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                                            }
                                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("Annotation mode") },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        viewMode = PdfViewMode.ANNOTATION
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Edit PDF text mode") },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        viewMode = PdfViewMode.TEXT_EDIT
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Rotate 90°") },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        rotationDeg = (rotationDeg + 90f) % 360f
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Document properties") },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        showInfoDialog = true
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Share") },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        onShare()
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                            }
                        }
                    }

                    PdfViewMode.ANNOTATION, PdfViewMode.TEXT_EDIT -> {
                        // SCREEN 13 & SCREEN 5 Top Editing/Annotation Header
                        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.statusBarsPadding()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                viewMode = PdfViewMode.READER
                                                awaitingMoveTap = false
                                                awaitingNewTextTap = false
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Close, "Done", tint = c.onSurface, modifier = Modifier.size(20.dp))
                                        Text("Done", style = t.labelLg, color = c.onSurface)
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        IconButton(
                                            onClick = ::performUndo,
                                            enabled = undoStack.isNotEmpty(),
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.Undo,
                                                "Undo",
                                                tint = if (undoStack.isNotEmpty()) c.onSurface else c.textSecondary.copy(alpha = 0.4f),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = ::performRedo,
                                            enabled = redoStack.isNotEmpty(),
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.Redo,
                                                "Redo",
                                                tint = if (redoStack.isNotEmpty()) c.onSurface else c.textSecondary.copy(alpha = 0.4f),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.surface)
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .clickable(enabled = !isSaving) { saveAsLauncher.launch(doc.displayName) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text("Save as", style = t.labelSm, color = c.onSurface)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.accent)
                                                .clickable(enabled = !isSaving) { performSaveOverwrite() }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(if (isSaving) "..." else "Save", style = t.labelSm, color = c.onAccent)
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                            }
                        }

                        if (viewMode == PdfViewMode.ANNOTATION) {
                            // Toast banner matching Screen 13
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.accentContainer)
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, null, tint = c.onAccentContainer, modifier = Modifier.size(16.dp))
                                    Text(
                                        "Annotation mode active · $unsavedCount unsaved markups",
                                        style = t.bodySm,
                                        color = c.onAccentContainer
                                    )
                                }
                                Text("p. $currentPage", style = t.monoSm, color = c.onAccentContainer)
                            }
                            HorizontalDivider(thickness = 1.dp, color = c.border)
                        } else {
                            // Mode Switcher matching Screen 5: Edit PDF text vs Add text annotation
                            Column(modifier = Modifier.background(c.surface)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ModeSwitchPill(
                                        label = "Edit PDF text",
                                        icon = Icons.Outlined.EditNote,
                                        selected = !isAddAnnotationTextSubMode,
                                        onClick = { isAddAnnotationTextSubMode = false },
                                        modifier = Modifier.weight(1f)
                                    )
                                    ModeSwitchPill(
                                        label = "Add text annotation",
                                        icon = Icons.Outlined.AddComment,
                                        selected = isAddAnnotationTextSubMode,
                                        onClick = { isAddAnnotationTextSubMode = true },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                            }
                        }
                    }

                    PdfViewMode.SEARCH -> Unit
                }

                // Scanned PDF Info Notice (in Edit mode if page has no embedded text objects)
                val activeAnalysis = pageAnalyses[currentPage - 1]
                if ((viewMode == PdfViewMode.TEXT_EDIT || viewMode == PdfViewMode.ANNOTATION) &&
                    activeAnalysis != null && activeAnalysis.isLikelyScannedImageOnly
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFEF08A))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.AutoFixHigh, null, tint = Color(0xFFB06000), modifier = Modifier.size(16.dp))
                        Text(
                            "Scanned / image-only PDF page detected — you can add new text, notes, highlights, and drawings.",
                            style = t.bodySm,
                            color = Color(0xFF202124)
                        )
                    }
                }

                // MAIN PDF CANVAS AREA
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            viewportRootBounds = coords.boundsInRoot()
                        }
                        .pointerInput(viewMode, holder) {
                            awaitEachGesture {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        val zoomChange = event.calculateZoom()
                                        if (kotlin.math.abs(zoomChange - 1f) > 0.002f) {
                                            val oldZoom = zoomScale
                                            val newZoom = (oldZoom * zoomChange).coerceIn(0.5f, 5.0f)
                                            zoomScale = newZoom
                                            if (oldZoom > 0f) {
                                                val ratio = newZoom / oldZoom
                                                val centerX = hScrollState.value + size.width * 0.5f
                                                val nextScrollX = (centerX * ratio - size.width * 0.5f)
                                                    .roundToInt()
                                                    .coerceAtLeast(0)
                                                scope.launch { hScrollState.scrollTo(nextScrollX) }
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                    if (event.changes.none { it.pressed }) break
                                }
                            }
                        }
                ) {
                    val viewportW = maxWidth
                    val viewportH = maxHeight
                    val basePageWidthDp = (viewportW - 24.dp).coerceAtLeast(180.dp)
                    val pageWidthDp = basePageWidthDp * zoomScale
                    val scrollContentWidthDp = maxOf(viewportW, pageWidthDp + 24.dp)

                    when {
                        loadError != null -> {
                            Column(modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                                Text("Could not render PDF", style = t.headlineMd, color = c.error)
                                Spacer(Modifier.height(6.dp))
                                Text(loadError.orEmpty(), style = t.bodyMd, color = c.onSurfaceSecondary)
                            }
                        }
                        holder == null || docMeta == null -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = c.accent)
                        }
                        else -> {
                            val totalPages = docMeta!!.pageCount
                            if (viewMode == PdfViewMode.READER && layoutMode == PdfLayoutMode.CONTINUOUS) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .horizontalScroll(hScrollState, enabled = zoomScale > 1.02f)
                                ) {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier
                                            .width(scrollContentWidthDp)
                                            .fillMaxHeight(),
                                        contentPadding = PaddingValues(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        items(totalPages) { pageIdx ->
                                            // Update active page when scrolling
                                            LaunchedEffect(listState.firstVisibleItemIndex) {
                                                val vis = listState.firstVisibleItemIndex + 1
                                                if (vis in 1..totalPages && vis != currentPage) {
                                                    currentPage = vis
                                                }
                                            }
                                            PdfPageSurface(
                                                pageIndex = pageIdx,
                                                holder = holder!!,
                                                pdfEngine = pdfEngine,
                                                pageWidthDp = pageWidthDp,
                                                zoomScale = zoomScale,
                                                viewportRootBounds = viewportRootBounds,
                                                hScrollPx = hScrollState.value,
                                                vScrollPx = listState.firstVisibleItemScrollOffset,
                                                rotationDeg = rotationDeg,
                                                viewMode = viewMode,
                                                analysis = pageAnalyses[pageIdx],
                                                pageAnnotations = annotations.filter { it.pageIndex == pageIdx },
                                                pageTextEdits = textEdits.filter { it.pageIndex == pageIdx },
                                                selectedLineId = selectedTextLine?.id,
                                                activeTool = activeTool,
                                                activeColorArgb = activeAnnoColor,
                                                awaitingMoveTap = false,
                                                awaitingNewTextTap = false,
                                                onDoubleTapZoom = { normX ->
                                                    val targetZoom = if (zoomScale > 1.35f) 1.0f else 2.25f
                                                    zoomScale = targetZoom
                                                    if (targetZoom <= 1.05f) {
                                                        scope.launch { hScrollState.animateScrollTo(0) }
                                                    } else {
                                                        val vwPx = with(density) { viewportW.toPx() }
                                                        val targetPwPx = with(density) { (basePageWidthDp * targetZoom).toPx() }
                                                        val scrollTarget = (normX * targetPwPx - vwPx * 0.5f).roundToInt().coerceAtLeast(0)
                                                        scope.launch { hScrollState.animateScrollTo(scrollTarget) }
                                                    }
                                                },
                                                onSelectLine = { line ->
                                                    clipboard.setText(AnnotatedString(line.text))
                                                    Toast.makeText(context, "Copied line", Toast.LENGTH_SHORT).show()
                                                },
                                                onSelectEdit = {},
                                                onTapPage = { _, _ -> },
                                                onAddAnnotation = ::applyMutation,
                                                onRemoveAnnotation = { item -> applyMutation(PdfMutationAction.RemoveAnnotation(item)) },
                                                onRequestNoteDialog = { rect ->
                                                    noteInput = ""
                                                    showNoteDialogFor = pageIdx to rect
                                                },
                                                onRequestFreeTextDialog = { rect ->
                                                    textEditInput = ""
                                                    showFreeTextDialogFor = Triple(pageIdx, rect, null)
                                                }
                                            )
                                        }
                                    }
                                }
                            } else {
                                // Single-page / Annotation / Text-Editing focused page view
                                val pageIdx = (currentPage - 1).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .horizontalScroll(hScrollState, enabled = zoomScale > 1.02f)
                                        .verticalScroll(singleVScrollState)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(scrollContentWidthDp)
                                            .padding(12.dp),
                                        contentAlignment = Alignment.TopCenter
                                    ) {
                                        PdfPageSurface(
                                            pageIndex = pageIdx,
                                            holder = holder!!,
                                            pdfEngine = pdfEngine,
                                            pageWidthDp = pageWidthDp,
                                            zoomScale = zoomScale,
                                            viewportRootBounds = viewportRootBounds,
                                            hScrollPx = hScrollState.value,
                                            vScrollPx = singleVScrollState.value,
                                            rotationDeg = rotationDeg,
                                            viewMode = viewMode,
                                            analysis = pageAnalyses[pageIdx],
                                            pageAnnotations = annotations.filter { it.pageIndex == pageIdx },
                                            pageTextEdits = textEdits.filter { it.pageIndex == pageIdx },
                                            selectedLineId = selectedTextLine?.id,
                                            activeTool = activeTool,
                                            activeColorArgb = activeAnnoColor,
                                            awaitingMoveTap = awaitingMoveTap,
                                            awaitingNewTextTap = awaitingNewTextTap,
                                            onDoubleTapZoom = { normX ->
                                                val targetZoom = if (zoomScale > 1.35f) 1.0f else 2.25f
                                                zoomScale = targetZoom
                                                if (targetZoom <= 1.05f) {
                                                    scope.launch {
                                                        hScrollState.animateScrollTo(0)
                                                        singleVScrollState.animateScrollTo(0)
                                                    }
                                                } else {
                                                    val vwPx = with(density) { viewportW.toPx() }
                                                    val targetPwPx = with(density) { (basePageWidthDp * targetZoom).toPx() }
                                                    val scrollTarget = (normX * targetPwPx - vwPx * 0.5f).roundToInt().coerceAtLeast(0)
                                                    scope.launch { hScrollState.animateScrollTo(scrollTarget) }
                                                }
                                            },
                                            onSelectLine = { line ->
                                                selectedTextLine = line
                                                editFontSizePt = line.fontSizePt
                                                selectedTextEdit = textEdits.firstOrNull {
                                                    it.pageIndex == pageIdx && it.targetLineId == line.id
                                                }
                                            },
                                            onSelectEdit = { editItem ->
                                                selectedTextEdit = editItem
                                                editFontSizePt = editItem.fontSizePt
                                                editColorArgb = editItem.colorArgb
                                            },
                                            onTapPage = { normX, normY ->
                                                if (viewMode == PdfViewMode.TEXT_EDIT) {
                                                    if (awaitingMoveTap && (selectedTextEdit != null || selectedTextLine != null)) {
                                                        awaitingMoveTap = false
                                                        val curEdit = selectedTextEdit
                                                        val line = selectedTextLine
                                                        if (curEdit != null) {
                                                            val w = curEdit.currentRect.width
                                                            val h = curEdit.currentRect.height
                                                            val nextRect = NormRect(normX.coerceIn(0f, 0.9f), normY.coerceIn(0f, 0.95f), (normX + w).coerceAtMost(0.98f), (normY + h).coerceAtMost(0.98f))
                                                            val moved = curEdit.copy(currentRect = nextRect, kind = if (curEdit.kind == TextEditKind.ADD) TextEditKind.ADD else TextEditKind.MOVE)
                                                            applyMutation(PdfMutationAction.UpsertTextEdit(curEdit, moved))
                                                            selectedTextEdit = moved
                                                        } else if (line != null) {
                                                            val w = line.rect.width
                                                            val h = line.rect.height
                                                            val nextRect = NormRect(normX.coerceIn(0f, 0.9f), normY.coerceIn(0f, 0.95f), (normX + w).coerceAtMost(0.98f), (normY + h).coerceAtMost(0.98f))
                                                            val moved = PdfTextEditItem(
                                                                id = "edit_${UUID.randomUUID()}",
                                                                pageIndex = pageIdx,
                                                                kind = TextEditKind.MOVE,
                                                                targetLineId = line.id,
                                                                originalRect = line.rect,
                                                                currentRect = nextRect,
                                                                originalText = line.text,
                                                                editedText = line.text,
                                                                fontSizePt = editFontSizePt,
                                                                colorArgb = editColorArgb
                                                            )
                                                            applyMutation(PdfMutationAction.UpsertTextEdit(null, moved))
                                                            selectedTextEdit = moved
                                                        }
                                                    } else if (awaitingNewTextTap || isAddAnnotationTextSubMode) {
                                                        awaitingNewTextTap = false
                                                        val targetRect = NormRect(
                                                            normX.coerceIn(0.05f, 0.72f),
                                                            normY.coerceIn(0.05f, 0.90f),
                                                            (normX + 0.36f).coerceAtMost(0.95f),
                                                            (normY + 0.05f).coerceAtMost(0.96f)
                                                        )
                                                        textEditInput = ""
                                                        showFreeTextDialogFor = Triple(pageIdx, targetRect, null)
                                                    }
                                                }
                                            },
                                            onAddAnnotation = ::applyMutation,
                                            onRemoveAnnotation = { item -> applyMutation(PdfMutationAction.RemoveAnnotation(item)) },
                                            onRequestNoteDialog = { rect ->
                                                noteInput = ""
                                                showNoteDialogFor = pageIdx to rect
                                            },
                                            onRequestFreeTextDialog = { rect ->
                                                textEditInput = ""
                                                showFreeTextDialogFor = Triple(pageIdx, rect, null)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // BOTTOM TOOLBAR FOR CURRENT MODE
                when (viewMode) {
                    PdfViewMode.READER -> {
                        // SCREEN 11 & 14 Compact Bottom Reader Toolbar
                        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showContentsDrawer = true }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                                        Text("Contents", style = t.labelSm, color = c.onSurface)
                                    }

                                    val total = docMeta?.pageCount ?: 1
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(
                                            onClick = {
                                                if (currentPage > 1) {
                                                    currentPage--
                                                    if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                        scope.launch { listState.animateScrollToItem(currentPage - 1) }
                                                    }
                                                }
                                            },
                                            enabled = currentPage > 1,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Outlined.ChevronLeft, "Previous page", tint = c.onSurface, modifier = Modifier.size(20.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.surfaceSecondary)
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text("$currentPage / $total", style = t.monoSm, color = c.onSurface)
                                        }
                                        IconButton(
                                            onClick = {
                                                if (currentPage < total) {
                                                    currentPage++
                                                    if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                        scope.launch { listState.animateScrollToItem(currentPage - 1) }
                                                    }
                                                }
                                            },
                                            enabled = currentPage < total,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Outlined.ChevronRight, "Next page", tint = c.onSurface, modifier = Modifier.size(20.dp))
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        IconButton(
                                            onClick = {
                                                zoomScale = (zoomScale / 1.2f).coerceIn(0.5f, 5.0f)
                                                if (zoomScale <= 1.05f) scope.launch { hScrollState.animateScrollTo(0) }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.Remove, "Zoom out", tint = c.onSurface, modifier = Modifier.size(18.dp))
                                        }
                                        Box {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(c.surfaceSecondary)
                                                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                    .clickable { showZoomMenu = true }
                                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                                            ) {
                                                Text("${(zoomScale * 100).roundToInt()}%", style = t.monoSm, color = c.onSurface)
                                            }
                                            DropdownMenu(
                                                expanded = showZoomMenu,
                                                onDismissRequest = { showZoomMenu = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Fit to width (100%)") },
                                                    onClick = {
                                                        showZoomMenu = false
                                                        zoomScale = 1.0f
                                                        scope.launch { hScrollState.animateScrollTo(0) }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Fit to page") },
                                                    onClick = {
                                                        showZoomMenu = false
                                                        val h = holder
                                                        val vw = viewportRootBounds?.width ?: 1080f
                                                        val vh = viewportRootBounds?.height ?: 1600f
                                                        val ratio = if (h != null) pdfEngine.getPageAspectRatio(h, (currentPage - 1).coerceAtLeast(0)) else (612f / 792f)
                                                        val basePageH = (vw - 24f) / ratio.coerceAtLeast(0.2f)
                                                        val fitPageScale = ((vh - 24f) / basePageH.coerceAtLeast(1f)).coerceIn(0.5f, 1.0f)
                                                        zoomScale = fitPageScale
                                                        scope.launch { hScrollState.animateScrollTo(0) }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Reset zoom") },
                                                    onClick = {
                                                        showZoomMenu = false
                                                        zoomScale = 1.0f
                                                        scope.launch { hScrollState.animateScrollTo(0) }
                                                    }
                                                )
                                                HorizontalDivider()
                                                listOf(1.25f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { preset ->
                                                    DropdownMenuItem(
                                                        text = { Text("${(preset * 100).roundToInt()}%") },
                                                        onClick = {
                                                            showZoomMenu = false
                                                            zoomScale = preset
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = { zoomScale = (zoomScale * 1.2f).coerceIn(0.5f, 5.0f) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.Add, "Zoom in", tint = c.onSurface, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                layoutMode = if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                    PdfLayoutMode.SINGLE_PAGE
                                                } else {
                                                    PdfLayoutMode.CONTINUOUS
                                                }
                                                Toast.makeText(context, layoutMode.label, Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Outlined.ViewDay, "Page layout mode", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    PdfViewMode.ANNOTATION -> {
                        // SCREEN 13 Bottom Annotation Toolbar + Color Picker
                        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Highlight color", style = t.labelSm, color = c.onSurfaceSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        val swatches = listOf(
                                            0xFFFEF08AL to "Yellow",
                                            0xFFBBF7D0L to "Green",
                                            0xFFBFDBFEL to "Blue",
                                            0xFFC5221FL to "Red"
                                        )
                                        swatches.forEach { (argb, label) ->
                                            val sel = activeAnnoColor == argb
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(argb))
                                                    .border(
                                                        width = if (sel) 2.dp else 1.dp,
                                                        color = if (sel) c.accent else c.border,
                                                        shape = CircleShape
                                                    )
                                                    .clickable { activeAnnoColor = argb }
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val tools = listOf(
                                        AnnotationTool.SELECT to Icons.Outlined.TextFields,
                                        AnnotationTool.HIGHLIGHT to Icons.Outlined.Highlight,
                                        AnnotationTool.UNDERLINE to Icons.Outlined.FormatUnderlined,
                                        AnnotationTool.STRIKEOUT to Icons.Outlined.StrikethroughS,
                                        AnnotationTool.FREE_TEXT to Icons.Outlined.Title,
                                        AnnotationTool.NOTE to Icons.Outlined.StickyNote2,
                                        AnnotationTool.DRAW to Icons.Outlined.Draw,
                                        AnnotationTool.RECT to Icons.Outlined.CheckBoxOutlineBlank,
                                        AnnotationTool.CIRCLE to Icons.Outlined.Circle,
                                        AnnotationTool.ARROW to Icons.Outlined.ArrowOutward,
                                        AnnotationTool.ERASER to Icons.Outlined.AutoFixHigh
                                    )
                                    tools.forEach { (tool, icon) ->
                                        val selected = activeTool == tool
                                        Column(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) c.accentContainer else c.surface)
                                                .clickable { activeTool = tool }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                icon,
                                                tool.label,
                                                tint = if (selected) c.onAccentContainer else c.onSurfaceSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                tool.label,
                                                style = t.labelSm,
                                                color = if (selected) c.onAccentContainer else c.onSurfaceSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    PdfViewMode.TEXT_EDIT -> {
                        // SCREEN 5 Bottom Text Formatting Controls
                        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    editFontSizePt = (editFontSizePt - 1f).coerceAtLeast(7f)
                                                    selectedTextEdit?.let { cur ->
                                                        val updated = cur.copy(fontSizePt = editFontSizePt)
                                                        applyMutation(PdfMutationAction.UpsertTextEdit(cur, updated))
                                                        selectedTextEdit = updated
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.Remove, "Decrease size", tint = c.onSurface, modifier = Modifier.size(18.dp))
                                        }
                                        Text("${editFontSizePt.roundToInt()} pt", style = t.monoSm, color = c.onSurface)
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    editFontSizePt = (editFontSizePt + 1f).coerceAtMost(32f)
                                                    selectedTextEdit?.let { cur ->
                                                        val updated = cur.copy(fontSizePt = editFontSizePt)
                                                        applyMutation(PdfMutationAction.UpsertTextEdit(cur, updated))
                                                        selectedTextEdit = updated
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.Add, "Increase size", tint = c.onSurface, modifier = Modifier.size(18.dp))
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Color", style = t.labelSm, color = c.textSecondary)
                                        listOf(0xFF202124L, 0xFF356AC3L, 0xFFC5221FL).forEach { col ->
                                            val sel = editColorArgb == col
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(col))
                                                    .border(if (sel) 2.dp else 1.dp, if (sel) c.accent else c.border, CircleShape)
                                                    .clickable {
                                                        editColorArgb = col
                                                        selectedTextEdit?.let { cur ->
                                                            val updated = cur.copy(colorArgb = col)
                                                            applyMutation(PdfMutationAction.UpsertTextEdit(cur, updated))
                                                            selectedTextEdit = updated
                                                        }
                                                    }
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)

                                val pageIdx = (currentPage - 1).coerceAtLeast(0)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TextActionBtn(
                                        label = if (awaitingMoveTap) "Tap page" else "Move",
                                        icon = Icons.Outlined.OpenWith,
                                        tint = if (awaitingMoveTap) c.accent else c.onSurface,
                                        onClick = {
                                            if (selectedTextEdit != null || selectedTextLine != null) {
                                                awaitingMoveTap = !awaitingMoveTap
                                                Toast.makeText(context, "Tap new position on the PDF page", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Tap any text block on the page first", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextActionBtn(
                                        label = "Replace",
                                        icon = Icons.Outlined.FindReplace,
                                        tint = c.onSurface,
                                        onClick = {
                                            val curEdit = selectedTextEdit
                                            val line = selectedTextLine
                                            when {
                                                curEdit != null -> {
                                                    textEditInput = curEdit.editedText
                                                    showFreeTextDialogFor = Triple(pageIdx, curEdit.currentRect, curEdit)
                                                }
                                                line != null -> {
                                                    textEditInput = line.text
                                                    val createdEdit = PdfTextEditItem(
                                                        id = "edit_${UUID.randomUUID()}",
                                                        pageIndex = pageIdx,
                                                        kind = TextEditKind.REPLACE,
                                                        targetLineId = line.id,
                                                        originalRect = line.rect,
                                                        currentRect = line.rect,
                                                        originalText = line.text,
                                                        editedText = line.text,
                                                        fontSizePt = editFontSizePt,
                                                        colorArgb = editColorArgb
                                                    )
                                                    showFreeTextDialogFor = Triple(pageIdx, line.rect, createdEdit)
                                                }
                                                else -> Toast.makeText(context, "Tap existing PDF text on the page first", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextActionBtn(
                                        label = if (awaitingNewTextTap) "Tap page" else "New text",
                                        icon = Icons.Outlined.Title,
                                        tint = if (awaitingNewTextTap) c.accent else c.onSurface,
                                        onClick = {
                                            awaitingNewTextTap = true
                                            Toast.makeText(context, "Tap where you want to insert text", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextActionBtn(
                                        label = "Delete",
                                        icon = Icons.Outlined.Delete,
                                        tint = c.error,
                                        onClick = {
                                            val curEdit = selectedTextEdit
                                            val line = selectedTextLine
                                            if (curEdit != null) {
                                                if (curEdit.kind == TextEditKind.ADD) {
                                                    applyMutation(PdfMutationAction.RemoveTextEdit(curEdit))
                                                } else {
                                                    val deleted = curEdit.copy(kind = TextEditKind.DELETE, editedText = "")
                                                    applyMutation(PdfMutationAction.UpsertTextEdit(curEdit, deleted))
                                                }
                                                selectedTextEdit = null
                                            } else if (line != null) {
                                                val deleted = PdfTextEditItem(
                                                    id = "edit_${UUID.randomUUID()}",
                                                    pageIndex = pageIdx,
                                                    kind = TextEditKind.DELETE,
                                                    targetLineId = line.id,
                                                    originalRect = line.rect,
                                                    currentRect = line.rect,
                                                    originalText = line.text,
                                                    editedText = "",
                                                    fontSizePt = line.fontSizePt,
                                                    colorArgb = editColorArgb
                                                )
                                                applyMutation(PdfMutationAction.UpsertTextEdit(null, deleted))
                                                selectedTextLine = null
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    PdfViewMode.SEARCH -> Unit
                }
            }
        }
    }

    // Contents / Thumbnails / Bookmarks / Notes Bottom Drawer
    if (showContentsDrawer && docMeta != null) {
        val meta = docMeta!!
        ModalBottomSheet(onDismissRequest = { showContentsDrawer = false }, containerColor = c.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DrawerTab.entries.forEach { tab ->
                        val active = drawerTab == tab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) c.accentContainer else c.surfaceSecondary)
                                .border(1.dp, if (active) c.accent else c.border, RoundedCornerShape(8.dp))
                                .clickable { drawerTab = tab }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(tab.label, style = t.labelSm, color = if (active) c.onAccentContainer else c.onSurfaceSecondary)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                when (drawerTab) {
                    DrawerTab.THUMBNAILS -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pairs = (0 until meta.pageCount).toList().chunked(2)
                            itemsIndexed(pairs) { _, pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    pair.forEach { idx ->
                                        val isCur = idx + 1 == currentPage
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    currentPage = idx + 1
                                                    showContentsDrawer = false
                                                    if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                        scope.launch { listState.scrollToItem(idx) }
                                                    }
                                                },
                                            shape = RoundedCornerShape(6.dp),
                                            color = c.surface,
                                            border = BorderStroke(if (isCur) 2.dp else 1.dp, if (isCur) c.accent else c.border)
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                PdfThumbnailPreview(pageIndex = idx, holder = holder!!, pdfEngine = pdfEngine)
                                                Spacer(Modifier.height(4.dp))
                                                Text("Page ${idx + 1}", style = t.monoSm, color = if (isCur) c.accent else c.onSurfaceSecondary)
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    DrawerTab.CONTENTS -> {
                        if (meta.outline.isEmpty()) {
                            Text("No embedded table of contents in this PDF.", style = t.bodyMd, color = c.textSecondary)
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(meta.outline) { _, node ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                currentPage = (node.pageIndex + 1).coerceIn(1, meta.pageCount)
                                                showContentsDrawer = false
                                                if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                    scope.launch { listState.scrollToItem(currentPage - 1) }
                                                }
                                            }
                                            .padding(start = (node.depth * 14).dp, top = 8.dp, bottom = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(node.title, style = t.bodyMd, color = c.onSurface, modifier = Modifier.weight(1f))
                                        Text("p. ${node.pageIndex + 1}", style = t.monoSm, color = c.accent)
                                    }
                                    HorizontalDivider(thickness = 1.dp, color = c.border)
                                }
                            }
                        }
                    }
                    DrawerTab.BOOKMARKS -> {
                        if (userBookmarks.isEmpty()) {
                            Text("Tap the bookmark icon in the top bar to save page bookmarks.", style = t.bodyMd, color = c.textSecondary)
                        } else {
                            LazyColumn {
                                itemsIndexed(userBookmarks.sorted()) { _, pageNum ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                currentPage = pageNum.coerceIn(1, meta.pageCount)
                                                showContentsDrawer = false
                                                if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                                    scope.launch { listState.scrollToItem(currentPage - 1) }
                                                }
                                            }
                                            .padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Bookmarked Page $pageNum", style = t.titleSm, color = c.onSurface)
                                        Text("Jump", style = t.labelSm, color = c.accent)
                                    }
                                    HorizontalDivider(thickness = 1.dp, color = c.border)
                                }
                            }
                        }
                    }
                    DrawerTab.ANNOTATIONS -> {
                        if (annotations.isEmpty() && textEdits.isEmpty()) {
                            Text("No annotations or edits on this PDF yet.", style = t.bodyMd, color = c.textSecondary)
                        } else {
                            LazyColumn {
                                itemsIndexed(annotations) { _, anno ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                currentPage = (anno.pageIndex + 1).coerceIn(1, meta.pageCount)
                                                showContentsDrawer = false
                                            }
                                            .padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(anno.tool.label, style = t.titleSm, color = c.onSurface)
                                            if (anno.textContent.isNotBlank()) {
                                                Text(anno.textContent, style = t.bodySm, color = c.textSecondary, maxLines = 2)
                                            }
                                        }
                                        Text("p. ${anno.pageIndex + 1}", style = t.monoSm, color = c.accent)
                                    }
                                    HorizontalDivider(thickness = 1.dp, color = c.border)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Sticky Note Entry Dialog
    showNoteDialogFor?.let { (pageIdx, rect) ->
        AlertDialog(
            onDismissRequest = { showNoteDialogFor = null },
            containerColor = c.surface,
            title = { Text("Add sticky note (Page ${pageIdx + 1})", style = t.headlineMd, color = c.onSurface) },
            text = {
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("Note comment") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (noteInput.isNotBlank()) {
                            val item = PdfAnnotationItem(
                                id = "anno_${UUID.randomUUID()}",
                                pageIndex = pageIdx,
                                tool = AnnotationTool.NOTE,
                                rect = rect,
                                colorArgb = activeAnnoColor,
                                textContent = noteInput.trim(),
                                dateLabel = SimpleDateFormat("MMM d", Locale.US).format(Date())
                            )
                            applyMutation(PdfMutationAction.AddAnnotation(item))
                        }
                        showNoteDialogFor = null
                    }
                ) { Text("Add note", color = c.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialogFor = null }) { Text("Cancel", color = c.onSurfaceSecondary) }
            }
        )
    }

    // Replace PDF Text / Add Text Dialog
    showFreeTextDialogFor?.let { (pageIdx, rect, existingEdit) ->
        val titleText = when {
            existingEdit != null -> "Edit PDF text (Page ${pageIdx + 1})"
            isAddAnnotationTextSubMode -> "Add text annotation"
            viewMode == PdfViewMode.TEXT_EDIT -> "Insert new PDF text"
            else -> "Add text markup"
        }
        AlertDialog(
            onDismissRequest = { showFreeTextDialogFor = null },
            containerColor = c.surface,
            title = { Text(titleText, style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (existingEdit != null && existingEdit.originalText.isNotBlank()) {
                        Text("Original: \"${existingEdit.originalText}\"", style = t.bodySm, color = c.textSecondary)
                    }
                    OutlinedTextField(
                        value = textEditInput,
                        onValueChange = { textEditInput = it },
                        label = { Text("Text content") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val content = textEditInput.trim()
                        if (content.isNotEmpty()) {
                            if (viewMode == PdfViewMode.ANNOTATION) {
                                val item = PdfAnnotationItem(
                                    id = "anno_${UUID.randomUUID()}",
                                    pageIndex = pageIdx,
                                    tool = AnnotationTool.FREE_TEXT,
                                    rect = rect,
                                    colorArgb = activeAnnoColor,
                                    textContent = content
                                )
                                applyMutation(PdfMutationAction.AddAnnotation(item))
                            } else if (existingEdit != null) {
                                val updated = existingEdit.copy(
                                    editedText = content,
                                    fontSizePt = editFontSizePt,
                                    colorArgb = editColorArgb
                                )
                                val prevInList = textEdits.firstOrNull { it.id == existingEdit.id }
                                applyMutation(PdfMutationAction.UpsertTextEdit(prevInList, updated))
                                selectedTextEdit = updated
                            } else {
                                val added = PdfTextEditItem(
                                    id = "edit_${UUID.randomUUID()}",
                                    pageIndex = pageIdx,
                                    kind = TextEditKind.ADD,
                                    targetLineId = null,
                                    originalRect = rect,
                                    currentRect = rect,
                                    originalText = "",
                                    editedText = content,
                                    fontSizePt = editFontSizePt,
                                    colorArgb = editColorArgb,
                                    isAddedAnnotationStyle = isAddAnnotationTextSubMode
                                )
                                applyMutation(PdfMutationAction.UpsertTextEdit(null, added))
                                selectedTextEdit = added
                            }
                        }
                        showFreeTextDialogFor = null
                    }
                ) { Text("Apply", color = c.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showFreeTextDialogFor = null }) { Text("Cancel", color = c.onSurfaceSecondary) }
            }
        )
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = c.surface,
            title = { Text("PDF properties", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.displayName, style = t.titleSm, color = c.onSurface)
                    Text("Pages: ${docMeta?.pageCount ?: 1}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Size: ${DeviceFileScanner.formatFileSize(doc.sizeBytes)}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Annotations: ${annotations.size}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Path: ${doc.localFile.absolutePath}", style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = c.accent) } }
        )
    }
}

@Composable
private fun PdfPageSurface(
    pageIndex: Int,
    holder: PdfRendererHolder,
    pdfEngine: PdfEngine,
    pageWidthDp: Dp,
    zoomScale: Float,
    viewportRootBounds: androidx.compose.ui.geometry.Rect?,
    hScrollPx: Int,
    vScrollPx: Int,
    rotationDeg: Float,
    viewMode: PdfViewMode,
    analysis: PdfPageAnalysis?,
    pageAnnotations: List<PdfAnnotationItem>,
    pageTextEdits: List<PdfTextEditItem>,
    selectedLineId: String?,
    activeTool: AnnotationTool,
    activeColorArgb: Long,
    awaitingMoveTap: Boolean,
    awaitingNewTextTap: Boolean,
    onDoubleTapZoom: (normX: Float) -> Unit,
    onSelectLine: (PdfTextLine) -> Unit,
    onSelectEdit: (PdfTextEditItem) -> Unit,
    onTapPage: (Float, Float) -> Unit,
    onAddAnnotation: (PdfMutationAction) -> Unit,
    onRemoveAnnotation: (PdfAnnotationItem) -> Unit,
    onRequestNoteDialog: (NormRect) -> Unit,
    onRequestFreeTextDialog: (NormRect) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val density = LocalDensity.current

    var bitmap by remember(pageIndex, holder) { mutableStateOf<Bitmap?>(null) }
    var tileState by remember(pageIndex, holder) { mutableStateOf<Pair<NormRect, Bitmap>?>(null) }
    var pageRootBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var intrinsicAspect by remember(pageIndex, holder) { mutableFloatStateOf(612f / 792f) }
    var dragPoints by remember { mutableStateOf<List<NormPoint>>(emptyList()) }

    val desiredWidthPx = with(density) { (pageWidthDp.toPx() * 1.25f).roundToInt() }.coerceIn(640, 2800)

    LaunchedEffect(pageIndex, holder) {
        intrinsicAspect = withContext(Dispatchers.IO) {
            pdfEngine.getPageAspectRatio(holder, pageIndex)
        }
    }

    LaunchedEffect(pageIndex, desiredWidthPx, holder) {
        val next = withContext(Dispatchers.IO) {
            pdfEngine.renderPageBitmap(holder, pageIndex, desiredWidthPx)
        }
        if (next != null) bitmap = next
    }

    // Deep-zoom tile rendering (renders razor-sharp cropped PDF region directly from vectors)
    val virtualFullPx = with(density) { (pageWidthDp.toPx() * 1.25f).roundToInt() }
    LaunchedEffect(pageIndex, zoomScale, hScrollPx, vScrollPx, pageRootBounds, viewportRootBounds, holder) {
        if (zoomScale < 1.75f && virtualFullPx <= 2600) {
            tileState = null
            return@LaunchedEffect
        }
        val pRect = pageRootBounds ?: return@LaunchedEffect
        val vRect = viewportRootBounds ?: return@LaunchedEffect
        val pW = pRect.width
        val pH = pRect.height
        if (pW <= 10f || pH <= 10f) return@LaunchedEffect

        val interLeft = max(pRect.left, vRect.left)
        val interTop = max(pRect.top, vRect.top)
        val interRight = min(pRect.right, vRect.right)
        val interBottom = min(pRect.bottom, vRect.bottom)
        if (interRight - interLeft < 40f || interBottom - interTop < 40f) {
            return@LaunchedEffect
        }

        kotlinx.coroutines.delay(55)
        val nl = (((interLeft - pRect.left) / pW) - 0.05f).coerceIn(0f, 0.94f)
        val nt = (((interTop - pRect.top) / pH) - 0.05f).coerceIn(0f, 0.94f)
        val nr = (((interRight - pRect.left) / pW) + 0.05f).coerceIn(nl + 0.06f, 1f)
        val nb = (((interBottom - pRect.top) / pH) + 0.05f).coerceIn(nt + 0.06f, 1f)
        val normRegion = NormRect(nl, nt, nr, nb)

        val tileBmp = withContext(Dispatchers.IO) {
            pdfEngine.renderPageTileBitmap(
                holder = holder,
                pageIndex = pageIndex,
                virtualFullWidthPx = virtualFullPx.coerceIn(1800, 7200),
                normLeft = nl,
                normTop = nt,
                normRight = nr,
                normBottom = nb,
                maxTileDimPx = 2200
            )
        }
        if (tileBmp != null) {
            tileState = normRegion to tileBmp
        }
    }

    val aspect = remember(bitmap, analysis, intrinsicAspect) {
        val b = bitmap
        when {
            b != null && b.height > 0 -> b.width.toFloat() / b.height.toFloat()
            analysis != null && analysis.heightPt > 0 -> analysis.widthPt / analysis.heightPt
            else -> intrinsicAspect.coerceIn(0.25f, 4f)
        }
    }

    // Match `dark_theme_pdf_reader`: crisp white PDF paper sheet scaled truly to pageWidthDp!
    Surface(
        modifier = Modifier
            .width(pageWidthDp)
            .aspectRatio(aspect)
            .onGloballyPositioned { coords ->
                pageRootBounds = coords.boundsInRoot()
            }
            .graphicsLayer(rotationZ = rotationDeg),
        color = Color.White,
        shape = RoundedCornerShape(2.dp),
        border = BorderStroke(1.dp, c.border),
        shadowElevation = 2.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(viewMode, activeTool, activeColorArgb, analysis, pageAnnotations, awaitingMoveTap, awaitingNewTextTap) {
                    if (viewMode == PdfViewMode.ANNOTATION && activeTool in listOf(
                            AnnotationTool.DRAW, AnnotationTool.RECT, AnnotationTool.CIRCLE, AnnotationTool.ARROW
                        )
                    ) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val nx = (start.x / size.width).coerceIn(0f, 1f)
                                val ny = (start.y / size.height).coerceIn(0f, 1f)
                                dragPoints = listOf(NormPoint(nx, ny))
                            },
                            onDrag = { change, _ ->
                                val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                dragPoints = dragPoints + NormPoint(nx, ny)
                            },
                            onDragEnd = {
                                if (dragPoints.size >= 2) {
                                    val minX = dragPoints.minOf { it.x }
                                    val maxX = dragPoints.maxOf { it.x }
                                    val minY = dragPoints.minOf { it.y }
                                    val maxY = dragPoints.maxOf { it.y }
                                    val rect = NormRect(minX, minY, maxX, maxY)
                                    val item = PdfAnnotationItem(
                                        id = "anno_${UUID.randomUUID()}",
                                        pageIndex = pageIndex,
                                        tool = activeTool,
                                        rect = rect,
                                        points = if (activeTool == AnnotationTool.DRAW) dragPoints else listOf(dragPoints.first(), dragPoints.last()),
                                        colorArgb = activeColorArgb
                                    )
                                    onAddAnnotation(PdfMutationAction.AddAnnotation(item))
                                }
                                dragPoints = emptyList()
                            },
                            onDragCancel = { dragPoints = emptyList() }
                        )
                    } else {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val nx = (tap.x / size.width).coerceIn(0f, 1f)
                                onDoubleTapZoom(nx)
                            },
                            onTap = { tap ->
                                val nx = (tap.x / size.width).coerceIn(0f, 1f)
                                val ny = (tap.y / size.height).coerceIn(0f, 1f)

                                if (viewMode == PdfViewMode.ANNOTATION) {
                                    when (activeTool) {
                                        AnnotationTool.ERASER -> {
                                            val hit = pageAnnotations.lastOrNull { it.rect.contains(nx, ny, pad = 0.03f) }
                                            if (hit != null) onRemoveAnnotation(hit)
                                        }
                                        AnnotationTool.NOTE -> {
                                            onRequestNoteDialog(NormRect(nx.coerceAtMost(0.88f), ny.coerceAtMost(0.92f), (nx + 0.08f).coerceAtMost(0.96f), (ny + 0.06f).coerceAtMost(0.98f)))
                                        }
                                        AnnotationTool.FREE_TEXT -> {
                                            onRequestFreeTextDialog(NormRect(nx.coerceAtMost(0.75f), ny.coerceAtMost(0.92f), (nx + 0.32f).coerceAtMost(0.96f), (ny + 0.05f).coerceAtMost(0.97f)))
                                        }
                                        AnnotationTool.HIGHLIGHT, AnnotationTool.UNDERLINE, AnnotationTool.STRIKEOUT -> {
                                            val hitLine = analysis?.lines?.firstOrNull { it.rect.contains(nx, ny, pad = 0.02f) }
                                            val targetRect = hitLine?.rect ?: NormRect(
                                                (nx - 0.14f).coerceAtLeast(0.04f),
                                                (ny - 0.015f).coerceAtLeast(0.02f),
                                                (nx + 0.14f).coerceAtMost(0.96f),
                                                (ny + 0.015f).coerceAtMost(0.98f)
                                            )
                                            onAddAnnotation(
                                                PdfMutationAction.AddAnnotation(
                                                    PdfAnnotationItem(
                                                        id = "anno_${UUID.randomUUID()}",
                                                        pageIndex = pageIndex,
                                                        tool = activeTool,
                                                        rect = targetRect,
                                                        colorArgb = activeColorArgb,
                                                        textContent = hitLine?.text.orEmpty()
                                                    )
                                                )
                                            )
                                        }
                                        AnnotationTool.SELECT -> {
                                            analysis?.lines?.firstOrNull { it.rect.contains(nx, ny, pad = 0.02f) }?.let(onSelectLine)
                                        }
                                        else -> Unit
                                    }
                                } else if (viewMode == PdfViewMode.TEXT_EDIT) {
                                    if (awaitingMoveTap || awaitingNewTextTap) {
                                        onTapPage(nx, ny)
                                    } else {
                                        val hitEdit = pageTextEdits.lastOrNull { it.currentRect.contains(nx, ny, pad = 0.02f) }
                                        if (hitEdit != null) {
                                            onSelectEdit(hitEdit)
                                        } else {
                                            val hitLine = analysis?.lines?.firstOrNull { it.rect.contains(nx, ny, pad = 0.02f) }
                                            if (hitLine != null) onSelectLine(hitLine)
                                            else onTapPage(nx, ny)
                                        }
                                    }
                                } else if (viewMode == PdfViewMode.READER) {
                                    val hitLine = analysis?.lines?.firstOrNull { it.rect.contains(nx, ny, pad = 0.015f) }
                                    if (hitLine != null) {
                                        onSelectLine(hitLine)
                                    }
                                }
                            }
                        )
                    }
                }
        ) {
            val boxW = constraints.maxWidth.toFloat()
            val boxH = constraints.maxHeight.toFloat()

            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF Page ${pageIndex + 1}",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }

            tileState?.let { (region, tileBmp) ->
                val txPx = (region.left * boxW).roundToInt()
                val tyPx = (region.top * boxH).roundToInt()
                val twDp = with(density) { (region.width * boxW).toDp() }
                val thDp = with(density) { (region.height * boxH).toDp() }
                Image(
                    bitmap = tileBmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .offset { IntOffset(txPx, tyPx) }
                        .width(twDp)
                        .height(thDp)
                )
            }

            // Draw PDF annotations + live gesture stroke overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                for (anno in pageAnnotations) {
                    val col = Color(anno.colorArgb)
                    val r = anno.rect
                    val x = r.left * size.width
                    val y = r.top * size.height
                    val w = max(6f, (r.right - r.left) * size.width)
                    val h = max(6f, (r.bottom - r.top) * size.height)

                    when (anno.tool) {
                        AnnotationTool.HIGHLIGHT -> drawRect(color = col.copy(alpha = 0.45f), topLeft = Offset(x, y), size = Size(w, h))
                        AnnotationTool.UNDERLINE -> drawLine(
                            color = col,
                            start = Offset(x, y + h),
                            end = Offset(x + w, y + h),
                            strokeWidth = 3.5f
                        )
                        AnnotationTool.STRIKEOUT -> drawLine(
                            color = col,
                            start = Offset(x, y + h * 0.5f),
                            end = Offset(x + w, y + h * 0.5f),
                            strokeWidth = 3.5f
                        )
                        AnnotationTool.RECT -> drawRect(
                            color = col,
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            style = Stroke(width = 4f)
                        )
                        AnnotationTool.CIRCLE -> drawOval(
                            color = col,
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            style = Stroke(width = 4f)
                        )
                        AnnotationTool.ARROW -> {
                            val p1 = anno.points.firstOrNull() ?: NormPoint(r.left, r.bottom)
                            val p2 = anno.points.lastOrNull() ?: NormPoint(r.right, r.top)
                            drawLine(
                                color = col,
                                start = Offset(p1.x * size.width, p1.y * size.height),
                                end = Offset(p2.x * size.width, p2.y * size.height),
                                strokeWidth = 4.5f
                            )
                        }
                        AnnotationTool.DRAW -> {
                            if (anno.points.size >= 2) {
                                val path = Path()
                                val p0 = anno.points.first()
                                path.moveTo(p0.x * size.width, p0.y * size.height)
                                anno.points.drop(1).forEach { pt ->
                                    path.lineTo(pt.x * size.width, pt.y * size.height)
                                }
                                drawPath(path, color = col, style = Stroke(width = 4f))
                            }
                        }
                        else -> Unit
                    }
                }

                // Live gesture preview
                if (dragPoints.size >= 2) {
                    val col = Color(activeColorArgb)
                    if (activeTool == AnnotationTool.DRAW) {
                        val path = Path()
                        path.moveTo(dragPoints.first().x * size.width, dragPoints.first().y * size.height)
                        dragPoints.drop(1).forEach { pt ->
                            path.lineTo(pt.x * size.width, pt.y * size.height)
                        }
                        drawPath(path, color = col, style = Stroke(width = 4f))
                    } else {
                        val minX = dragPoints.minOf { it.x } * size.width
                        val maxX = dragPoints.maxOf { it.x } * size.width
                        val minY = dragPoints.minOf { it.y } * size.height
                        val maxY = dragPoints.maxOf { it.y } * size.height
                        if (activeTool == AnnotationTool.RECT) {
                            drawRect(col, Offset(minX, minY), Size(maxX - minX, maxY - minY), style = Stroke(4f))
                        } else if (activeTool == AnnotationTool.CIRCLE) {
                            drawOval(col, Offset(minX, minY), Size(maxX - minX, maxY - minY), style = Stroke(4f))
                        } else if (activeTool == AnnotationTool.ARROW) {
                            drawLine(
                                col,
                                Offset(dragPoints.first().x * size.width, dragPoints.first().y * size.height),
                                Offset(dragPoints.last().x * size.width, dragPoints.last().y * size.height),
                                strokeWidth = 4f
                            )
                        }
                    }
                }
            }

            // Sticky Notes & Free Text Annotation visual overlays
            pageAnnotations.filter { it.tool == AnnotationTool.NOTE || it.tool == AnnotationTool.FREE_TEXT }.forEach { anno ->
                val xPx = (anno.rect.left * boxW).roundToInt()
                val yPx = (anno.rect.top * boxH).roundToInt()
                if (anno.tool == AnnotationTool.NOTE) {
                    Surface(
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .padding(2.dp)
                            .width(190.dp),
                        color = Color(0xFFFEF08A),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFFB06000))
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text("Note · ${anno.dateLabel}", style = t.labelSm, color = Color(0xFF202124))
                            Text(anno.textContent, style = t.bodySm, color = Color(0xFF202124))
                        }
                    }
                } else {
                    Text(
                        text = anno.textContent,
                        style = t.bodySm,
                        color = Color(anno.colorArgb),
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .background(Color(0xEEFFFFFF), RoundedCornerShape(4.dp))
                            .border(1.dp, Color(0xFFDADCE0), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // PDF Text Editing Mode live overlays + selected PDF text frame
            if (viewMode == PdfViewMode.TEXT_EDIT) {
                val editedLineIds = pageTextEdits.mapNotNull { it.targetLineId }.toSet()

                // Highlight selected untouched PDF line with Stitch accent frame + "Existing PDF text" tag
                val selectedLine = analysis?.lines?.firstOrNull { it.id == selectedLineId && it.id !in editedLineIds }
                if (selectedLine != null) {
                    val xPx = (selectedLine.rect.left * boxW).roundToInt()
                    val yPx = (selectedLine.rect.top * boxH).roundToInt()
                    val wDp = ((selectedLine.rect.width * boxW) / contextScale()).coerceAtLeast(80f).dp
                    val hDp = ((selectedLine.rect.height * boxH) / contextScale()).coerceAtLeast(22f).dp
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .width(wDp)
                            .height(hDp)
                            .background(Color(0x28356AC3))
                            .border(2.dp, c.accent, RoundedCornerShape(4.dp))
                    ) {
                        Text(
                            text = "Existing PDF text",
                            style = t.labelSm,
                            color = c.onAccent,
                            modifier = Modifier
                                .offset(y = (-16).dp)
                                .background(c.accent, RoundedCornerShape(3.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }

                // Render applied text edits visually on top of page bitmap
                pageTextEdits.forEach { edit ->
                    // Whiteout mask at original position when replacing/deleting/moving
                    if (edit.kind != TextEditKind.ADD) {
                        val ox = (edit.originalRect.left * boxW).roundToInt()
                        val oy = (edit.originalRect.top * boxH).roundToInt()
                        val ow = ((edit.originalRect.width * boxW) / contextScale()).coerceAtLeast(24f).dp
                        val oh = ((edit.originalRect.height * boxH) / contextScale()).coerceAtLeast(16f).dp
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(ox, oy) }
                                .width(ow)
                                .height(oh)
                                .background(Color.White)
                        )
                    }
                    if (edit.kind != TextEditKind.DELETE) {
                        val cx = (edit.currentRect.left * boxW).roundToInt()
                        val cy = (edit.currentRect.top * boxH).roundToInt()
                        val bg = if (edit.isAddedAnnotationStyle) Color(0xFFFEF08A) else Color(0xFFF8F9FA)
                        val borderCol = if (edit.isAddedAnnotationStyle) Color(0xFFB06000) else c.accent
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(cx, cy) }
                                .background(bg, RoundedCornerShape(4.dp))
                                .border(1.5.dp, borderCol, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = edit.editedText,
                                fontSize = edit.fontSizePt.sp,
                                color = Color(edit.colorArgb)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun contextScale(): Float = androidx.compose.ui.platform.LocalDensity.current.density

@Composable
private fun PdfThumbnailPreview(
    pageIndex: Int,
    holder: PdfRendererHolder,
    pdfEngine: PdfEngine
) {
    var bmp by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex, holder) {
        bmp = withContext(Dispatchers.IO) { pdfEngine.renderPageBitmap(holder, pageIndex, 220) }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!.asImageBitmap(),
            contentDescription = "Page ${pageIndex + 1} thumbnail",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(Color.White)
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(Color(0xFFF3F4F6)),
            contentAlignment = Alignment.Center
        ) {
            Text("${pageIndex + 1}", style = ClearOffice.type.monoSm)
        }
    }
}

@Composable
private fun ModeSwitchPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.accentContainer else c.surface)
            .border(1.dp, if (selected) c.accent else c.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (selected) c.onAccentContainer else c.onSurfaceSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = t.labelSm, color = if (selected) c.onAccentContainer else c.onSurfaceSecondary)
    }
}

@Composable
private fun TextActionBtn(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val t = ClearOffice.type
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = t.labelSm, color = tint, maxLines = 1)
    }
}

/**
 * SCREEN 15: PDF Search — Top search bar with match counter & arrows, live highlighted page preview,
 * and scrollable match sheet with highlighted context snippets.
 */
@Composable
private fun PdfSearchScreen(
    doc: OpenedDocumentInfo,
    pdfEngine: PdfEngine,
    holder: PdfRendererHolder?,
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<PdfSearchMatch>,
    activeIndex: Int,
    isSearching: Boolean,
    onPrevMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onSelectMatch: (Int) -> Unit,
    onClose: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    val activeMatch = results.getOrNull(activeIndex)
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(activeMatch?.pageIndex, holder) {
        val h = holder ?: return@LaunchedEffect
        val targetPage = activeMatch?.pageIndex ?: 0
        previewBmp = withContext(Dispatchers.IO) {
            pdfEngine.renderPageBitmap(h, targetPage, 760)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top Search Bar matching `pdf_search`
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Close search", tint = c.onSurface, modifier = Modifier.size(22.dp))
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSecondary)
                            .border(1.dp, c.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Search, null, tint = c.onSurfaceSecondary, modifier = Modifier.size(18.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            val searchFocusRequester = remember { FocusRequester() }
                            LaunchedEffect(Unit) { searchFocusRequester.requestFocus() }
                            if (query.isEmpty()) {
                                Text("Search in PDF...", style = t.bodyMd, color = c.textSecondary)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = t.bodyMd.copy(color = c.onSurface),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                            )
                        }
                        if (isSearching) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = c.accent)
                        } else {
                            val counter = if (results.isEmpty()) "0 / 0" else "${activeIndex + 1} / ${results.size}"
                            Text(counter, style = t.monoSm, color = c.textSecondary)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPrevMatch, enabled = results.isNotEmpty(), modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.KeyboardArrowUp, "Previous match", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onNextMatch, enabled = results.isNotEmpty(), modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.KeyboardArrowDown, "Next match", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }
        }

        // PDF Page Preview with Highlighted Match
        if (previewBmp != null && activeMatch != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBmp!!
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    color = Color.White,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, c.border)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "PDF Page ${activeMatch.pageIndex + 1} match preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val r = activeMatch.rect
                            drawRect(
                                color = Color(0xFF356AC3).copy(alpha = 0.28f),
                                topLeft = Offset(r.left * size.width, r.top * size.height),
                                size = Size(max(14f, r.width * size.width), max(12f, r.height * size.height))
                            )
                            drawRect(
                                color = Color(0xFF356AC3),
                                topLeft = Offset(r.left * size.width, r.top * size.height),
                                size = Size(max(14f, r.width * size.width), max(12f, r.height * size.height)),
                                style = Stroke(width = 3f)
                            )
                        }
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                            color = c.surface,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, c.border)
                        ) {
                            Text(
                                "p. ${activeMatch.pageIndex + 1}",
                                style = t.monoSm,
                                color = c.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Search Results Sheet matching Stitch `pdf_search`
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            color = c.surface,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            border = BorderStroke(1.dp, c.border)
        ) {
            Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (query.isBlank()) "Enter text to search" else "${results.size} matches in ${doc.displayName}",
                        style = t.titleSm,
                        color = c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (results.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text("Tap to jump", style = t.labelSm, color = c.accent)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(results) { idx, match ->
                        val active = idx == activeIndex
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (active) c.accentContainer else c.surface)
                                .clickable { onSelectMatch(idx) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (active) "${match.headingContext} (Active)" else match.headingContext,
                                    style = t.labelSm,
                                    color = if (active) c.onAccentContainer else c.onSurfaceSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Page ${match.pageIndex + 1}",
                                    style = t.monoSm,
                                    color = if (active) c.onAccentContainer else c.textSecondary
                                )
                            }
                            Text(
                                text = buildSearchSnippet(
                                    snippet = match.snippet,
                                    start = match.matchStartInSnippet,
                                    end = match.matchEndInSnippet,
                                    highlightBg = if (active) c.accent else c.highlightYellow,
                                    highlightFg = if (active) c.onAccent else Color(0xFF202124)
                                ),
                                style = t.bodyMd,
                                color = if (active) c.onAccentContainer else c.onSurface
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }
        }
    }
}

private fun buildSearchSnippet(
    snippet: String,
    start: Int,
    end: Int,
    highlightBg: Color,
    highlightFg: Color
): AnnotatedString {
    val safeStart = start.coerceIn(0, snippet.length)
    val safeEnd = end.coerceIn(safeStart, snippet.length)
    return buildAnnotatedString {
        append(snippet.substring(0, safeStart))
        withStyle(SpanStyle(background = highlightBg, color = highlightFg, fontWeight = FontWeight.Medium)) {
            append(snippet.substring(safeStart, safeEnd))
        }
        append(snippet.substring(safeEnd))
    }
}
