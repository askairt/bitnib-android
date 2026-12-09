package com.bitnib.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.engine.NativeEngine
import java.nio.IntBuffer

@Composable
fun DockedSidePanel(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Palette, 1=Layers, 2=Preview

    Column(
        modifier = modifier
            .width(232.dp)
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
            listOf("Palette", "Layers", "Preview").forEachIndexed { idx, label ->
                val active = selectedTab == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentMcp else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { selectedTab = idx }
                        .padding(vertical = 5.dp)
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (selectedTab) {
            0 -> DockedPaletteTab(vm = vm, onOpenColorPicker = onOpenColorPicker, modifier = Modifier.weight(1f))
            1 -> DockedLayersTab(vm = vm, onOpenTimeline = onOpenTimeline, modifier = Modifier.weight(1f))
            else -> DockedPreviewTab(vm = vm, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun DockedPaletteTab(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val paletteColors = remember(vm.spriteInfo.paletteHex) {
        vm.spriteInfo.paletteHex.map { parseHexToArgbInt(it) }
    }
    val hexStr = remember(vm.canvasConfig.colorArgb) {
        "#%06X".format(vm.canvasConfig.colorArgb and 0xFFFFFF)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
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
                    .clickable { onOpenColorPicker() }
            )
            Text(
                hexStr,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            QuickTogglePill("Studio", false) { onOpenColorPicker() }
        }

        // 6-column swatch grid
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

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf(1, 2, 3, 5).forEach { sz ->
                QuickTogglePill("${sz}px", vm.canvasConfig.brushSize == sz) {
                    vm.setBrushSize(sz)
                }
            }
        }
    }
}

@Composable
private fun DockedLayersTab(
    vm: StudioViewModel,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = vm.spriteInfo
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            QuickTogglePill("+ Layer", false) { vm.addLayer() }
            Spacer(Modifier.weight(1f))
            QuickTogglePill("Timeline", false) { onOpenTimeline() }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            info.layers.reversed().forEach { layer ->
                val active = layer.index == info.activeLayer
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.2f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentPrimary else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { vm.selectLayer(layer.index) }
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = "Toggle Visibility",
                        tint = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { vm.toggleLayerVisibility(layer.index) }
                    )
                    Icon(
                        imageVector = if (layer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Toggle Lock",
                        tint = if (layer.locked) StudioColors.AccentPrimary else StudioColors.TextMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { vm.toggleLayerLocked(layer.index) }
                    )
                    Text(
                        layer.name,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = StudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${(layer.opacity * 100 / 255)}%",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = StudioColors.TextMuted
                    )
                }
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
