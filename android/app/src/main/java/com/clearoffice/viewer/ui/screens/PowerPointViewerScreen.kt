package com.clearoffice.viewer.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PresentToAll
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearoffice.viewer.data.storage.OpenedDocumentInfo
import com.clearoffice.viewer.engine.office.PowerPointEngine
import com.clearoffice.viewer.engine.office.PresentationModel
import com.clearoffice.viewer.engine.office.SlidePageModel
import com.clearoffice.viewer.ui.theme.ClearOffice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerPointViewerScreen(
    doc: OpenedDocumentInfo,
    initialSlide: Int,
    onProgressChanged: (slide: Int, totalSlides: Int) -> Unit,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    var model by remember(doc.documentKey) { mutableStateOf<PresentationModel?>(null) }
    var loadError by remember(doc.documentKey) { mutableStateOf<String?>(null) }
    var currentSlide by remember(doc.documentKey) { mutableIntStateOf(initialSlide.coerceAtLeast(1)) }
    var zoomScale by remember(doc.documentKey) { mutableFloatStateOf(1.0f) }
    var isPresenting by remember { mutableStateOf(false) }
    var showSlidesDrawer by remember { mutableStateOf(false) }
    var showNotesDialog by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(doc.localFile.absolutePath) {
        loadError = null
        val res = withContext(Dispatchers.IO) {
            runCatching { PowerPointEngine.load(doc.localFile, doc.displayName) }
        }
        res.onSuccess { m ->
            model = m
            currentSlide = currentSlide.coerceIn(1, m.slideCount)
            onProgressChanged(currentSlide, m.slideCount)
        }.onFailure { err ->
            loadError = err.message ?: "Unable to parse presentation."
        }
    }

    LaunchedEffect(currentSlide, model?.slideCount) {
        val m = model ?: return@LaunchedEffect
        onProgressChanged(currentSlide, m.slideCount)
    }

    if (isPresenting && model != null) {
        val m = model!!
        val slide = m.slides.getOrElse(currentSlide - 1) { m.slides.first() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF111214))
                .pointerInput(currentSlide, m.slideCount) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                        onDragEnd = {
                            if (totalDrag < -70f && currentSlide < m.slideCount) currentSlide++
                            else if (totalDrag > 70f && currentSlide > 1) currentSlide--
                            totalDrag = 0f
                        }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                SlideCanvasCard(
                    slide = slide,
                    totalSlides = m.slideCount,
                    fileName = doc.displayName,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(color = Color(0xAA000000), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "$currentSlide / ${m.slideCount}",
                        style = t.monoSm,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                IconButton(
                    onClick = { isPresenting = false },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xAA000000))
                ) {
                    Icon(Icons.Outlined.Close, "Exit presentation", tint = Color.White)
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                IconButton(
                    onClick = { if (currentSlide > 1) currentSlide-- },
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xAA292A2D))
                ) {
                    Icon(Icons.Outlined.ChevronLeft, "Previous", tint = Color.White)
                }
                IconButton(
                    onClick = { if (currentSlide < m.slideCount) currentSlide++ },
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xAA292A2D))
                ) {
                    Icon(Icons.Outlined.ChevronRight, "Next", tint = Color.White)
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // Top Toolbar matching `powerpoint_viewer`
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
                            Text(
                                "Slide $currentSlide of ${model?.slideCount ?: 1}",
                                style = t.monoSm,
                                color = c.pptInk,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.accent)
                                .clickable(enabled = model != null) { isPresenting = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Outlined.PresentToAll, null, tint = c.onAccent, modifier = Modifier.size(18.dp))
                                Text("Present", style = t.labelSm, color = c.onAccent)
                            }
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.MoreVert, "More", tint = c.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Speaker notes") },
                                    onClick = {
                                        menuExpanded = false
                                        showNotesDialog = true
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

        // Main Slide Viewing Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                loadError != null -> {
                    Column(modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                        Text("Could not open presentation", style = t.headlineMd, color = c.error)
                        Spacer(Modifier.height(6.dp))
                        Text(loadError.orEmpty(), style = t.bodyMd, color = c.onSurfaceSecondary)
                    }
                }
                model == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = c.accent)
                }
                else -> {
                    val m = model!!
                    val activeSlide = m.slides.getOrElse(currentSlide - 1) { m.slides.first() }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .pointerInput(Unit) {
                                    detectTransformGestures { _, _, zoom, _ ->
                                        if (zoom != 1f) zoomScale = (zoomScale * zoom).coerceIn(1.0f, 2.5f)
                                    }
                                }
                                .pointerInput(currentSlide, m.slideCount) {
                                    var drag = 0f
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, d -> drag += d },
                                        onDragEnd = {
                                            if (drag < -70f && currentSlide < m.slideCount) currentSlide++
                                            else if (drag > 70f && currentSlide > 1) currentSlide--
                                            drag = 0f
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SlideCanvasCard(
                                slide = activeSlide,
                                totalSlides = m.slideCount,
                                fileName = doc.displayName,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .graphicsLayer(scaleX = zoomScale, scaleY = zoomScale)
                            )
                        }

                        // Slide Thumbnail Drawer Strip matching Stitch `powerpoint_viewer`
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Slides", style = t.titleSm, color = c.onSurfaceSecondary)
                                Text("${m.slideCount} total", style = t.monoSm, color = c.onSurfaceSecondary)
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 4.dp)
                            ) {
                                itemsIndexed(m.slides) { idx, item ->
                                    val active = (idx + 1) == currentSlide
                                    Surface(
                                        modifier = Modifier
                                            .width(96.dp)
                                            .aspectRatio(16f / 9f)
                                            .clickable { currentSlide = idx + 1 },
                                        shape = RoundedCornerShape(4.dp),
                                        color = c.surface,
                                        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) c.accent else c.border)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(6.dp),
                                            verticalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "${idx + 1}",
                                                style = t.monoSm,
                                                color = if (active) c.accent else c.textSecondary
                                            )
                                            Text(
                                                item.title,
                                                style = t.labelSm,
                                                color = c.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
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

        // Bottom Slide Navigation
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
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = model != null) { showSlidesDrawer = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.ViewCarousel, null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                        Text("Slides", style = t.labelSm, color = c.onSurface)
                    }

                    val total = model?.slideCount ?: 1
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { if (currentSlide > 1) currentSlide-- },
                            enabled = currentSlide > 1,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ChevronLeft, "Previous slide", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surfaceSecondary)
                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("$currentSlide / $total", style = t.monoSm, color = c.onSurface)
                        }
                        IconButton(
                            onClick = { if (currentSlide < total) currentSlide++ },
                            enabled = currentSlide < total,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Outlined.ChevronRight, "Next slide", tint = c.onSurface, modifier = Modifier.size(20.dp))
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                zoomScale = when {
                                    zoomScale < 1.15f -> 1.35f
                                    zoomScale < 1.55f -> 1.75f
                                    else -> 1.0f
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (zoomScale <= 1.02f) "Fit" else "${(zoomScale * 100).roundToInt()}%",
                            style = t.monoSm,
                            color = c.onSurfaceSecondary
                        )
                    }
                }
            }
        }
    }

    if (showSlidesDrawer && model != null) {
        val m = model!!
        ModalBottomSheet(onDismissRequest = { showSlidesDrawer = false }, containerColor = c.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("All slides (${m.slideCount})", style = t.headlineMd, color = c.onSurface)
                m.slides.forEachIndexed { idx, slide ->
                    val active = idx + 1 == currentSlide
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                currentSlide = idx + 1
                                showSlidesDrawer = false
                            },
                        shape = RoundedCornerShape(8.dp),
                        color = if (active) c.accentContainer else c.surfaceSecondary,
                        border = BorderStroke(1.dp, if (active) c.accent else c.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("${idx + 1}", style = t.monoSm, color = if (active) c.accent else c.textSecondary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(slide.title, style = t.titleSm, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (slide.bodyParagraphs.isNotEmpty()) {
                                    Text(
                                        slide.bodyParagraphs.first(),
                                        style = t.bodySm,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showNotesDialog) {
        val notes = model?.slides?.getOrNull(currentSlide - 1)?.notes.orEmpty()
        AlertDialog(
            onDismissRequest = { showNotesDialog = false },
            containerColor = c.surface,
            title = { Text("Slide $currentSlide speaker notes", style = t.headlineMd, color = c.onSurface) },
            text = {
                Text(
                    notes.ifBlank { "No speaker notes attached to slide $currentSlide." },
                    style = t.bodyMd,
                    color = c.onSurfaceSecondary
                )
            },
            confirmButton = { TextButton(onClick = { showNotesDialog = false }) { Text("Close", color = c.accent) } }
        )
    }
}

@Composable
private fun SlideCanvasCard(
    slide: SlidePageModel,
    totalSlides: Int,
    fileName: String,
    modifier: Modifier = Modifier
) {
    val c = ClearOffice.colors
    val t = ClearOffice.type

    Surface(
        modifier = modifier,
        color = c.surface,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, c.border),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(slide.headerLabel.uppercase(), style = t.labelSm, color = c.pptInk)
                Text(String.format("%02d", slide.slideNumber), style = t.monoSm, color = c.textSecondary)
            }
            HorizontalDivider(thickness = 1.dp, color = c.border)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(2f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(slide.title, style = t.headlineMd, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        slide.bodyParagraphs.take(5).forEach { para ->
                            Text(para, style = t.bodySm, color = c.onSurfaceSecondary)
                        }
                    }

                    if (slide.calloutValue != null) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = c.surfaceSecondary,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, c.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(slide.calloutValue, style = t.headlineLg, color = c.accent, maxLines = 1)
                                if (slide.calloutCaption != null) {
                                    Text(slide.calloutCaption, style = t.labelSm, color = c.textSecondary, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                slide.images.firstOrNull()?.let { imgBytes ->
                    val bmp = remember(slide.slideNumber, imgBytes.size) {
                        BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size)
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Slide visual",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = c.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(fileName, style = t.bodySm, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("${slide.slideNumber} / $totalSlides", style = t.monoSm, color = c.textSecondary)
            }
        }
    }
}
