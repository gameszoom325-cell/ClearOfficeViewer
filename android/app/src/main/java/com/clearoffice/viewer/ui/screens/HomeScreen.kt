package com.clearoffice.viewer.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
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
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.HistoryRecord
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.ui.components.DocumentActionsSheet
import com.clearoffice.viewer.ui.components.DocumentGridCard
import com.clearoffice.viewer.ui.components.DocumentListRow
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import com.clearoffice.viewer.ui.theme.ClearOfficeLogo
import com.clearoffice.viewer.ui.theme.FormatBadgeBox
import com.clearoffice.viewer.ui.theme.FormatBadgeColors
import java.io.File

private sealed interface HomeDocTarget {
    data class FromHistory(val record: HistoryRecord) : HomeDocTarget
    data class FromDevice(val item: DeviceFileItem) : HomeDocTarget
}

@Composable
fun HomeScreen(
    history: List<HistoryRecord>,
    deviceDocuments: List<DeviceFileItem>,
    isGrid: Boolean,
    onToggleGrid: () -> Unit,
    onQuickAccessKind: (DocumentKind) -> Unit,
    onOpenRecentAll: () -> Unit,
    onOpenFilesTab: () -> Unit,
    onLaunchFilePicker: () -> Unit,
    onLaunchImportPicker: () -> Unit,
    onOpenHistory: (HistoryRecord) -> Unit,
    onOpenDeviceFile: (DeviceFileItem) -> Unit,
    onTogglePin: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onShareFile: (File?, String) -> Unit,
    onImportCopy: (android.net.Uri) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var actionTarget by remember { mutableStateOf<HomeDocTarget?>(null) }
    var detailsTarget by remember { mutableStateOf<HomeDocTarget?>(null) }

    // Deduplicated recent items: real history entries first, supplemented by real device files
    val historyKeys = remember(history) { history.map { it.documentKey }.toSet() }
    val historyNamesAndSizes = remember(history) { history.map { it.displayName to it.sizeBytes }.toSet() }
    val combinedRows = remember(history, deviceDocuments, searchQuery) {
        val fromHistory = history.map { HomeDocTarget.FromHistory(it) }
        val fromDevice = deviceDocuments
            .filter {
                !it.isDirectory &&
                    it.id !in historyKeys &&
                    it.uri.toString() !in historyKeys &&
                    (it.displayName to it.sizeBytes) !in historyNamesAndSizes
            }
            .map { HomeDocTarget.FromDevice(it) }
        val all = fromHistory + fromDevice
        if (searchQuery.isBlank()) all
        else all.filter {
            val name = when (it) {
                is HomeDocTarget.FromHistory -> it.record.displayName
                is HomeDocTarget.FromDevice -> it.item.displayName
            }
            name.contains(searchQuery.trim(), ignoreCase = true)
        }
    }

    val continueReadingItems = remember(history) {
        history.take(2)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Top App Bar (matches Stitch 56dp height)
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ClearOfficeLogo(size = 28.dp)
                            Text(
                                text = "ClearOfficeViewer",
                                style = t.headlineMd,
                                color = c.onSurface
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { searchOpen = !searchOpen },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = "Search documents",
                                    tint = c.onSurfaceSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            IconButton(
                                onClick = onToggleGrid,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (isGrid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                    contentDescription = "Switch layout",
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
                    placeholder = "Search documents...",
                    onClose = {
                        searchQuery = ""
                        searchOpen = false
                    }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Quick Access Formats (5-col grid)
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Quick access",
                            style = t.titleSm,
                            color = c.onSurfaceSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val quickFormats = listOf(
                                DocumentKind.PDF to "PDF",
                                DocumentKind.WORD to "Word",
                                DocumentKind.POWERPOINT to "Slides",
                                DocumentKind.EXCEL to "Sheets",
                                DocumentKind.IMAGE to "Image"
                            )
                            quickFormats.forEach { (kind, label) ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onQuickAccessKind(kind) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = c.surface,
                                    border = BorderStroke(1.dp, c.border)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FormatBadgeBox(kind = kind, boxSize = 36.dp, iconSize = 20.dp)
                                        Text(
                                            text = label,
                                            style = t.labelSm,
                                            color = c.onSurface,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Continue Reading (2-col grid of real recently opened docs)
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Continue reading",
                                style = t.titleSm,
                                color = c.onSurfaceSecondary
                            )
                            Text(
                                text = "Resume",
                                style = t.labelSm,
                                color = c.accent,
                                modifier = Modifier.clickable(enabled = continueReadingItems.isNotEmpty()) {
                                    continueReadingItems.firstOrNull()?.let(onOpenHistory)
                                }
                            )
                        }

                        if (continueReadingItems.isEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onLaunchFilePicker),
                                shape = RoundedCornerShape(8.dp),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "No documents opened yet",
                                        style = t.titleSm,
                                        color = c.onSurface
                                    )
                                    Text(
                                        text = "Tap + Open file or pick a format above to open PDFs, Word, Slides, Excel, or images.",
                                        style = t.bodySm,
                                        color = c.textSecondary
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                continueReadingItems.forEach { rec ->
                                    ContinueReadingCard(
                                        record = rec,
                                        onClick = { onOpenHistory(rec) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (continueReadingItems.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // Recent Documents Section
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent documents",
                                style = t.titleSm,
                                color = c.onSurfaceSecondary
                            )
                            Text(
                                text = "View all",
                                style = t.labelSm,
                                color = c.accent,
                                modifier = Modifier.clickable(onClick = onOpenRecentAll)
                            )
                        }

                        val shownRows = combinedRows.take(6)
                        if (shownRows.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (searchQuery.isNotBlank()) "No matching documents" else "No recent documents found on device",
                                        style = t.titleSm,
                                        color = c.onSurface
                                    )
                                    Text(
                                        text = "Tap + Open file below or browse device storage to open files.",
                                        style = t.bodySm,
                                        color = c.textSecondary
                                    )
                                }
                            }
                        } else if (isGrid) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                shownRows.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        pair.forEach { target ->
                                            val (name, sub, kind) = describeTarget(target)
                                            DocumentGridCard(
                                                name = name,
                                                subtitle = sub,
                                                kind = kind,
                                                onClick = {
                                                    when (target) {
                                                        is HomeDocTarget.FromHistory -> onOpenHistory(target.record)
                                                        is HomeDocTarget.FromDevice -> onOpenDeviceFile(target.item)
                                                    }
                                                },
                                                onMoreClick = { actionTarget = target },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.surface)
                            ) {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                shownRows.forEachIndexed { idx, target ->
                                    val (name, sub, kind) = describeTarget(target)
                                    DocumentListRow(
                                        name = name,
                                        subtitle = sub,
                                        kind = kind,
                                        onClick = {
                                            when (target) {
                                                is HomeDocTarget.FromHistory -> onOpenHistory(target.record)
                                                is HomeDocTarget.FromDevice -> onOpenDeviceFile(target.item)
                                            }
                                        },
                                        onMoreClick = { actionTarget = target }
                                    )
                                    if (idx < shownRows.lastIndex) {
                                        HorizontalDivider(thickness = 1.dp, color = c.border)
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                            }
                        }
                    }
                }

                // Storage & providers Section
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Storage & providers",
                            style = t.titleSm,
                            color = c.onSurfaceSecondary
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = c.surface,
                            border = BorderStroke(1.dp, c.border)
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onOpenFilesTab)
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Smartphone,
                                            contentDescription = null,
                                            tint = c.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Browse device storage",
                                            style = t.bodyMd,
                                            color = c.onSurface
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        tint = c.onSurfaceSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onLaunchImportPicker)
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DriveFileMove,
                                            contentDescription = null,
                                            tint = c.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Import from file providers",
                                            style = t.bodyMd,
                                            color = c.onSurface
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        tint = c.onSurfaceSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Restrained Open File FAB matching Stitch design
        FloatingActionButton(
            onClick = onLaunchFilePicker,
            containerColor = c.accent,
            contentColor = c.onAccent,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .height(48.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("Open file", style = t.labelLg)
            }
        }
    }

    actionTarget?.let { target ->
        val (name, sub, kind) = describeTarget(target)
        DocumentActionsSheet(
            title = name,
            subtitle = sub,
            kind = kind,
            isPinned = (target as? HomeDocTarget.FromHistory)?.record?.pinned,
            canRemoveHistory = target is HomeDocTarget.FromHistory,
            onDismiss = { actionTarget = null },
            onOpen = {
                when (target) {
                    is HomeDocTarget.FromHistory -> onOpenHistory(target.record)
                    is HomeDocTarget.FromDevice -> onOpenDeviceFile(target.item)
                }
            },
            onDetails = { detailsTarget = target },
            onShare = {
                when (target) {
                    is HomeDocTarget.FromHistory -> onShareFile(target.record.localPath?.let { File(it) }, target.record.uriString)
                    is HomeDocTarget.FromDevice -> onShareFile(target.item.filePath?.let { File(it) }, target.item.uri.toString())
                }
            },
            onImportCopy = if (target is HomeDocTarget.FromDevice && !target.item.sourceLabel.endsWith("imported")) {
                { onImportCopy(target.item.uri) }
            } else {
                null
            },
            onTogglePin = (target as? HomeDocTarget.FromHistory)?.let { { onTogglePin(it.record.documentKey) } },
            onRemove = (target as? HomeDocTarget.FromHistory)?.let { { onRemoveHistory(it.record.documentKey) } }
        )
    }

    detailsTarget?.let { target ->
        val (name, sub, _) = describeTarget(target)
        val location = when (target) {
            is HomeDocTarget.FromHistory -> target.record.localPath ?: target.record.uriString
            is HomeDocTarget.FromDevice -> target.item.filePath ?: target.item.uri.toString()
        }
        val extra = when (target) {
            is HomeDocTarget.FromHistory -> "Opened ${target.record.openCount} time(s) · Position ${target.record.lastPageOrSlide}/${target.record.totalPagesOrSlides}"
            is HomeDocTarget.FromDevice -> "Source: ${target.item.sourceLabel}"
        }
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            containerColor = c.surface,
            title = { Text("Document details", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, style = t.titleSm, color = c.onSurface)
                    Text(sub, style = t.bodySm, color = c.textSecondary)
                    Text(extra, style = t.bodySm, color = c.onSurfaceSecondary)
                    Text("Location: $location", style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsTarget = null }) { Text("Close", color = c.accent) }
            }
        )
    }
}

@Composable
private fun ContinueReadingCard(
    record: HistoryRecord,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val (tint, ink) = FormatBadgeColors(record.kind)
    val posLabel = when (record.kind) {
        DocumentKind.POWERPOINT -> "s. ${record.lastPageOrSlide}/${record.totalPagesOrSlides}"
        DocumentKind.PDF, DocumentKind.WORD -> "p. ${record.lastPageOrSlide}/${record.totalPagesOrSlides}"
        DocumentKind.EXCEL -> record.extraSummary.ifBlank { "${record.totalPagesOrSlides} sht" }
        DocumentKind.IMAGE -> record.extraSummary.ifBlank { "IMG" }
        else -> ""
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = c.surface,
        border = BorderStroke(1.dp, c.border)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(tint)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = record.extension.uppercase().ifBlank { record.kind.shortLabel },
                        style = t.labelSm,
                        color = ink
                    )
                }
                if (posLabel.isNotEmpty()) {
                    Text(
                        text = posLabel,
                        style = t.monoSm,
                        color = c.textSecondary,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = record.displayName,
                style = t.titleSm,
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = DeviceFileScanner.formatRelativeDateTime(record.lastOpenedEpochMs),
                style = t.bodySm,
                color = c.textSecondary,
                maxLines = 1
            )
        }
    }
}

private fun describeTarget(target: HomeDocTarget): Triple<String, String, DocumentKind> {
    return when (target) {
        is HomeDocTarget.FromHistory -> {
            val rec = target.record
            val sizeStr = DeviceFileScanner.formatFileSize(rec.sizeBytes)
            val dateStr = DeviceFileScanner.formatRelativeDateTime(rec.lastOpenedEpochMs)
            Triple(rec.displayName, "$sizeStr · $dateStr", rec.kind)
        }
        is HomeDocTarget.FromDevice -> {
            val item = target.item
            val sizeStr = DeviceFileScanner.formatFileSize(item.sizeBytes)
            val dateStr = DeviceFileScanner.formatRelativeDateTime(item.lastModifiedEpochMs)
            Triple(item.displayName, "$sizeStr · $dateStr", item.kind)
        }
    }
}
