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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Smartphone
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
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.SortOrder
import com.clearoffice.viewer.data.model.StorageLocationSummary
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.ui.ClearOfficeViewModel
import com.clearoffice.viewer.ui.components.DocumentActionsSheet
import com.clearoffice.viewer.ui.components.DocumentListRow
import com.clearoffice.viewer.ui.components.InlineSearchBar
import com.clearoffice.viewer.ui.components.SortOrderDialog
import com.clearoffice.viewer.ui.components.StitchFilterChipsBar
import com.clearoffice.viewer.ui.theme.ClearOffice
import java.io.File

@Composable
fun FileBrowserScreen(
    storageLocations: List<StorageLocationSummary>,
    currentDirPath: String?,
    folderFiles: List<DeviceFileItem>,
    deviceDocuments: List<DeviceFileItem>,
    hasAllFilesAccess: Boolean,
    onRequestStoragePermission: () -> Unit,
    onSelectLocation: (String?) -> Unit,
    onNavigateUp: () -> Unit,
    onImportPicker: () -> Unit,
    onOpenFile: (DeviceFileItem) -> Unit,
    onImportCopy: (android.net.Uri) -> Unit,
    onShareFile: (File?, String) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var selectedFilter by remember { mutableStateOf<DocumentKind?>(null) }
    var sortOrder by remember { mutableStateOf(SortOrder.NAME_ASC) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showSortDialog by remember { mutableStateOf(false) }
    var actionFile by remember { mutableStateOf<DeviceFileItem?>(null) }
    var detailsFile by remember { mutableStateOf<DeviceFileItem?>(null) }

    val chips = listOf(
        null to "All",
        DocumentKind.PDF to "PDF",
        DocumentKind.WORD to "DOCX",
        DocumentKind.POWERPOINT to "PPTX",
        DocumentKind.EXCEL to "XLSX",
        DocumentKind.XML to "XML",
        DocumentKind.IMAGE to "Images"
    )

    val displayedFiles = remember(folderFiles, deviceDocuments, currentDirPath, selectedFilter, sortOrder, searchQuery) {
        val base = if (currentDirPath != null) {
            folderFiles
        } else if (folderFiles.isNotEmpty()) {
            folderFiles
        } else {
            deviceDocuments
        }
        val filtered = base.filter { item ->
            val matchesKind = item.isDirectory || selectedFilter == null || item.kind == selectedFilter
            val matchesSearch = searchQuery.isBlank() || item.displayName.contains(searchQuery.trim(), ignoreCase = true)
            matchesKind && matchesSearch
        }
        ClearOfficeViewModel.sortDeviceFiles(filtered, sortOrder)
    }

    val currentSectionTitle = remember(currentDirPath) {
        if (currentDirPath == null) {
            "Device documents"
        } else {
            val f = File(currentDirPath)
            val parent = f.parentFile?.name
            if (parent != null && parent != "0") "$parent / ${f.name}" else f.name
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top App Bar matching Stitch `file_browser`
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (currentDirPath != null) {
                            IconButton(onClick = onNavigateUp, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Up folder", tint = c.onSurface, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        Text("Files", style = t.headlineMd, color = c.onSurface)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Search, "Search files", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { showSortDialog = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, "Sort files", tint = c.onSurfaceSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onImportPicker, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.CreateNewFolder, "Import file", tint = c.accent, modifier = Modifier.size(22.dp))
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
                placeholder = "Search files in device storage...",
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
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            if (!hasAllFilesAccess) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = c.accentContainer,
                        border = BorderStroke(1.dp, c.accent)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Storage access", style = t.titleSm, color = c.onAccentContainer)
                                Text(
                                    "Allow device storage access to browse all folders directly, or use Import.",
                                    style = t.bodySm,
                                    color = c.onAccentContainer
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = onRequestStoragePermission) {
                                Text("Allow", color = c.accent)
                            }
                        }
                    }
                }
            }

            // Storage Locations section when at browser root
            if (currentDirPath == null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Locations",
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
                            storageLocations.forEachIndexed { idx, loc ->
                                val icon = when (loc.iconName) {
                                    "smartphone" -> Icons.Outlined.Smartphone
                                    "download" -> Icons.Outlined.Download
                                    "drive_file_move" -> Icons.Outlined.DriveFileMove
                                    else -> Icons.Outlined.Folder
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (loc.directoryPath != null) {
                                                onSelectLocation(loc.directoryPath)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp))
                                        Column {
                                            Text(loc.title, style = t.titleSm, color = c.onSurface)
                                            Text(loc.subtitle, style = t.bodySm, color = c.textSecondary)
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        tint = c.onSurfaceSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (idx < storageLocations.lastIndex) {
                                    HorizontalDivider(thickness = 1.dp, color = c.border)
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = c.border)
                        }
                    }
                }
            }

            // Directory / Document Listing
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
                            text = currentSectionTitle,
                            style = t.titleSm,
                            color = c.onSurfaceSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = sortOrder.label,
                            style = t.bodySm,
                            color = c.onSurfaceSecondary
                        )
                    }

                    if (displayedFiles.isEmpty()) {
                        Surface(
                            color = c.surface,
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, c.border)
                        ) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                Text("No supported documents in this folder", style = t.titleSm, color = c.onSurface)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Supported formats: PDF, DOC, DOCX, PPT, PPTX, XLS, XLSX, CSV, PNG, JPG, WEBP, BMP, GIF.",
                                    style = t.bodySm,
                                    color = c.textSecondary
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(c.surface)
                        ) {
                            HorizontalDivider(thickness = 1.dp, color = c.border)
                            displayedFiles.forEachIndexed { idx, fileItem ->
                                if (fileItem.isDirectory) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenFile(fileItem) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.accentContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Folder,
                                                contentDescription = "Folder",
                                                tint = c.accent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fileItem.displayName, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "Folder · ${DeviceFileScanner.formatDateOnly(fileItem.lastModifiedEpochMs)}",
                                                style = t.bodySm,
                                                color = c.textSecondary
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Outlined.ChevronRight,
                                            contentDescription = null,
                                            tint = c.onSurfaceSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                } else {
                                    val sub = "${DeviceFileScanner.formatFileSize(fileItem.sizeBytes)} · ${DeviceFileScanner.formatDateOnly(fileItem.lastModifiedEpochMs)}"
                                    DocumentListRow(
                                        name = fileItem.displayName,
                                        subtitle = sub,
                                        kind = fileItem.kind,
                                        onClick = { onOpenFile(fileItem) },
                                        onMoreClick = { actionFile = fileItem }
                                    )
                                }
                                if (idx < displayedFiles.lastIndex) {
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

    if (showSortDialog) {
        SortOrderDialog(
            current = sortOrder,
            onSelect = { sortOrder = it },
            onDismiss = { showSortDialog = false }
        )
    }

    actionFile?.let { fileItem ->
        val sub = "${DeviceFileScanner.formatFileSize(fileItem.sizeBytes)} · ${DeviceFileScanner.formatDateOnly(fileItem.lastModifiedEpochMs)}"
        DocumentActionsSheet(
            title = fileItem.displayName,
            subtitle = sub,
            kind = fileItem.kind,
            onDismiss = { actionFile = null },
            onOpen = { onOpenFile(fileItem) },
            onDetails = { detailsFile = fileItem },
            onShare = { onShareFile(fileItem.filePath?.let { File(it) }, fileItem.uri.toString()) },
            onImportCopy = { onImportCopy(fileItem.uri) }
        )
    }

    detailsFile?.let { fileItem ->
        AlertDialog(
            onDismissRequest = { detailsFile = null },
            containerColor = c.surface,
            title = { Text("File details", style = t.headlineMd, color = c.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(fileItem.displayName, style = t.titleSm, color = c.onSurface)
                    Text("Size: ${DeviceFileScanner.formatFileSize(fileItem.sizeBytes)}", style = t.bodySm, color = c.textSecondary)
                    Text("Path: ${fileItem.filePath ?: fileItem.uri}", style = t.bodySm, color = c.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsFile = null }) { Text("Close", color = c.accent) }
            }
        )
    }
}
