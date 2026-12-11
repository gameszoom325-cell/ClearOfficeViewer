package com.clearoffice.viewer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.office.SpreadsheetEngine
import com.clearoffice.viewer.engine.office.WorkbookModel
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun SpreadsheetViewerScreen(
    doc: OpenedDocumentInfo,
    onProgressChanged: (sheetCount: Int, summary: String) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var workbook by remember(doc.documentKey) { mutableStateOf<WorkbookModel?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var activeSheetIndex by remember(doc.documentKey) { mutableIntStateOf(0) }
    var selectedCell by remember(doc.documentKey) { mutableStateOf(0 to 0) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(1.0f) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var showZoomMenu by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }

    LaunchedEffect(doc.localFile.absolutePath) {
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching { SpreadsheetEngine.load(doc.localFile, doc.displayName) }
        }
        loaded.onSuccess { wb ->
            workbook = wb
            val firstSheetName = wb.sheets.firstOrNull()?.name ?: "Sheet1"
            onProgressChanged(wb.sheets.size, "Sheet: $firstSheetName")
        }.onFailure { err ->
            loadError = err.message ?: "Unable to parse spreadsheet."
        }
    }

    val currentSheet = workbook?.sheets?.getOrNull(activeSheetIndex)

    LaunchedEffect(activeSheetIndex, workbook) {
        val wb = workbook ?: return@LaunchedEffect
        val sheetName = currentSheet?.name ?: "Sheet1"
        onProgressChanged(wb.sheets.size, "Sheet: $sheetName")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top Toolbar matching `excel_spreadsheet_viewer`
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
                            val count = workbook?.sheets?.size ?: 1
                            val fmt = workbook?.formatLabel ?: "XLSX"
                            Text(
                                "$fmt · $count ${if (count == 1) "sheet" else "sheets"} · ${(zoomScale * 100).roundToInt()}%",
                                style = t.monoSm,
                                color = c.xlsInk,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Search, "Search workbook", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { zoomScale = (zoomScale / 1.18f).coerceIn(0.55f, 2.8f) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Outlined.Remove, "Zoom out", tint = c.onSurface, modifier = Modifier.size(16.dp))
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(c.surfaceSecondary)
                                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                    .clickable { showZoomMenu = true }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text("${(zoomScale * 100).roundToInt()}%", style = t.monoSm, color = c.onSurface)
                            }
                            DropdownMenu(expanded = showZoomMenu, onDismissRequest = { showZoomMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Actual size (100%)") },
                                    onClick = { showZoomMenu = false; zoomScale = 1.0f }
                                )
                                DropdownMenuItem(
                                    text = { Text("Fit columns cleanly") },
                                    onClick = { showZoomMenu = false; zoomScale = 0.85f }
                                )
                                DropdownMenuItem(
                                    text = { Text("Reset zoom") },
                                    onClick = { showZoomMenu = false; zoomScale = 1.0f }
                                )
                                HorizontalDivider()
                                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f).forEach { preset ->
                                    DropdownMenuItem(
                                        text = { Text("${(preset * 100).roundToInt()}%") },
                                        onClick = { showZoomMenu = false; zoomScale = preset }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { zoomScale = (zoomScale * 1.18f).coerceIn(0.55f, 2.8f) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Outlined.Add, "Zoom in", tint = c.onSurface, modifier = Modifier.size(16.dp))
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Outlined.MoreVert, "More", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Workbook details") },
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
                    if (q.isNotBlank() && currentSheet != null) {
                        val hit = currentSheet.cells.values.firstOrNull {
                            it.displayValue.contains(q, ignoreCase = true) || it.formula?.contains(q, ignoreCase = true) == true
                        }
                        if (hit != null) {
                            selectedCell = hit.rowIndex to hit.colIndex
                        }
                    }
                },
                placeholder = "Search cells in ${currentSheet?.name ?: "sheet"}...",
                onClose = {
                    searchQuery = ""
                    searchOpen = false
                }
            )
        }

        // Selected Cell Formula Bar
        val activeCell = currentSheet?.cellAt(selectedCell.first, selectedCell.second)
        val selectedRef = "${SpreadsheetEngine.columnIndexToLabel(selectedCell.second)}${selectedCell.first + 1}"
        val formulaDisplay = activeCell?.formula ?: activeCell?.displayValue.orEmpty()
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(c.surfaceSecondary)
                            .border(1.dp, c.border, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(selectedRef, style = t.monoSm, color = c.onSurface)
                    }
                    Text("fx", style = t.monoSm, color = c.textSecondary)
                    Text(
                        text = formulaDisplay.ifEmpty { "(empty)" },
                        style = t.monoSm,
                        color = if (formulaDisplay.isEmpty()) c.textSecondary else c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }
        }

        // 2D Scrollable Spreadsheet Grid
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(c.surface)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            zoomScale = if (zoomScale > 1.25f) 1.0f else 1.65f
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
                                    zoomScale = (zoomScale * zoomChange).coerceIn(0.55f, 2.8f)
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
                        Text("Could not open workbook", style = t.headlineMd, color = c.error)
                        Spacer(Modifier.height(6.dp))
                        Text(loadError.orEmpty(), style = t.bodyMd, color = c.onSurfaceSecondary)
                    }
                }
                currentSheet == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = c.accent)
                }
                else -> {
                    val colCount = currentSheet.colCount.coerceAtLeast(4).coerceAtMost(80)
                    val rowCount = currentSheet.rowCount.coerceAtLeast(10).coerceAtMost(2000)
                    val rowNumWidth = (44f * zoomScale).dp
                    val hScroll = rememberScrollState()

                    Column(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                        // Sticky Column Header Row
                        Row(
                            modifier = Modifier
                                .background(c.surfaceSecondary)
                                .border(0.5.dp, c.border)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(rowNumWidth)
                                    .height((32f * zoomScale).dp)
                                    .border(0.5.dp, c.border),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("", style = t.monoSm)
                            }
                            for (colIdx in 0 until colCount) {
                                val isSelCol = colIdx == selectedCell.second
                                val colW = (currentSheet.widthDpForCol(colIdx) * zoomScale).dp
                                Box(
                                    modifier = Modifier
                                        .width(colW)
                                        .height((32f * zoomScale).dp)
                                        .background(if (isSelCol) c.xlsTint else c.surfaceSecondary)
                                        .border(0.5.dp, c.border),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = SpreadsheetEngine.columnIndexToLabel(colIdx),
                                        style = t.monoSm.copy(fontSize = (12f * zoomScale).sp),
                                        color = if (isSelCol) c.xlsInk else c.onSurfaceSecondary
                                    )
                                }
                            }
                        }

                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(rowCount) { rowIdx ->
                                val isSelRow = rowIdx == selectedCell.first
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    // Sticky-style Row Index Cell
                                    Box(
                                        modifier = Modifier
                                            .width(rowNumWidth)
                                            .height((36f * zoomScale).dp)
                                            .background(if (isSelRow) c.xlsTint else c.surfaceSecondary)
                                            .border(0.5.dp, c.border),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${rowIdx + 1}",
                                            style = t.monoSm.copy(fontSize = (11f * zoomScale).sp),
                                            color = if (isSelRow) c.xlsInk else c.textSecondary
                                        )
                                    }

                                    for (colIdx in 0 until colCount) {
                                        val cell = currentSheet.cellAt(rowIdx, colIdx)
                                        val isActive = isSelRow && colIdx == selectedCell.second
                                        val matchesSearch = searchQuery.isNotBlank() &&
                                            cell?.displayValue?.contains(searchQuery.trim(), ignoreCase = true) == true
                                        val cellBg = when {
                                            isActive -> c.xlsTint
                                            matchesSearch -> c.highlightYellow
                                            else -> c.surface
                                        }
                                        val borderColor = if (isActive) c.xlsInk else c.border
                                        val borderWidth = if (isActive) 2.dp else 0.5.dp

                                        val cellW = (currentSheet.widthDpForCol(colIdx) * zoomScale).dp
                                        Box(
                                            modifier = Modifier
                                                .width(cellW)
                                                .height((36f * zoomScale).dp)
                                                .background(cellBg)
                                                .border(borderWidth, borderColor)
                                                .clickable { selectedCell = rowIdx to colIdx }
                                                .padding(horizontal = 8.dp),
                                            contentAlignment = if (cell?.isNumeric == true) Alignment.CenterEnd else Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = cell?.displayValue.orEmpty(),
                                                style = t.bodySm.copy(
                                                    fontSize = (12f * zoomScale).sp,
                                                    fontWeight = if (rowIdx == 0 || isActive) FontWeight.Medium else FontWeight.Normal
                                                ),
                                                color = if (isActive && !c.isDark) c.xlsInk else if (isActive) Color(0xFF137333) else c.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = if (cell?.isNumeric == true) TextAlign.End else TextAlign.Start
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Worksheet Tabs & Aggregate Footer matching Stitch `excel_spreadsheet_viewer`
        val columnNumbers = remember(currentSheet, selectedCell) {
            if (currentSheet == null) emptyList()
            else (0 until currentSheet.rowCount)
                .mapNotNull { r -> currentSheet.cellAt(r, selectedCell.second)?.numericValue }
        }
        val sumText = if (columnNumbers.isNotEmpty()) {
            String.format(Locale.US, "SUM: %,.2f", columnNumbers.sum())
        } else {
            "ROWS: ${currentSheet?.rowCount ?: 0}"
        }
        val avgText = if (columnNumbers.isNotEmpty()) {
            String.format(Locale.US, "AVG: %,.2f", columnNumbers.average())
        } else {
            "COLS: ${currentSheet?.colCount ?: 0}"
        }

        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp)
                ) {
                    workbook?.sheets.orEmpty().forEachIndexed { idx, sheet ->
                        val active = idx == activeSheetIndex
                        Column(
                            modifier = Modifier
                                .clickable {
                                    activeSheetIndex = idx
                                    selectedCell = 0 to 0
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = sheet.name,
                                style = t.labelSm,
                                color = if (active) c.xlsInk else c.onSurfaceSecondary
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(c.surfaceSecondary)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(sumText, style = t.monoSm, color = c.textSecondary)
                    Text(avgText, style = t.monoSm, color = c.textSecondary)
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = c.surface,
            title = { Text("Workbook details", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.displayName, style = t.titleSm, color = c.onSurface)
                    Text("Worksheets: ${workbook?.sheets?.size ?: 0}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Active sheet rows: ${currentSheet?.rowCount ?: 0}", style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Path: ${doc.localFile.absolutePath}", style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = c.accent) } }
        )
    }
}
