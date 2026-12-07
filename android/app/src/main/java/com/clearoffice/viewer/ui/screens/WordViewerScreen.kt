package com.clearoffice.viewer.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ChromeReaderMode
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.office.WordBlock
import com.clearoffice.viewer.engine.office.WordDocumentModel
import com.clearoffice.viewer.engine.office.WordEngine
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun WordViewerScreen(
    doc: OpenedDocumentInfo,
    initialPage: Int,
    onProgressChanged: (page: Int, totalPages: Int) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var model by remember(doc.documentKey) { mutableStateOf<WordDocumentModel?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var currentPage by remember(doc.documentKey) { mutableIntStateOf(initialPage.coerceAtLeast(1)) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(1.0f) }
    var readingMode by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }

    LaunchedEffect(doc.localFile.absolutePath) {
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching { WordEngine.load(doc.localFile, doc.displayName) }
        }
        loaded.onSuccess { m ->
            model = m
            currentPage = currentPage.coerceIn(1, m.pageCount)
            onProgressChanged(currentPage, m.pageCount)
        }.onFailure { err ->
            loadError = err.message ?: "Unable to parse Word document."
        }
    }

    LaunchedEffect(currentPage, model?.pageCount) {
        val m = model ?: return@LaunchedEffect
        onProgressChanged(currentPage, m.pageCount)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top Toolbar matching `word_document_viewer`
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
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.onSurface, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(doc.displayName, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val pageTotal = model?.pageCount ?: 1
                            Text(
                                "${model?.formatLabel ?: "DOCX"} · Page $currentPage of $pageTotal",
                                style = t.monoSm,
                                color = c.docInk,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Search, "Search", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { readingMode = !readingMode },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (readingMode) c.accentContainer else c.surface)
                        ) {
                            Icon(
                                Icons.Outlined.ChromeReaderMode,
                                "Mobile reading mode",
                                tint = if (readingMode) c.accent else c.onSurfaceSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                val text = model?.plainTextForSearch.orEmpty()
                                if (text.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(text))
                                    Toast.makeText(context, "Document text copied", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "Copy document text", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.MoreVert, "More", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Document details") },
                                    onClick = {
                                        menuExpanded = false
                                        showInfoDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    onClick = {
                                        menuExpanded = false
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

        if (searchOpen) {
            InlineSearchBar(
                query = searchQuery,
                onQueryChange = { q ->
                    searchQuery = q
                    val m = model
                    if (m != null && q.isNotBlank()) {
                        val hitPage = m.pages.indexOfFirst { page ->
                            page.any { blk ->
                                when (blk) {
                                    is WordBlock.Heading -> blk.text.contains(q, ignoreCase = true)
                                    is WordBlock.Paragraph -> blk.text.contains(q, ignoreCase = true)
                                    is WordBlock.TableBlock -> (listOf(blk.headers) + blk.rows).flatten().any { it.contains(q, ignoreCase = true) }
                                    else -> false
                                }
                            }
                        }
                        if (hitPage >= 0) currentPage = hitPage + 1
                    }
                },
                placeholder = "Find text in Word document...",
                onClose = {
                    searchQuery = ""
                    searchOpen = false
                }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            zoomScale = (zoomScale * zoom).coerceIn(0.75f, 2.0f)
                        }
                    }
                }
        ) {
            when {
                loadError != null -> {
                    Column(modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                        Text("Could not open document", style = t.headlineMd, color = c.error)
                        Spacer(Modifier.height(6.dp))
                        Text(loadError.orEmpty(), style = t.bodyMd, color = c.onSurfaceSecondary)
                    }
                }
                model == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = c.accent)
                }
                else -> {
                    val m = model!!
                    val pageBlocks = m.pages.getOrElse(currentPage - 1) { emptyList() }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(if (readingMode) 12.dp else 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = c.surface,
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, c.border),
                                shadowElevation = 1.dp
                            ) {
                                SelectionContainer {
                                    Column(
                                        modifier = Modifier.padding(if (readingMode) 20.dp else 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        // Top accent bar matching Stitch Word page header
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = doc.displayName.uppercase(),
                                                style = t.labelSm,
                                                color = c.docInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            HorizontalDivider(thickness = 2.dp, color = c.docInk)
                                        }

                                        pageBlocks.forEach { block ->
                                            WordBlockRenderer(block = block, zoom = zoomScale, query = searchQuery)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Viewer Controls matching Stitch `word_document_viewer`
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val total = model?.pageCount ?: 1
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (currentPage > 1) currentPage-- },
                            enabled = currentPage > 1,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ChevronLeft, "Previous page", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                        Text("$currentPage / $total", style = t.monoSm, color = c.onSurface)
                        IconButton(
                            onClick = { if (currentPage < total) currentPage++ },
                            enabled = currentPage < total,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ChevronRight, "Next page", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = { zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.75f) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(Icons.Outlined.Remove, "Zoom out", tint = c.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }
                        Text("${(zoomScale * 100).roundToInt()}%", style = t.monoSm, color = c.onSurface)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = { zoomScale = (zoomScale + 0.15f).coerceAtMost(2.0f) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(Icons.Outlined.Add, "Zoom in", tint = c.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = c.surface,
            title = { Text("Word document", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.displayName, style = t.titleSm, color = c.onSurface)
                    Text("Pages: ${model?.pageCount ?: 1}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Path: ${doc.localFile.absolutePath}", style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = c.accent) } }
        )
    }
}

@Composable
private fun WordBlockRenderer(block: WordBlock, zoom: Float, query: String) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    when (block) {
        is WordBlock.Heading -> {
            val baseSize = when (block.level) {
                1 -> 22f
                2 -> 18f
                else -> 16f
            }
            Text(
                text = highlightQuery(block.text, query, c.highlightYellow, c.onSurface),
                style = t.headlineMd.copy(
                    fontSize = (baseSize * zoom).sp,
                    lineHeight = (baseSize * 1.32f * zoom).sp
                ),
                color = c.onSurface
            )
        }
        is WordBlock.Paragraph -> {
            val display = if (block.isBullet) "•  ${block.text}" else block.text
            Text(
                text = highlightQuery(display, query, c.highlightYellow, c.onSurface),
                style = t.bodyMd.copy(
                    fontSize = (14f * zoom).sp,
                    lineHeight = (21f * zoom).sp,
                    fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal,
                    fontStyle = if (block.isItalic) FontStyle.Italic else FontStyle.Normal
                ),
                color = c.onSurface,
                modifier = if (block.isBullet) Modifier.padding(start = 8.dp) else Modifier
            )
        }
        is WordBlock.TableBlock -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .border(1.dp, c.border, RoundedCornerShape(4.dp))
            ) {
                if (block.headers.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surfaceSecondary)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        block.headers.forEachIndexed { idx, col ->
                            Text(
                                text = col,
                                style = t.labelSm.copy(fontSize = (11f * zoom).sp),
                                color = c.onSurface,
                                textAlign = if (idx > 0 && block.headers.size <= 3 && col.any { it.isDigit() }) TextAlign.Start else TextAlign.Start,
                                modifier = Modifier.weight(1f).padding(end = 4.dp)
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = c.border)
                }
                block.rows.forEachIndexed { rIdx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        val cols = maxOf(block.headers.size, row.size).coerceAtLeast(1)
                        for (cIdx in 0 until cols) {
                            Text(
                                text = row.getOrElse(cIdx) { "" },
                                style = t.bodySm.copy(fontSize = (12f * zoom).sp),
                                color = c.onSurface,
                                modifier = Modifier.weight(1f).padding(end = 4.dp)
                            )
                        }
                    }
                    if (rIdx < block.rows.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }
        }
        is WordBlock.ImageBlock -> {
            val bmp = remember(block.name, block.bytes.size) {
                BitmapFactory.decodeByteArray(block.bytes, 0, block.bytes.size)
            }
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = block.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, c.border, RoundedCornerShape(4.dp))
                )
            }
        }
        is WordBlock.PageBreakMarker -> Unit
    }
}

private fun highlightQuery(
    text: String,
    query: String,
    highlightBg: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color
): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var idx = 0
        while (idx < text.length) {
            val hit = text.indexOf(q, startIndex = idx, ignoreCase = true)
            if (hit < 0) {
                append(text.substring(idx))
                break
            }
            if (hit > idx) append(text.substring(idx, hit))
            withStyle(SpanStyle(background = highlightBg, color = textColor, fontWeight = FontWeight.Medium)) {
                append(text.substring(hit, hit + q.length))
            }
            idx = hit + q.length
        }
    }
}
