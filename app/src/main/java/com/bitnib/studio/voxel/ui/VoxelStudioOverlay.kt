package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.ui.QuickTogglePill
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.VoxelColor
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.VoxelMath
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.VoxelToolKind
import com.bitnib.studio.voxel.render.VoxelCanvasView
import kotlinx.coroutines.delay

/** HUD drawn over the voxel viewport; only the controls take touches, so drags elsewhere reach the GLSurfaceView. */
@Composable
fun VoxelStudioOverlay(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    drawButtonsOnLeft: Boolean,
    isWideWorkspace: Boolean,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxSize()) {
        TopHudBar(vm, canvasView, onToggleMode)
        AxisPanel(vm)
        CameraPresetStrip(vm, canvasView)
        ThumbActionGrid(vm, canvasView, drawButtonsOnLeft, isWideWorkspace)
        if (vm.ySliceEnabled) {
            YSliceStepperPill(vm, canvasView, drawButtonsOnLeft, isWideWorkspace)
        }
        PaletteStrip(vm)
        vm.statusMessage?.let { message -> StatusPill(message) }
    }

    LaunchedEffect(vm.statusMessage) {
        if (vm.statusMessage != null) {
            delay(STATUS_VISIBLE_MS)
            vm.clearStatus()
        }
    }
}

@Composable
private fun BoxScope.TopHudBar(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    onToggleMode: () -> Unit
) {
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .background(StudioColors.Panel.copy(alpha = 0.92f))
    ) {
        // Row 1 keeps the identity and history controls; row 2 holds the volume
        // and shader chips. Splitting them keeps every button on screen at 720 px
        // with no horizontal scrolling to hide behind.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
        ) {
            ModePill(isVoxel = true, onClick = onToggleMode)
            Text(
                "XYZ ${VoxelMath.formatCoordinates(vm.hit)}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            HudIconButton(
                icon = Icons.AutoMirrored.Filled.Undo,
                description = "Undo",
                enabled = vm.canUndo,
                onClick = {
                    vm.undo()
                    canvasView?.resyncCursor()
                }
            )
            HudIconButton(
                icon = Icons.AutoMirrored.Filled.Redo,
                description = "Redo",
                enabled = vm.canRedo,
                onClick = {
                    vm.redo()
                    canvasView?.resyncCursor()
                }
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(vm.slotColor(vm.activeSlot)))
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(4.dp))
                )
                Text(
                    "#${vm.activeSlot} ${vm.slotType(vm.activeSlot).badge}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    color = StudioColors.TextMuted
                )
            }
            HudButton(
                label = "New 32\u00B3",
                active = false,
                onClick = {
                    vm.resetVolume()
                    canvasView?.resyncCursor()
                }
            )
            HudButton(
                label = "Clear",
                active = false,
                onClick = {
                    vm.clearVolume()
                    canvasView?.resyncCursor()
                }
            )
            QuickPill(label = "AO", active = vm.aoEnabled) { vm.toggleAo() }
            QuickPill(label = "Flat", active = vm.unlitFast) { vm.toggleUnlitFast() }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(StudioColors.Border)
        )
    }
}

@Composable
private fun BoxScope.AxisPanel(vm: VoxelViewModel) {
    val nextAxis = when (vm.axisLock) {
        AxisLock.NONE -> AxisLock.X
        AxisLock.X -> AxisLock.Y
        AxisLock.Y -> AxisLock.Z
        AxisLock.Z -> AxisLock.NONE
    }
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = 92.dp, end = 8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HudButton(
                label = "SX",
                active = vm.symmetryX,
                onClick = { vm.toggleSymmetry(AxisLock.X) },
                modifier = Modifier.size(44.dp)
            )
            HudButton(
                label = "SY",
                active = vm.symmetryY,
                onClick = { vm.toggleSymmetry(AxisLock.Y) },
                modifier = Modifier.size(44.dp)
            )
            HudButton(
                label = "SZ",
                active = vm.symmetryZ,
                onClick = { vm.toggleSymmetry(AxisLock.Z) },
                modifier = Modifier.size(44.dp)
            )
        }
        HudButton(
            label = "Axis",
            active = vm.axisLock != AxisLock.NONE,
                onClick = { vm.toggleAxisLock(nextAxis) },
            sublabel = vm.axisLock.name,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .widthIn(min = 88.dp)
        )
    }
}

@Composable
private fun BoxScope.CameraPresetStrip(vm: VoxelViewModel, canvasView: VoxelCanvasView?) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 8.dp, bottom = 58.dp)
            .widthIn(max = 320.dp)
            .horizontalScroll(rememberScrollState())
    ) {
        CameraPreset.entries.forEach { preset ->
            HudButton(
                label = preset.label,
                active = vm.cameraPreset == preset,
                onClick = {
                    vm.applyCameraPreset(preset)
                    canvasView?.setCameraPreset(preset)
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .widthIn(min = 48.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.ThumbActionGrid(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    drawButtonsOnLeft: Boolean,
    isWideWorkspace: Boolean
) {
    val cellHeight = thumbCellHeight(isWideWorkspace)
    val cellGap = thumbCellGap(isWideWorkspace)
    val bottomInset = thumbBottomInset(isWideWorkspace)

    Column(
        verticalArrangement = Arrangement.spacedBy(cellGap),
        modifier = Modifier
            .align(if (drawButtonsOnLeft) Alignment.BottomStart else Alignment.BottomEnd)
            .widthIn(max = 340.dp)
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = bottomInset)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(cellGap),
            modifier = Modifier.fillMaxWidth()
        ) {
            HudButton(
                label = if (vm.tool == VoxelToolKind.EYEDROPPER) "Pick" else "Attach",
                active = vm.tool != VoxelToolKind.CARVE,
                onClick = {
                    if (vm.tool == VoxelToolKind.EYEDROPPER) canvasView?.performEyedropperAction()
                    else canvasView?.performPrimaryAction()
                },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
            HudButton(
                label = "Carve",
                active = vm.tool == VoxelToolKind.CARVE,
                onClick = { canvasView?.performCarveAction() },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
            HudButton(
                label = if (vm.cursorMode == VoxelCursorMode.SMART_CURSOR) "Smart" else "Orbit",
                active = vm.cursorMode == VoxelCursorMode.SMART_CURSOR,
                onClick = { vm.toggleCursorMode() },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(cellGap),
            modifier = Modifier.fillMaxWidth()
        ) {
            HudButton(
                label = "Y-Lock",
                active = vm.ySliceEnabled,
                onClick = {
                    vm.toggleYSlice()
                    canvasView?.resyncCursor()
                },
                sublabel = if (vm.ySliceEnabled) "Y${vm.ySliceLevel}" else null,
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
            HudButton(
                label = "Paint",
                active = vm.tool == VoxelToolKind.PAINT,
                onClick = { vm.selectTool(VoxelToolKind.PAINT) },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
            HudButton(
                label = "Pick",
                active = vm.tool == VoxelToolKind.EYEDROPPER,
                onClick = { vm.selectTool(VoxelToolKind.EYEDROPPER) },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
        }
    }
}

/**
 * Floats above the thumb grid instead of growing it. Both rows of the grid keep
 * their bounds whichever way Y-Lock is toggled, so muscle memory keeps working.
 */
@Composable
private fun BoxScope.YSliceStepperPill(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    drawButtonsOnLeft: Boolean,
    isWideWorkspace: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .align(if (drawButtonsOnLeft) Alignment.BottomStart else Alignment.BottomEnd)
            .padding(
                start = 8.dp,
                end = 8.dp,
                bottom = thumbBottomInset(isWideWorkspace) + thumbGridHeight(isWideWorkspace) + 8.dp
            )
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.92f))
            .border(1.dp, StudioColors.AccentPrimary, RoundedCornerShape(10.dp))
            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(
            "Y-Slice ${vm.ySliceLevel}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            color = StudioColors.AccentPrimary
        )
        HudButton(
            label = "-",
            active = false,
            onClick = {
                vm.updateYSliceLevel(vm.ySliceLevel - 1)
                canvasView?.resyncCursor()
            },
            modifier = Modifier.size(44.dp)
        )
        HudButton(
            label = "+",
            active = false,
            onClick = {
                vm.updateYSliceLevel(vm.ySliceLevel + 1)
                canvasView?.resyncCursor()
            },
            modifier = Modifier.size(44.dp)
        )
    }
}

private fun thumbCellHeight(isWideWorkspace: Boolean) = if (isWideWorkspace) 48.dp else 56.dp

private fun thumbCellGap(isWideWorkspace: Boolean) = if (isWideWorkspace) 4.dp else 6.dp

private fun thumbBottomInset(isWideWorkspace: Boolean) = if (isWideWorkspace) 106.dp else 110.dp

private fun thumbGridHeight(isWideWorkspace: Boolean) =
    thumbCellHeight(isWideWorkspace) * 2 + thumbCellGap(isWideWorkspace)

@Composable
private fun BoxScope.PaletteStrip(vm: VoxelViewModel) {
    val listState = rememberLazyListState()
    LaunchedEffect(vm.activeSlot) { listState.animateScrollToItem(vm.activeSlot - 1) }

    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(52.dp)
            .background(StudioColors.Panel.copy(alpha = 0.92f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(StudioColors.Border)
        )
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            items(count = 255) { index -> PaletteSlot(vm, index + 1) }
        }
    }
}

@Composable
private fun PaletteSlot(vm: VoxelViewModel, slot: Int) {
    val argb = vm.slotColor(slot)
    val type = vm.slotType(slot)
    val badge = when (type) {
        VoxelMaterialType.GLASS,
        VoxelMaterialType.WATER,
        VoxelMaterialType.EMISSIVE,
        VoxelMaterialType.METAL -> type.badge

        VoxelMaterialType.MATTE -> null
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 26.dp, height = 44.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable { vm.selectSlot(slot) }
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(argb))
                .border(
                    2.dp,
                    if (slot == vm.activeSlot) StudioColors.AccentPrimary else StudioColors.Border,
                    RoundedCornerShape(4.dp)
                )
        ) {
            if (badge != null) {
                Text(
                    badge,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(VoxelColor.badgeTextArgb(argb)),
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }
        }
    }
}

@Composable
private fun BoxScope.StatusPill(text: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(Alignment.Center)
            .widthIn(max = 280.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.Panel.copy(alpha = 0.92f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, fontSize = 11.sp, maxLines = 2, color = StudioColors.TextPrimary)
    }
}

@Composable
private fun ModePill(isVoxel: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
    ) {
        ModeSegment(label = "2D", active = !isVoxel, onClick = onClick)
        ModeSegment(label = "3D", active = isVoxel, onClick = onClick)
    }
}

@Composable
private fun ModeSegment(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 44.dp)
            .background(
                if (active) StudioColors.AccentPrimary.copy(alpha = 0.2f) else StudioColors.PanelElevated
            )
            .clickable { onClick() }
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted
        )
    }
}

@Composable
private fun HudIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) StudioColors.TextPrimary else StudioColors.TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun HudButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) StudioColors.AccentPrimary.copy(alpha = 0.2f) else StudioColors.PanelElevated
            )
            .border(
                1.dp,
                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary
        )
        if (sublabel != null) {
            Text(
                sublabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted
            )
        }
    }
}

/** The shared pill has no modifier slot, so the wrapper only reserves the surrounding HUD row space. */
@Composable
private fun QuickPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 44.dp)
    ) {
        QuickTogglePill(label, active, onClick)
    }
}

private const val STATUS_VISIBLE_MS = 2200L
