package com.bitnib.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.ai.AiChatViewModel
import com.bitnib.studio.engine.NativeEngine
import java.nio.IntBuffer

const val DOCKED_TAB_PALETTE = 0
const val DOCKED_TAB_LAYERS = 1
const val DOCKED_TAB_PREVIEW = 2
const val DOCKED_TAB_AI = 3

@Composable
fun DockedSidePanel(
    vm: StudioViewModel,
    chatVm: AiChatViewModel,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onImportPalette: () -> Unit,
    onExportPaletteGpl: () -> Unit,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Per-tab default width; a user drag overrides it until double-tapped back to auto.
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp / StudioColors.uiScale
    val defaultWidthDp = if (selectedTab == DOCKED_TAB_AI || selectedTab == DOCKED_TAB_LAYERS) {
        minOf(296f, screenWidthDp * 0.55f)
    } else {
        232f
    }
    val minWidthDp = 180f
    val maxWidthDp = maxOf(minWidthDp, minOf(screenWidthDp * 0.66f, 640f))
    val panelWidthDp = (if (vm.dockedPanelWidthDp > 0f) vm.dockedPanelWidthDp else defaultWidthDp)
        .coerceIn(minWidthDp, maxWidthDp)
    val latestPanelWidthDp by rememberUpdatedState(panelWidthDp)
    var resizing by remember { mutableStateOf(false) }

    Row(modifier = modifier.fillMaxHeight()) {
        // Drag handle on the left edge: drag to expand/shrink the sidebar, double-tap to reset.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(12.dp)
                .fillMaxHeight()
                .background(if (resizing) StudioColors.AccentPrimary.copy(alpha = 0.14f) else Color.Transparent)
                .pointerInput(minWidthDp, maxWidthDp) {
                    detectHorizontalDragGestures(
                        onDragStart = { resizing = true },
                        onDragEnd = { resizing = false },
                        onDragCancel = { resizing = false },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val current = if (vm.dockedPanelWidthDp > 0f) vm.dockedPanelWidthDp else latestPanelWidthDp
                            val next = (current - dragAmount / density.density).coerceIn(minWidthDp, maxWidthDp)
                            vm.setDockedPanelWidth(next)
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { vm.resetDockedPanelWidth() })
                }
                .semantics { contentDescription = "Resize sidebar" }
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (resizing) StudioColors.AccentPrimary else StudioColors.TextMuted.copy(alpha = 0.55f)
                    )
            )
        }

    Column(
        modifier = Modifier
            .width(panelWidthDp.dp)
            .fillMaxHeight()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
            .padding(8.dp)
    ) {
        // Tab bar
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf("Palette", "Layers", "Preview", "AI").forEachIndexed { idx, label ->
                val active = selectedTab == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.18f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentPrimary else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { onSelectTab(idx) }
                        .padding(vertical = 5.dp)
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (selectedTab) {
            DOCKED_TAB_PALETTE -> DockedPaletteTab(
                vm = vm,
                onImportPalette = onImportPalette,
                onExportPaletteGpl = onExportPaletteGpl,
                onOpenTimeline = onOpenTimeline,
                modifier = Modifier.weight(1f)
            )
            DOCKED_TAB_LAYERS -> TimelineLayersContent(
                vm = vm,
                onDone = {},
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                showCollapseButton = false
            )
            DOCKED_TAB_PREVIEW -> DockedPreviewTab(vm = vm, modifier = Modifier.weight(1f))
            else -> AiSidebarPanel(
                chatVm = chatVm,
                onClose = null,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
    }
}

@Composable
private fun DockedPaletteTab(
    vm: StudioViewModel,
    onImportPalette: () -> Unit,
    onExportPaletteGpl: () -> Unit,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Colour & Palette Studio swaps in-place inside the Palette tab (no modal sheet over canvas).
    if (vm.showColorStudio) {
        ColorStudioContent(
            vm = vm,
            onImportPalette = onImportPalette,
            onExportPaletteGpl = onExportPaletteGpl,
            onDone = { vm.closeColorStudio() },
            modifier = modifier.fillMaxWidth()
        )
        return
    }
    val paletteColors = remember(vm.spriteInfo.paletteHex) {
        vm.spriteInfo.paletteHex.map { parseHexToArgbInt(it) }
    }
    val hexStr = remember(vm.canvasConfig.colorArgb) {
        "#%06X".format(vm.canvasConfig.colorArgb and 0xFFFFFF)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxSize()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(vm.canvasConfig.colorArgb))
                    .border(2.dp, StudioColors.TextPrimary, RoundedCornerShape(6.dp))
                    .clickable { vm.openColorStudio() }
            )
            Text(
                hexStr,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            QuickTogglePill("Studio", false) { vm.openColorStudio() }
        }

        // Swatch grid scrolls; the brush-size + timeline footer below stays pinned.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                paletteColors.chunked(6).forEach { rowColors ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowColors.forEach { argb ->
                            val selected = argb == vm.canvasConfig.colorArgb
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(22.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(argb))
                                    .border(
                                        if (selected) 2.dp else 1.dp,
                                        if (selected) StudioColors.TextPrimary else StudioColors.Border,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable { vm.selectColor(argb) }
                            )
                        }
                        repeat(6 - rowColors.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Sticky footer: brush sizes + unified layer/frame timeline button (never clipped).
        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(StudioColors.PanelElevated)
                .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(1, 2, 3, 5).forEach { sz ->
                    QuickTogglePill("${sz}px", vm.canvasConfig.brushSize == sz) {
                        vm.setBrushSize(sz)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.Panel)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                    .clickable { onOpenTimeline() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    Icons.Default.Layers,
                    contentDescription = "Timeline & Layers",
                    tint = StudioColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    "L${vm.spriteInfo.activeLayer + 1}·F${vm.spriteInfo.activeFrame + 1}/${vm.spriteInfo.frameCount}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun DockedPreviewTab(
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val info = vm.spriteInfo
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(vm.revision, info.activeFrame, info.width, info.height) {
        val f = info.activeFrame.coerceIn(0, (info.frameCount - 1).coerceAtLeast(0))
        val pixels = NativeEngine.getCompositeRgba(f, onionMode = 0)
        if (pixels.size == info.width * info.height && info.width > 0 && info.height > 0) {
            val bmp = Bitmap.createBitmap(info.width, info.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(IntBuffer.wrap(pixels))
            imageBitmap = bmp.asImageBitmap()
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioColors.Bg)
                .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                .padding(6.dp)
        ) {
            val bmp = imageBitmap
            if (bmp != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                    val boxW = size.width
                    val boxH = size.height
                    val drawW: Int
                    val drawH: Int
                    if (boxW / boxH > aspect) {
                        drawH = boxH.toInt().coerceAtLeast(1)
                        drawW = (drawH * aspect).toInt().coerceAtLeast(1)
                    } else {
                        drawW = boxW.toInt().coerceAtLeast(1)
                        drawH = (drawW / aspect).toInt().coerceAtLeast(1)
                    }
                    val offX = ((boxW - drawW) * 0.5f).toInt()
                    val offY = ((boxH - drawH) * 0.5f).toInt()
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(offX, offY),
                        dstSize = IntSize(drawW, drawH),
                        filterQuality = FilterQuality.None
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                    .clickable { vm.togglePlayback() }
                    .padding(6.dp)
            ) {
                Icon(
                    imageVector = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                "F${info.activeFrame + 1}/${info.frameCount}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                    .clickable { vm.addFrame(copyActive = false) }
                    .padding(6.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add Frame",
                    tint = StudioColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
