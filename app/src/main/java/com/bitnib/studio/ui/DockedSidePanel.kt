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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
    // Default 220dp right panel (spec). A user drag can widen it further (persisted); double-tap
    // the edge handle resets back to the 220dp default.
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp / StudioColors.uiScale
    val defaultWidthDp = StudioTokens.SidebarWidth.value
    val minWidthDp = 180f
    val maxWidthDp = maxOf(minWidthDp, minOf(screenWidthDp * 0.55f, 320f))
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
        // 48dp tab bar: Palette | Layers | Preview | AI with active accent + bottom indicator.
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(StudioTokens.TabHeight)
        ) {
            val tabs = listOf(
                Triple("Palette", Icons.Default.Palette, StudioColors.AccentPrimary),
                Triple("Layers", Icons.Default.Layers, StudioColors.AccentMcp),
                Triple("Preview", Icons.Default.Visibility, StudioColors.AccentMcp),
                Triple("AI", Icons.Default.AutoAwesome, StudioColors.AccentPrimary)
            )
            tabs.forEachIndexed { idx, (label, icon, accent) ->
                val active = selectedTab == idx
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (active) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .border(
                            StudioTokens.FlatOutline,
                            if (active) accent.copy(alpha = 0.5f) else StudioColors.Border,
                            RoundedCornerShape(StudioTokens.CornerRadius)
                        )
                        .clickable { onSelectTab(idx) }
                ) {
                    Icon(
                        icon,
                        contentDescription = label,
                        tint = if (active) accent else StudioColors.TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        label,
                        fontSize = 9.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (active) accent else StudioColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        when (selectedTab) {
            DOCKED_TAB_PALETTE -> DockedPaletteTab(
                vm = vm,
                onImportPalette = onImportPalette,
                onExportPaletteGpl = onExportPaletteGpl,
                onOpenTimeline = onOpenTimeline,
                modifier = Modifier.weight(1f)
            )
            DOCKED_TAB_LAYERS -> DockedLayersTab(
                vm = vm,
                onOpenTimeline = onOpenTimeline,
                modifier = Modifier.weight(1f)
            )
            DOCKED_TAB_PREVIEW -> DockedPreviewTab(vm = vm, modifier = Modifier.weight(1f))
            else -> AiSidebarPanel(
                chatVm = chatVm,
                onClose = null,
                onUndo = { vm.undo() },
                onRedo = { vm.redo() },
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
                    "L${vm.spriteInfo.activeLayer + 1} · F${vm.spriteInfo.activeFrame + 1}/${vm.spriteInfo.frameCount}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextPrimary
                )
            }
        }
    }
}

/**
 * Sidebar Layers tab: opacity slider + blend-mode dropdown for the active layer, a 32dp-row
 * layer stack (visibility / lock / selection), "+ Add Layer" and a Timeline shortcut.
 */
@Composable
private fun DockedLayersTab(
    vm: StudioViewModel,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = vm.spriteInfo
    val activeLayer = info.layers.getOrNull(info.activeLayer)
    val blendModes = listOf(
        0 to "Normal",
        1 to "Multiply",
        2 to "Screen",
        3 to "Overlay",
        4 to "Darken",
        5 to "Lighten",
        14 to "Add"
    )
    var blendExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        if (activeLayer != null) {
            val blendLabel = blendModes.firstOrNull { it.first == activeLayer.blendMode }?.second ?: "Normal"
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioTokens.CardShape)
                    .background(StudioColors.PanelElevated)
                    .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Opacity ${((activeLayer.opacity / 255f) * 100).toInt()}%",
                        fontSize = 10.5.sp,
                        color = StudioColors.TextMuted,
                        maxLines = 1
                    )
                    Box {
                        Text(
                            "$blendLabel ▾",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StudioColors.TextPrimary,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                                .clickable { blendExpanded = true }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        DropdownMenu(
                            expanded = blendExpanded,
                            onDismissRequest = { blendExpanded = false },
                            containerColor = StudioColors.Panel
                        ) {
                            blendModes.forEach { (modeId, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            label,
                                            fontSize = 12.sp,
                                            color = if (activeLayer.blendMode == modeId) StudioColors.AccentPrimary
                                            else StudioColors.TextPrimary
                                        )
                                    },
                                    onClick = {
                                        vm.setLayerBlendMode(activeLayer.index, modeId)
                                        blendExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                Slider(
                    value = activeLayer.opacity / 255f,
                    onValueChange = { f ->
                        vm.setLayerOpacity(activeLayer.index, (f * 255f).toInt().coerceIn(0, 255))
                    },
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = StudioColors.AccentPrimary,
                        activeTrackColor = StudioColors.AccentPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().height(28.dp)
                )
            }
        }

        // 32dp layer rows (top layer first).
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            info.layers.indices.reversed().forEach { layerIndex ->
                val layer = info.layers[layerIndex]
                val active = layer.index == info.activeLayer
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(StudioTokens.LayerRowHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.16f) else Color.Transparent)
                        .border(
                            StudioTokens.FlatOutline,
                            if (active) StudioColors.AccentMcp.copy(alpha = 0.5f) else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { vm.selectLayer(layer.index) }
                        .padding(start = (4 + layer.childLevel * 6).dp, end = 2.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable { vm.toggleLayerVisibility(layer.index) }
                    ) {
                        Icon(
                            imageVector = if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Toggle Visibility",
                            tint = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable { vm.toggleLayerLocked(layer.index) }
                    ) {
                        Icon(
                            imageVector = if (layer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Toggle Lock",
                            tint = if (layer.locked) StudioColors.AccentPrimary else StudioColors.TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        layer.name,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) StudioColors.AccentMcp else StudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { vm.addLayer() },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Add Layer", fontSize = 11.sp, maxLines = 1)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(StudioColors.PanelElevated)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                .clickable { onOpenTimeline() }
                .padding(vertical = 6.dp)
        ) {
            Icon(
                Icons.Default.Layers,
                contentDescription = "Timeline & Layers",
                tint = StudioColors.TextPrimary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                "Timeline · L${info.activeLayer + 1} · F${info.activeFrame + 1}/${info.frameCount}",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = StudioColors.TextPrimary,
                maxLines = 1
            )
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
