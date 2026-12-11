package com.clearoffice.viewer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewList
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
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.HistoryRecord
import com.clearoffice.viewer.data.model.SortOrder
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.ui.components.DocumentActionsSheet
import com.clearoffice.viewer.ui.components.DocumentGridCard
import com.clearoffice.viewer.ui.components.DocumentListRow
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.components.SortOrderDialog
import com.clearoffice.viewer.ui.components.StitchFilterChipsBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import java.io.File

private sealed interface RecentRowEntry {
    val name: String
    val kind: DocumentKind
    val sizeBytes: Long
    val timestampMs: Long
    val subtitle: String

    data class HistoryItem(val record: HistoryRecord) : RecentRowEntry {
        override val name: String get() = record.displayName
        override val kind: DocumentKind get() = record.kind
        override val sizeBytes: Long get() = record.sizeBytes
        override val timestampMs: Long get() = record.lastOpenedEpochMs
        override val subtitle: String
            get() {
                val base = "${DeviceFileScanner.formatFileSize(record.sizeBytes)} · ${DeviceFileScanner.formatRelativeDateTime(record.lastOpenedEpochMs)}"
                val pos = when (record.kind) {
                    DocumentKind.PDF, DocumentKind.WORD -> " · Page ${record.lastPageOrSlide}"
                    DocumentKind.POWERPOINT -> " · Slide ${record.lastPageOrSlide}"
                    else -> ""
                }
                return "$base$pos"
            }
    }

    data class DeviceItem(val item: DeviceFileItem) : RecentRowEntry {
        override val name: String get() = item.displayName
        override val kind: DocumentKind get() = item.kind
        override val sizeBytes: Long get() = item.sizeBytes
        override val timestampMs: Long get() = item.lastModifiedEpochMs
        override val subtitle: String
            get() = "${DeviceFileScanner.formatFileSize(item.sizeBytes)} · ${DeviceFileScanner.formatRelativeDateTime(item.lastModifiedEpochMs)}"
    }
}

@Composable
fun RecentDocumentsScreen(
    initialFilter: DocumentKind?,
    history: List<HistoryRecord>,
    deviceDocuments: List<DeviceFileItem>,
    isGrid: Boolean,
    onToggleGrid: () -> Unit,
    onBack: () -> Unit,
    onOpenHistory: (HistoryRecord) -> Unit,
    onOpenDeviceFile: (DeviceFileItem) -> Unit,
    onTogglePin: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onShareFile: (File?, String) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var selectedFilter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var sortOrder by remember { mutableStateOf(SortOrder.LAST_OPENED) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showSortDialog by remember { mutableStateOf(false) }
    var actionItem by remember { mutableStateOf<RecentRowEntry?>(null) }
    var detailsItem by remember { mutableStateOf<RecentRowEntry?>(null) }

    val chips = listOf(
        null to "All",
        DocumentKind.PDF to "PDF",
        DocumentKind.WORD to "Word",
        DocumentKind.POWERPOINT to "PowerPoint",
        DocumentKind.EXCEL to "Excel",
        DocumentKind.XML to "XML",
        DocumentKind.IMAGE to "Images"
    )

    val filteredItems = remember(history, deviceDocuments, selectedFilter, sortOrder, searchQuery) {
        val seenKeys = history.map { it.documentKey }.toSet()
        val seenNamesAndSizes = history.map { it.displayName to it.sizeBytes }.toSet()
        val combined = buildList {
            history.forEach { add(RecentRowEntry.HistoryItem(it)) }
            deviceDocuments.forEach {
                if (!it.isDirectory &&
                    it.id !in seenKeys &&
                    it.uri.toString() !in seenKeys &&
                    (it.displayName to it.sizeBytes) !in seenNamesAndSizes
                ) {
                    add(RecentRowEntry.DeviceItem(it))
                }
            }
        }
        val byKind = if (selectedFilter == null) combined else combined.filter { it.kind == selectedFilter }
        val byQuery = if (searchQuery.isBlank()) byKind else byKind.filter {
            it.name.contains(searchQuery.trim(), ignoreCase = true)
        }
        when (sortOrder) {
            SortOrder.LAST_OPENED -> byQuery.sortedByDescending { it.timestampMs }
            SortOrder.NAME_ASC -> byQuery.sortedBy { it.name.lowercase() }
            SortOrder.SIZE_DESC -> byQuery.sortedByDescending { it.sizeBytes }
            SortOrder.TYPE -> byQuery.sortedWith(compareBy<RecentRowEntry> { it.kind.shortLabel }.thenBy { it.name.lowercase() })
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Contextual Top App Bar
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back to home",
                                tint = c.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = "Recent documents",
                            style = t.headlineMd,
                            color = c.onSurface
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Search, "Search", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { showSortDialog = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, "Sort", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onToggleGrid, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = if (isGrid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "Toggle grid",
                                tint = c.onSurfaceSecondary,
                                modifier = Modifier.size(22.dp)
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
                placeholder = "Search recent documents...",
                onClose = {
                    searchQuery = ""
                    searchOpen = false
                }
            )
        }

        StitchFilterChipsBar(
            chips = chips,
            selectedKind = selectedFilter,
            onSelectKind = { selectedFilter = it }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${filteredItems.size} documents · Sorted by ${sortOrder.label}",
                        style = t.bodySm,
                        color = c.onSurfaceSecondary
                    )
                }
            }

            if (filteredItems.isEmpty()) {
                item {
                    Surface(
                        color = c.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text("No matching documents", style = t.titleSm, color = c.onSurface)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Try clearing filters or open a document from device storage.",
                                style = t.bodySm,
                                color = c.textSecondary
                            )
                        }
                    }
                }
            } else if (isGrid) {
                val pairs = filteredItems.chunked(2)
                itemsIndexed(pairs) { _, pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { entry ->
                            DocumentGridCard(
                                name = entry.name,
                                subtitle = entry.subtitle,
                                kind = entry.kind,
                                onClick = {
                                    when (entry) {
                                        is RecentRowEntry.HistoryItem -> onOpenHistory(entry.record)
                                        is RecentRowEntry.DeviceItem -> onOpenDeviceFile(entry.item)
                                    }
                                },
                                onMoreClick = { actionItem = entry },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                item { HorizontalDivider(thickness = 1.dp, color = c.border) }
                itemsIndexed(filteredItems) { index, entry ->
                    Column(modifier = Modifier.background(c.surface)) {
                        DocumentListRow(
                            name = entry.name,
                            subtitle = entry.subtitle,
                            kind = entry.kind,
                            onClick = {
                                when (entry) {
                                    is RecentRowEntry.HistoryItem -> onOpenHistory(entry.record)
                                    is RecentRowEntry.DeviceItem -> onOpenDeviceFile(entry.item)
                                }
                            },
                            onMoreClick = { actionItem = entry }
                        )
                        HorizontalDivider(thickness = 1.dp, color = c.border)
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

    actionItem?.let { entry ->
        DocumentActionsSheet(
            title = entry.name,
            subtitle = entry.subtitle,
            kind = entry.kind,
            isPinned = (entry as? RecentRowEntry.HistoryItem)?.record?.pinned,
            canRemoveHistory = entry is RecentRowEntry.HistoryItem,
            onDismiss = { actionItem = null },
            onOpen = {
                when (entry) {
                    is RecentRowEntry.HistoryItem -> onOpenHistory(entry.record)
                    is RecentRowEntry.DeviceItem -> onOpenDeviceFile(entry.item)
                }
            },
            onDetails = { detailsItem = entry },
            onShare = {
                when (entry) {
                    is RecentRowEntry.HistoryItem -> onShareFile(entry.record.localPath?.let { File(it) }, entry.record.uriString)
                    is RecentRowEntry.DeviceItem -> onShareFile(entry.item.filePath?.let { File(it) }, entry.item.uri.toString())
                }
            },
            onTogglePin = (entry as? RecentRowEntry.HistoryItem)?.let { { onTogglePin(it.record.documentKey) } },
            onRemove = (entry as? RecentRowEntry.HistoryItem)?.let { { onRemoveHistory(it.record.documentKey) } }
        )
    }

    detailsItem?.let { entry ->
        AlertDialog(
            onDismissRequest = { detailsItem = null },
            containerColor = c.surface,
            title = { Text("Document details", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.name, style = t.titleSm, color = c.onSurface)
                    Text(entry.subtitle, style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsItem = null }) { Text("Close", color = c.accent) }
            }
        )
    }
}
