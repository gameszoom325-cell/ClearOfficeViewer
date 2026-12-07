package com.clearoffice.viewer.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.HistoryRecord
import com.clearoffice.viewer.data.model.SortOrder
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.ui.ClearOfficeViewModel
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.components.SortOrderDialog
import com.clearoffice.viewer.ui.theme.ClearOffice
import com.clearoffice.viewer.ui.theme.FormatBadgeBox

@Composable
fun HistoryScreen(
    history: List<HistoryRecord>,
    onOpenHistory: (HistoryRecord) -> Unit,
    onRemoveEntry: (String) -> Unit,
    onClearAll: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(SortOrder.LAST_OPENED) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val filteredAndSorted = remember(history, searchQuery, sortOrder) {
        val q = searchQuery.trim()
        val matching = if (q.isEmpty()) history else history.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.kind.shortLabel.contains(q, ignoreCase = true) ||
                (it.localPath?.contains(q, ignoreCase = true) == true)
        }
        ClearOfficeViewModel.sortHistory(matching, sortOrder)
    }

    val grouped = remember(filteredAndSorted, sortOrder) {
        if (sortOrder == SortOrder.LAST_OPENED) {
            val order = listOf("Today", "Yesterday", "Previous 7 days", "Earlier")
            val byGroup = filteredAndSorted.groupBy { DeviceFileScanner.historyGroupLabel(it.lastOpenedEpochMs) }
            order.mapNotNull { g -> byGroup[g]?.let { g to it } }
        } else {
            listOf("All history (${filteredAndSorted.size})" to filteredAndSorted)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top App Bar matching Stitch `history`
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("History", style = t.headlineMd, color = c.onSurface)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Search, "Search history", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { showSortDialog = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, "Sort history", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = history.isNotEmpty()) { showClearConfirm = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Clear all",
                                style = t.labelSm,
                                color = if (history.isNotEmpty()) c.error else c.textSecondary
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }
        }

        if (searchOpen) {
            InlineSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search history by name, type, or path...",
                onClose = {
                    searchQuery = ""
                    searchOpen = false
                }
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            if (grouped.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border)
                    ) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matching history entries" else "No document history yet",
                                style = t.titleSm,
                                color = c.onSurface
                            )
                            Text(
                                text = "Every PDF, Word, PowerPoint, Excel, CSV, or image you open is saved here offline.",
                                style = t.bodySm,
                                color = c.textSecondary
                            )
                        }
                    }
                }
            } else {
                grouped.forEach { (sectionLabel, entries) ->
                    item(key = sectionLabel) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = sectionLabel,
                                style = t.titleSm,
                                color = c.onSurfaceSecondary,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.surface)
                            ) {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                entries.forEachIndexed { idx, entry ->
                                    HistoryRow(
                                        entry = entry,
                                        isTodayOrYesterday = sectionLabel == "Today" || sectionLabel == "Yesterday",
                                        onClick = { onOpenHistory(entry) },
                                        onRemove = { onRemoveEntry(entry.documentKey) }
                                    )
                                    if (idx < entries.lastIndex) {
                                        HorizontalDivider(thickness = 1.dp, color = c.border)
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSortDialog) {
        SortOrderDialog(
            current = sortOrder,
            onSelect = { sortOrder = it },
            onDismiss = { showSortDialog = false }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = c.surface,
            title = { Text("Clear all history?", style = t.headlineMd, color = c.onSurface) },
            text = {
                Text(
                    "This removes all ${history.size} document history entries from ClearOfficeViewer. Your original files will not be deleted.",
                    style = t.bodyMd,
                    color = c.onSurfaceSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    }
                ) {
                    Text("Clear all", color = c.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = c.accent)
                }
            }
        )
    }
}

@Composable
private fun HistoryRow(
    entry: HistoryRecord,
    isTodayOrYesterday: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    val timeOrDate = if (isTodayOrYesterday) {
        DeviceFileScanner.formatTimeOnly(entry.lastOpenedEpochMs)
    } else {
        DeviceFileScanner.formatDateOnly(entry.lastOpenedEpochMs)
    }

    val progressPart = when (entry.kind) {
        DocumentKind.POWERPOINT -> "Slide ${entry.lastPageOrSlide} of ${entry.totalPagesOrSlides}"
        DocumentKind.PDF, DocumentKind.WORD -> "Page ${entry.lastPageOrSlide} of ${entry.totalPagesOrSlides}"
        DocumentKind.EXCEL -> entry.extraSummary.ifBlank { "${entry.totalPagesOrSlides} sheet(s)" }
        DocumentKind.IMAGE -> entry.extraSummary.ifBlank { DeviceFileScanner.formatFileSize(entry.sizeBytes) }
        else -> DeviceFileScanner.formatFileSize(entry.sizeBytes)
    }

    val openLabel = if (entry.openCount == 1) "Opened 1 time" else "Opened ${entry.openCount} times"
    val subtitle = "$timeOrDate · $progressPart · $openLabel"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FormatBadgeBox(kind = entry.kind, boxSize = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.displayName,
                style = t.titleSm,
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = t.bodySm,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Remove ${entry.displayName} from history",
                tint = c.onSurfaceSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
