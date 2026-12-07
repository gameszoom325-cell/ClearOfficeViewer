package com.clearoffice.viewer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.model.DocumentKind
import com.clearoffice.viewer.data.model.SortOrder
import com.clearoffice.viewer.ui.PrimaryTab
import com.clearoffice.viewer.ui.theme.ClearOffice
import com.clearoffice.viewer.ui.theme.FormatBadgeBox

@Composable
fun StitchBottomNavBar(
    currentTab: PrimaryTab,
    onSelectTab: (PrimaryTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(c.surface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 1.dp, color = c.border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavTabItem(
                label = "Home",
                selected = currentTab == PrimaryTab.HOME,
                selectedIcon = Icons.Filled.Home,
                unselectedIcon = Icons.Outlined.Home,
                onClick = { onSelectTab(PrimaryTab.HOME) },
                modifier = Modifier.weight(1f)
            )
            NavTabItem(
                label = "Files",
                selected = currentTab == PrimaryTab.FILES,
                selectedIcon = Icons.Outlined.Folder,
                unselectedIcon = Icons.Outlined.Folder,
                onClick = { onSelectTab(PrimaryTab.FILES) },
                modifier = Modifier.weight(1f)
            )
            NavTabItem(
                label = "History",
                selected = currentTab == PrimaryTab.HISTORY,
                selectedIcon = Icons.Filled.History,
                unselectedIcon = Icons.Outlined.History,
                onClick = { onSelectTab(PrimaryTab.HISTORY) },
                modifier = Modifier.weight(1f)
            )
            NavTabItem(
                label = "Settings",
                selected = currentTab == PrimaryTab.SETTINGS,
                selectedIcon = Icons.Filled.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                onClick = { onSelectTab(PrimaryTab.SETTINGS) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun NavTabItem(
    label: String,
    selected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    val tint = if (selected) c.accent else c.onSurfaceSecondary
    Column(
        modifier = modifier
            .height(64.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (selected) selectedIcon else unselectedIcon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = t.labelSm,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
fun StitchFilterChipsBar(
    chips: List<Pair<DocumentKind?, String>>,
    selectedKind: DocumentKind?,
    onSelectKind: (DocumentKind?) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Column(modifier = Modifier.fillMaxWidth().background(c.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            chips.forEach { (kind, label) ->
                val isSelected = kind == selectedKind
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) c.accentContainer else c.surface)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) c.accent else c.border,
                            shape = RoundedCornerShape(999.dp)
                        )
                        .clickable { onSelectKind(kind) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        style = t.labelSm,
                        color = if (isSelected) c.onAccentContainer else c.onSurfaceSecondary
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = c.border)
    }
}

@Composable
fun InlineSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onClose: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Surface(
        color = c.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surfaceSecondary)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = c.onSurfaceSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    val focusRequester = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focusRequester.requestFocus() }
                    if (query.isEmpty()) {
                        Text(placeholder, style = t.bodyMd, color = c.textSecondary)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = t.bodyMd.copy(color = c.onSurface),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close search",
                        tint = c.onSurfaceSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = c.border)
        }
    }
}

@Composable
fun DocumentListRow(
    name: String,
    subtitle: String,
    kind: DocumentKind,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FormatBadgeBox(kind = kind, boxSize = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = name,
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
        IconButton(onClick = onMoreClick, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "Actions for $name",
                tint = c.onSurfaceSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun DocumentGridCard(
    name: String,
    subtitle: String,
    kind: DocumentKind,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                FormatBadgeBox(kind = kind, boxSize = 36.dp, iconSize = 18.dp)
                IconButton(onClick = onMoreClick, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "More",
                        tint = c.onSurfaceSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = name,
                style = t.titleSm,
                color = c.onSurface,
                maxLines = 2,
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentActionsSheet(
    title: String,
    subtitle: String,
    kind: DocumentKind,
    isPinned: Boolean? = null,
    canRemoveHistory: Boolean = false,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDetails: () -> Unit,
    onShare: () -> Unit,
    onImportCopy: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        contentColor = c.onSurface
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FormatBadgeBox(kind = kind, boxSize = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = t.titleMd, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = t.bodySm, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(thickness = 1.dp, color = c.border)
            SheetActionRow(Icons.Outlined.FolderOpen, "Open document", c.onSurface) {
                onDismiss()
                onOpen()
            }
            SheetActionRow(Icons.Outlined.Info, "Document details", c.onSurface) {
                onDismiss()
                onDetails()
            }
            SheetActionRow(Icons.Outlined.Share, "Share", c.onSurface) {
                onDismiss()
                onShare()
            }
            if (onImportCopy != null) {
                SheetActionRow(Icons.Outlined.DriveFileMove, "Save offline copy to Imported files", c.onSurface) {
                    onDismiss()
                    onImportCopy()
                }
            }
            if (onTogglePin != null && isPinned != null) {
                SheetActionRow(
                    Icons.Outlined.PushPin,
                    if (isPinned) "Unpin from Continue reading" else "Pin to Continue reading",
                    c.onSurface
                ) {
                    onDismiss()
                    onTogglePin()
                }
            }
            if (canRemoveHistory && onRemove != null) {
                SheetActionRow(Icons.Outlined.DeleteOutline, "Remove from history", c.error) {
                    onDismiss()
                    onRemove()
                }
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    val t = ClearOffice.type
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = t.bodyMd, color = tint)
    }
}

@Composable
fun SortOrderDialog(
    current: SortOrder,
    onSelect: (SortOrder) -> Unit,
    onDismiss: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("Sort documents", style = t.headlineMd, color = c.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SortOrder.entries.forEach { order ->
                    val selected = order == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) c.accentContainer else c.surface)
                            .clickable {
                                onSelect(order)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (order) {
                                SortOrder.LAST_OPENED -> "Last opened / modified"
                                SortOrder.NAME_ASC -> "Name (A–Z)"
                                SortOrder.SIZE_DESC -> "File size (largest first)"
                                SortOrder.TYPE -> "Document type"
                            },
                            style = t.bodyMd,
                            color = if (selected) c.onAccentContainer else c.onSurface
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = c.accent)
            }
        }
    )
}
