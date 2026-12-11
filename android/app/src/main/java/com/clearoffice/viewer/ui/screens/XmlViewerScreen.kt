package com.clearoffice.viewer.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WrapText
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.office.XmlDocumentModel
import com.clearoffice.viewer.engine.office.XmlEngine
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun XmlViewerScreen(
    doc: OpenedDocumentInfo,
    onProgressChanged: (summary: String) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var model by remember(doc.documentKey) { mutableStateOf<XmlDocumentModel?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(1.0f) }
    var wordWrap by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var matchedLineIndices by remember { mutableStateOf<List<Int>>(emptyList()) }
    var activeMatchPos by remember { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val hScrollState = rememberScrollState()

    LaunchedEffect(doc.localFile.absolutePath) {
        loadError = null
        val res = withContext(Dispatchers.IO) {
            runCatching { XmlEngine.load(doc.localFile, doc.displayName) }
        }
        res.onSuccess { m ->
            model = m
            onProgressChanged("${m.lines.size} lines · <${m.rootElementName}>")
        }.onFailure { err ->
            loadError = err.message ?: "Unable to read XML file."
        }
    }

    LaunchedEffect(searchQuery, model) {
        val m = model ?: return@LaunchedEffect
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            matchedLineIndices = emptyList()
            activeMatchPos = 0
        } else {
            matchedLineIndices = m.lines.indices.filter { m.lines[it].contains(q, ignoreCase = true) }
            activeMatchPos = 0
            matchedLineIndices.firstOrNull()?.let { targetLine ->
                listState.animateScrollToItem(targetLine)
            }
        }
    }

    val xmlInk = Color(0xFF0E7490)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top Toolbar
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
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.onSurface, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(doc.displayName, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val lineCount = model?.lines?.size ?: 0
                            Text(
                                "XML · $lineCount lines · ${(zoomScale * 100).roundToInt()}%",
                                style = t.monoSm,
                                color = if (c.isDark) c.accent else xmlInk,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Search, "Search XML", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { wordWrap = !wordWrap },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (wordWrap) c.accentContainer else c.surface)
                        ) {
                            Icon(
                                Icons.Outlined.WrapText,
                                "Toggle word wrap",
                                tint = if (wordWrap) c.accent else c.onSurfaceSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                val text = model?.fullTextForCopy.orEmpty()
                                if (text.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(text))
                                    Toast.makeText(context, "XML copied", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "Copy XML", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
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
            Column(modifier = Modifier.background(c.surface)) {
                InlineSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search XML tags, attributes, values...",
                    onClose = {
                        searchQuery = ""
                        searchOpen = false
                    }
                )
                if (matchedLineIndices.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${activeMatchPos + 1} / ${matchedLineIndices.size} matching lines",
                            style = t.monoSm,
                            color = c.onSurfaceSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    activeMatchPos = (activeMatchPos - 1 + matchedLineIndices.size) % matchedLineIndices.size
                                    scope.launch { listState.animateScrollToItem(matchedLineIndices[activeMatchPos]) }
                                },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Outlined.KeyboardArrowUp, "Previous", tint = c.onSurface) }
                            IconButton(
                                onClick = {
                                    activeMatchPos = (activeMatchPos + 1) % matchedLineIndices.size
                                    scope.launch { listState.animateScrollToItem(matchedLineIndices[activeMatchPos]) }
                                },
                                modifier = Modifier.size(30.dp)
                            ) { Icon(Icons.Outlined.KeyboardArrowDown, "Next", tint = c.onSurface) }
                        }
                    }
                }
            }
        }

        // Code / XML Viewing Canvas (two-finger pinch-zoom + double-tap + horizontal/vertical scroll)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            zoomScale = if (zoomScale > 1.25f) 1.0f else 1.75f
                        }
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (abs(zoomChange - 1f) > 0.002f) {
                                    zoomScale = (zoomScale * zoomChange).coerceIn(0.65f, 3.0f)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
        ) {
            when {
                loadError != null -> {
                    Column(modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                        Text("Could not open XML", style = t.headlineMd, color = c.error)
                        Spacer(Modifier.height(6.dp))
                        Text(loadError.orEmpty(), style = t.bodyMd, color = c.onSurfaceSecondary)
                    }
                }
                model == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = c.accent)
                }
                else -> {
                    val m = model!!
                    val fontSize = (13f * zoomScale).sp
                    val lineHeight = (19.5f * zoomScale).sp
                    val gutterWidth = (46f * zoomScale.coerceAtLeast(0.85f)).dp

                    Column(modifier = Modifier.fillMaxSize()) {
                        if (!m.isWellFormed || m.isTruncated) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.surfaceSecondary)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = buildString {
                                        if (!m.isWellFormed) append("Showing raw/auto-indented XML. ")
                                        if (m.isTruncated) append("Truncated for smooth mobile viewing.")
                                    },
                                    style = t.bodySm,
                                    color = c.onSurfaceSecondary
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = c.border)
                        }

                        SelectionContainer {
                            val scrollMod = if (wordWrap) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(hScrollState)
                            }
                            LazyColumn(
                                state = listState,
                                modifier = scrollMod.background(c.surface).padding(vertical = 8.dp)
                            ) {
                                itemsIndexed(m.lines) { idx, line ->
                                    val isActiveHit = matchedLineIndices.getOrNull(activeMatchPos) == idx
                                    val rowBg = when {
                                        isActiveHit -> c.highlightYellow.copy(alpha = 0.28f)
                                        idx in matchedLineIndices -> c.highlightYellow.copy(alpha = 0.14f)
                                        else -> Color.Transparent
                                    }
                                    Row(
                                        modifier = Modifier
                                            .then(if (wordWrap) Modifier.fillMaxWidth() else Modifier)
                                            .background(rowBg)
                                            .padding(horizontal = 8.dp, vertical = 1.5.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = t.monoSm.copy(fontSize = (11f * zoomScale).sp, lineHeight = lineHeight),
                                            color = c.textSecondary,
                                            modifier = Modifier.width(gutterWidth)
                                        )
                                        Text(
                                            text = syntaxHighlightXmlLine(
                                                line = line,
                                                query = searchQuery,
                                                isDark = c.isDark,
                                                baseColor = c.onSurface,
                                                highlightBg = c.highlightYellow
                                            ),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = fontSize,
                                            lineHeight = lineHeight,
                                            softWrap = wordWrap
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Zoom & Wrapping Controls
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (wordWrap) "Wrap: ON" else "Scroll: 2D",
                        style = t.labelSm,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { wordWrap = !wordWrap }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = { zoomScale = (zoomScale - 0.15f).coerceAtLeast(0.65f) },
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
                                onClick = { zoomScale = (zoomScale + 0.15f).coerceAtMost(3.0f) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(Icons.Outlined.Add, "Zoom in", tint = c.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(
                            onClick = { zoomScale = 1.0f },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.RestartAlt, "Reset zoom", tint = c.onSurfaceSecondary, modifier = Modifier.size(18.dp))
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
            title = { Text("XML document details", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.displayName, style = t.titleSm, color = c.onSurface)
                    Text("Root element: <${model?.rootElementName ?: "xml"}>", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Lines: ${model?.lines?.size ?: 0}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Size: ${DeviceFileScanner.formatFileSize(doc.sizeBytes)}", style = t.bodySm, color = c.onSurfaceSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = c.accent) } }
        )
    }
}

private fun syntaxHighlightXmlLine(
    line: String,
    query: String,
    isDark: Boolean,
    baseColor: Color,
    highlightBg: Color
): AnnotatedString {
    val bracketColor = if (isDark) Color(0xFF9AA0A6) else Color(0xFF5F6368)
    val tagColor = if (isDark) Color(0xFF7BAAF7) else Color(0xFF1D4ED8)
    val attrColor = if (isDark) Color(0xFF86EFAC) else Color(0xFF0E7490)
    val valColor = if (isDark) Color(0xFFFDBA74) else Color(0xFFB45309)
    val commentColor = if (isDark) Color(0xFF8E918F) else Color(0xFF6B7280)

    val q = query.trim()

    return buildAnnotatedString {
        var i = 0
        while (i < line.length) {
            if (line.startsWith("<!--", i)) {
                val end = line.indexOf("-->", i + 4).let { if (it < 0) line.length else it + 3 }
                withStyle(SpanStyle(color = commentColor)) { append(line.substring(i, end)) }
                i = end
                continue
            }
            val lt = line.indexOf('<', i)
            if (lt < 0) {
                append(line.substring(i))
                break
            }
            if (lt > i) {
                withStyle(SpanStyle(color = baseColor)) { append(line.substring(i, lt)) }
            }
            val gt = line.indexOf('>', lt + 1)
            if (gt < 0) {
                withStyle(SpanStyle(color = tagColor)) { append(line.substring(lt)) }
                break
            }

            // Inside <...>
            val token = line.substring(lt, gt + 1)
            appendStyledTag(token, bracketColor, tagColor, attrColor, valColor)
            i = gt + 1
        }

        if (q.isNotEmpty()) {
            var searchFrom = 0
            while (true) {
                val hit = line.indexOf(q, startIndex = searchFrom, ignoreCase = true)
                if (hit < 0) break
                addStyle(SpanStyle(background = highlightBg, color = Color(0xFF202124), fontWeight = FontWeight.Bold), hit, hit + q.length)
                searchFrom = hit + q.length.coerceAtLeast(1)
            }
        }
    }
}

private fun AnnotatedString.Builder.appendStyledTag(
    tagText: String,
    bracketColor: Color,
    tagColor: Color,
    attrColor: Color,
    valColor: Color
) {
    var idx = 0
    val prefix = when {
        tagText.startsWith("</") -> "</"
        tagText.startsWith("<?") -> "<?"
        tagText.startsWith("<!") -> "<!"
        else -> "<"
    }
    withStyle(SpanStyle(color = bracketColor)) { append(prefix) }
    idx = prefix.length

    val suffix = when {
        tagText.endsWith("/>") -> "/>"
        tagText.endsWith("?>") -> "?>"
        else -> ">"
    }
    val innerEnd = (tagText.length - suffix.length).coerceAtLeast(idx)

    // Element name
    var nameEnd = idx
    while (nameEnd < innerEnd && !tagText[nameEnd].isWhitespace()) nameEnd++
    if (nameEnd > idx) {
        withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold)) {
            append(tagText.substring(idx, nameEnd))
        }
    }
    idx = nameEnd

    // Attributes & quoted values
    while (idx < innerEnd) {
        val ch = tagText[idx]
        if (ch.isWhitespace() || ch == '=') {
            withStyle(SpanStyle(color = bracketColor)) { append(ch) }
            idx++
        } else if (ch == '"' || ch == '\'') {
            val closeQuote = tagText.indexOf(ch, idx + 1)
            val end = if (closeQuote in (idx + 1) until innerEnd) closeQuote + 1 else innerEnd
            withStyle(SpanStyle(color = valColor)) { append(tagText.substring(idx, end)) }
            idx = end
        } else {
            var attrEnd = idx
            while (attrEnd < innerEnd && !tagText[attrEnd].isWhitespace() && tagText[attrEnd] != '=' && tagText[attrEnd] != '"' && tagText[attrEnd] != '\'') {
                attrEnd++
            }
            withStyle(SpanStyle(color = attrColor)) { append(tagText.substring(idx, attrEnd)) }
            idx = attrEnd
        }
    }

    withStyle(SpanStyle(color = bracketColor)) { append(suffix) }
}
