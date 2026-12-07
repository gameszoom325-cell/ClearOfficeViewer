package com.clearoffice.viewer.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.BuildConfig
import com.clearoffice.viewer.data.model.AppSettings
import com.clearoffice.viewer.data.model.DefaultZoomMode
import com.clearoffice.viewer.data.model.PdfLayoutMode
import com.clearoffice.viewer.data.model.SaveBehaviorMode
import com.clearoffice.viewer.data.model.ScreenOrientationMode
import com.clearoffice.viewer.data.model.ThemeMode
import com.clearoffice.viewer.ui.theme.ClearOffice

private enum class SettingsDialogKind {
    ZOOM, PDF_LAYOUT, ORIENTATION, SAVE_BEHAVIOR, KEYBOARD, DEVELOPER, PRIVACY, LICENSES
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var activeDialog by remember { mutableStateOf<SettingsDialogKind?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Settings", style = t.headlineMd, color = c.onSurface)
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Appearance
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appearance", style = t.titleSm, color = c.accent, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Theme", style = t.bodyMd, color = c.onSurface)
                                Text("Matches desktop identity", style = t.bodySm, color = c.textSecondary)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ThemeOptionChip(
                                    label = "Light",
                                    icon = Icons.Outlined.LightMode,
                                    selected = settings.themeMode == ThemeMode.LIGHT,
                                    onClick = { onUpdateSettings { it.copy(themeMode = ThemeMode.LIGHT) } },
                                    modifier = Modifier.weight(1f)
                                )
                                ThemeOptionChip(
                                    label = "Dark",
                                    icon = Icons.Outlined.DarkMode,
                                    selected = settings.themeMode == ThemeMode.DARK,
                                    onClick = { onUpdateSettings { it.copy(themeMode = ThemeMode.DARK) } },
                                    modifier = Modifier.weight(1f)
                                )
                                ThemeOptionChip(
                                    label = "System",
                                    icon = Icons.Outlined.Contrast,
                                    selected = settings.themeMode == ThemeMode.SYSTEM,
                                    onClick = { onUpdateSettings { it.copy(themeMode = ThemeMode.SYSTEM) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }

            // Reading
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reading", style = t.titleSm, color = c.accent, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsNavRow("Default zoom", settings.defaultZoomMode.label) {
                            activeDialog = SettingsDialogKind.ZOOM
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsNavRow("Default PDF layout", settings.defaultPdfLayout.label) {
                            activeDialog = SettingsDialogKind.PDF_LAYOUT
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsSwitchRow(
                            title = "Remember last page",
                            subtitle = "Reopen documents at last viewed position",
                            checked = settings.rememberLastPage,
                            onToggle = { onUpdateSettings { it.copy(rememberLastPage = !it.rememberLastPage) } }
                        )
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsNavRow("Screen orientation", settings.screenOrientation.label) {
                            activeDialog = SettingsDialogKind.ORIENTATION
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }

            // Documents
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Documents", style = t.titleSm, color = c.accent, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsNavRow("Default save behavior", settings.saveBehavior.label) {
                            activeDialog = SettingsDialogKind.SAVE_BEHAVIOR
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsSwitchRow(
                            title = "Track recent documents",
                            subtitle = "Save opened files in offline SQLite history",
                            checked = settings.trackRecentDocuments,
                            onToggle = { onUpdateSettings { it.copy(trackRecentDocuments = !it.trackRecentDocuments) } }
                        )
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsNavRow("Accessibility & hardware keyboard", "Desktop shortcut parity enabled") {
                            activeDialog = SettingsDialogKind.KEYBOARD
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }

            // About
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("About", style = t.titleSm, color = c.accent, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("App version", style = t.bodyMd, color = c.onSurface)
                            Text(
                                "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = t.monoSm,
                                color = c.textSecondary
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsSimpleActionRow("Developer information") {
                            activeDialog = SettingsDialogKind.DEVELOPER
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsSimpleActionRow("Privacy policy") {
                            activeDialog = SettingsDialogKind.PRIVACY
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                        SettingsSimpleActionRow("Open-source licenses") {
                            activeDialog = SettingsDialogKind.LICENSES
                        }
                        HorizontalDivider(thickness = 1.dp, color = c.border)
                    }
                }
            }
        }
    }

    activeDialog?.let { kind ->
        when (kind) {
            SettingsDialogKind.ZOOM -> RadioSelectionDialog(
                title = "Default zoom",
                options = DefaultZoomMode.entries.map { it to it.label },
                selected = settings.defaultZoomMode,
                onSelect = { z -> onUpdateSettings { it.copy(defaultZoomMode = z) } },
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.PDF_LAYOUT -> RadioSelectionDialog(
                title = "Default PDF layout",
                options = PdfLayoutMode.entries.map { it to it.label },
                selected = settings.defaultPdfLayout,
                onSelect = { l -> onUpdateSettings { it.copy(defaultPdfLayout = l) } },
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.ORIENTATION -> RadioSelectionDialog(
                title = "Screen orientation",
                options = ScreenOrientationMode.entries.map { it to it.label },
                selected = settings.screenOrientation,
                onSelect = { o -> onUpdateSettings { it.copy(screenOrientation = o) } },
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.SAVE_BEHAVIOR -> RadioSelectionDialog(
                title = "Default save behavior",
                options = SaveBehaviorMode.entries.map { it to it.label },
                selected = settings.saveBehavior,
                onSelect = { s -> onUpdateSettings { it.copy(saveBehavior = s) } },
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.KEYBOARD -> InfoModalDialog(
                title = "Accessibility & keyboard",
                body = "Hardware keyboard shortcuts supported in document viewers:\n• Left / Right arrows: Previous / Next page or slide\n• Ctrl+F: Open document search\n• Ctrl+S: Save annotated or edited PDF\n• Esc: Exit search, annotation, or text edit mode",
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.DEVELOPER -> InfoModalDialog(
                title = "Developer information",
                body = "ClearOfficeViewer Android v${BuildConfig.VERSION_NAME}\nRepository: github.com/gameszoom325-cell/ClearOfficeViewer\nOffline unified viewer for PDF, DOC/DOCX, PPT/PPTX, XLS/XLSX/CSV, and images.",
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.PRIVACY -> InfoModalDialog(
                title = "Privacy policy",
                body = "ClearOfficeViewer processes all documents 100% locally on your phone. Document contents, PDF edits, and reading history stored in the local SQLite database never leave your device.",
                onDismiss = { activeDialog = null }
            )
            SettingsDialogKind.LICENSES -> InfoModalDialog(
                title = "Open-source licenses",
                body = "• AndroidX & Jetpack Compose (Apache 2.0)\n• PdfBox-Android by Tom Roush (Apache 2.0)\n• Apache POI 5.2.5 (Apache 2.0)\n• Material Icons & Symbols (Apache 2.0)",
                onDismiss = { activeDialog = null }
            )
        }
    }
}

@Composable
private fun ThemeOptionChip(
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
            .padding(vertical = 8.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) c.onAccentContainer else c.onSurfaceSecondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = t.labelSm,
            color = if (selected) c.onAccentContainer else c.onSurfaceSecondary
        )
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    value: String,
    onClick: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = t.bodyMd, color = c.onSurface)
            Text(value, style = t.bodySm, color = c.textSecondary)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSimpleActionRow(
    title: String,
    onClick: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = t.bodyMd, color = c.onSurface)
        Icon(Icons.Outlined.ChevronRight, null, tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = t.bodyMd, color = c.onSurface)
            Text(subtitle, style = t.bodySm, color = c.textSecondary)
        }
        // Stitch exact 44x24dp pill switch
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(if (checked) c.accent else c.border)
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(c.surface)
            )
        }
    }
}

@Composable
private fun <T> RadioSelectionDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, style = t.headlineMd, color = c.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (value, label) ->
                    val active = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) c.accentContainer else c.surface)
                            .clickable {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, style = t.bodyMd, color = if (active) c.onAccentContainer else c.onSurface)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = c.accent) }
        }
    )
}

@Composable
private fun InfoModalDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, style = t.headlineMd, color = c.onSurface) },
        text = { Text(body, style = t.bodyMd, color = c.onSurfaceSecondary) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = c.accent) }
        }
    )
}
