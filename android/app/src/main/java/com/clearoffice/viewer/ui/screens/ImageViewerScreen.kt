package com.clearoffice.viewer.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.model.DeviceFileItem
import com.clearoffice.viewer.data.storage.DeviceFileScanner
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.office.ImageEngine
import com.clearoffice.viewer.engine.office.LoadedImageModel
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ImageViewerScreen(
    doc: OpenedDocumentInfo,
    siblingImages: List<DeviceFileItem>,
    onOpenSiblingImage: (DeviceFileItem) -> Unit,
    onProgressChanged: (summary: String) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val t = ClearOffice.type

    // Match Stitch `image_viewer` dark theater palette
    val bgDark = Color(0xFF202124)
    val surfaceDark = Color(0xFF292A2D)
    val surfaceSecDark = Color(0xFF252629)
    val borderDark = Color(0xFF3C4043)
    val onSurfaceDark = Color(0xFFE8EAED)
    val secondaryDark = Color(0xFF9AA0A6)
    val accentDark = Color(0xFF7BAAF7)
    val accentContainerDark = Color(0xFF002E69)

    var loadedImage by remember(doc.documentKey) { mutableStateOf<LoadedImageModel?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(1.0f) }
    var panOffset by remember(doc.documentKey) { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember(doc.documentKey) { mutableFloatStateOf(0f) }
    var fitMode by remember(doc.documentKey) { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val currentIndex = remember(siblingImages, doc.displayName, doc.documentKey) {
        val idx = siblingImages.indexOfFirst {
            it.id == doc.documentKey || it.uri.toString() == doc.uri.toString() || it.displayName == doc.displayName
        }
        if (idx >= 0) idx else 0
    }

    LaunchedEffect(doc.localFile.absolutePath) {
        loadError = null
        val loaded = withContext(Dispatchers.IO) { ImageEngine.load(doc.localFile) }
        if (loaded != null) {
            loadedImage = loaded
            onProgressChanged("${loaded.widthPx} × ${loaded.heightPx} px")
        } else {
            loadError = "Unable to decode image ${doc.displayName}."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        if (!fullscreen) {
            Surface(color = surfaceDark, modifier = Modifier.fillMaxWidth()) {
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
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = onSurfaceDark, modifier = Modifier.size(22.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.displayName, style = t.titleSm, color = onSurfaceDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = loadedImage?.let {
                                    "${it.widthPx} × ${it.heightPx} px · ${DeviceFileScanner.formatFileSize(it.sizeBytes)}"
                                } ?: DeviceFileScanner.formatFileSize(doc.sizeBytes)
                                Text(sub, style = t.monoSm, color = secondaryDark, maxLines = 1)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { showInfoDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Info, "Image info", tint = secondaryDark, modifier = Modifier.size(20.dp))
                            }
                            Box {
                                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Outlined.MoreVert, "More", tint = secondaryDark, modifier = Modifier.size(20.dp))
                                }
                                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Full-screen view") },
                                        onClick = {
                                            menuExpanded = false
                                            fullscreen = true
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
                    HorizontalDivider(thickness = 1.dp, color = borderDark)
                }
            }
        }

        // Full-Width Image Preview Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(if (fullscreen) 0.dp else 8.dp)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (zoomScale > 1.1f) {
                                zoomScale = 1.0f
                                panOffset = Offset.Zero
                                fitMode = true
                            } else {
                                zoomScale = 2.0f
                                fitMode = false
                            }
                        },
                        onTap = {
                            if (fullscreen) fullscreen = false
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (zoomScale * zoom).coerceIn(0.5f, 5.0f)
                        zoomScale = nextScale
                        fitMode = nextScale <= 1.02f
                        if (nextScale > 1.02f) {
                            panOffset += pan
                        } else {
                            panOffset = Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                loadError != null -> Text(loadError.orEmpty(), style = t.bodyMd, color = ClearOffice.colors.error)
                loadedImage == null -> CircularProgressIndicator(color = accentDark)
                else -> {
                    val img = loadedImage!!
                    Image(
                        bitmap = img.bitmap.asImageBitmap(),
                        contentDescription = doc.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .border(1.dp, borderDark, RoundedCornerShape(4.dp))
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale,
                                translationX = panOffset.x,
                                translationY = panOffset.y,
                                rotationZ = rotationDeg
                            )
                    )
                }
            }
        }

        if (!fullscreen) {
            Surface(color = surfaceDark, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(thickness = 1.dp, color = borderDark)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val totalImgs = siblingImages.size.coerceAtLeast(1)
                        val displayIdx = (currentIndex + 1).coerceIn(1, totalImgs)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    if (currentIndex > 0) onOpenSiblingImage(siblingImages[currentIndex - 1])
                                },
                                enabled = currentIndex > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Outlined.ChevronLeft, "Previous image", tint = onSurfaceDark, modifier = Modifier.size(20.dp))
                            }
                            Text("$displayIdx / $totalImgs", style = t.monoSm, color = secondaryDark)
                            IconButton(
                                onClick = {
                                    if (currentIndex + 1 < siblingImages.size) onOpenSiblingImage(siblingImages[currentIndex + 1])
                                },
                                enabled = currentIndex + 1 < siblingImages.size,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Outlined.ChevronRight, "Next image", tint = onSurfaceDark, modifier = Modifier.size(20.dp))
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = { rotationDeg = (rotationDeg + 90f) % 360f },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.RotateRight, "Rotate 90 degrees", tint = onSurfaceDark, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = {
                                    zoomScale = 1.0f
                                    panOffset = Offset.Zero
                                    fitMode = true
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (fitMode) accentContainerDark else surfaceSecDark)
                            ) {
                                Icon(
                                    Icons.Outlined.FitScreen,
                                    "Fit to screen",
                                    tint = if (fitMode) accentDark else secondaryDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = "${(zoomScale * 100).roundToInt()}%",
                                style = t.monoSm,
                                color = onSurfaceDark,
                                modifier = Modifier.clickable { fullscreen = true }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        val img = loadedImage
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = surfaceDark,
            title = { Text("Image information", style = t.headlineMd, color = onSurfaceDark) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(doc.displayName, style = t.titleSm, color = onSurfaceDark)
                    if (img != null) {
                        Text("Dimensions: ${img.widthPx} × ${img.heightPx} px", style = t.bodySm, color = secondaryDark)
                        Text("Format: ${img.mimeLabel} (${DeviceFileScanner.formatFileSize(img.sizeBytes)})", style = t.bodySm, color = secondaryDark)
                        if (img.cameraInfo != null) {
                            Text("Device: ${img.cameraInfo}", style = t.bodySm, color = secondaryDark)
                        }
                    }
                    Text("Location: ${doc.localFile.absolutePath}", style = t.bodySm, color = secondaryDark)
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = accentDark) } }
        )
    }
}
