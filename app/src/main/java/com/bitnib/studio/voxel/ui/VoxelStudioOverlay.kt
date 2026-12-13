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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.ui.QuickTogglePill
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.BrushShape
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
    val resync: () -> Unit = { canvasView?.resyncCursor() }

    Box(modifier.fillMaxSize()) {
        TopHudBar(vm, canvasView, onToggleMode)
        TopRightPanel(vm, resync)
        CameraPresetStrip(vm, canvasView)
        ThumbActionGrid(vm, canvasView, drawButtonsOnLeft, isWideWorkspace)
        FloatingControlColumn(vm, canvasView, drawButtonsOnLeft, isWideWorkspace)
        PaletteStrip(vm)
        vm.statusMessage?.let { message -> StatusPill(message) }
    }

    LaunchedEffect(vm.statusMessage) {
        if (vm.statusMessage != null) {
            delay(STATUS_VISIBLE_MS)
            vm.clearStatus()
        }
    }

    if (vm.showMaterialSheet) {
        VoxelMaterialSheet(vm) { vm.closeMaterialSheet() }
    }

    if (vm.showShaderSheet) {
        VoxelShaderModSheet(vm) { vm.closeShaderSheet() }
    }

    if (vm.showRenderSheet) {
        VoxelRenderSheet(vm, canvasView) { vm.closeRenderSheet() }
    }

    if (vm.showIoSheet) {
        VoxelIoSheet(vm) { vm.closeIoSheet() }
    }

    if (vm.showExtrude2DDialog) {
        Extrude2DTo3DDialog(
            vm = vm,
            onDismiss = { vm.closeExtrude2DDialog() },
            onImported = { resync() }
        )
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
                .horizontalScroll(rememberScrollState())
        ) {
            // The active swatch is the material editor's front door.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { vm.openMaterialSheet() }
                    .padding(end = 4.dp)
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
            // Shader and Render sit first so both stay on screen at 720 px even
            // when the row has to scroll at the largest UI scale.
            HudButton(
                label = "Shader",
                active = vm.showShaderSheet,
                onClick = { vm.openShaderSheet() },
                sublabel = vm.shaderMod.preset.chipLabel
            )
            HudButton(
                label = "Render",
                active = vm.showRenderSheet,
                onClick = { vm.openRenderSheet() }
            )
            HudButton(
                label = "Files",
                active = vm.showIoSheet,
                onClick = { vm.openIoSheet() }
            )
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

/**
 * Right-hand column: the orientation gizmo on top, then the mirror and axis
 * locks. Stacking them in one column means the cube's expandable preset grid
 * pushes the pills down instead of drawing over them.
 */
@Composable
private fun BoxScope.TopRightPanel(vm: VoxelViewModel, onReticleResync: () -> Unit) {
    val nextAxis = when (vm.axisLock) {
        AxisLock.NONE -> AxisLock.X
        AxisLock.X -> AxisLock.Y
        AxisLock.Y -> AxisLock.Z
        AxisLock.Z -> AxisLock.NONE
    }
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = TOP_RIGHT_TOP_INSET, end = 8.dp)
    ) {
        VoxelCameraCube(vm = vm, onReticleResync = onReticleResync)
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
                    canvasView?.resyncCursor()
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .widthIn(min = 48.dp)
            )
        }
    }
}

/**
 * Two rows of five: every tool in the Phase 2 set plus the cursor mode and the
 * Y-Slice lock. Five per row keeps each cell ~74 dp wide at 411 dp, so nothing
 * clips even at the 1.25x UI scale.
 */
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
            ToolButton(vm, VoxelToolKind.ATTACH, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.CARVE, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.PAINT, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.BOX, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.LINE, cellHeight, Modifier.weight(1f))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(cellGap),
            modifier = Modifier.fillMaxWidth()
        ) {
            ToolButton(vm, VoxelToolKind.EXTRUDE_FACE, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.FLOOD_FILL, cellHeight, Modifier.weight(1f))
            ToolButton(vm, VoxelToolKind.EYEDROPPER, cellHeight, Modifier.weight(1f))
            HudButton(
                label = vm.cursorMode.label,
                active = vm.cursorMode == VoxelCursorMode.SMART_CURSOR,
                onClick = { vm.toggleCursorMode() },
                modifier = Modifier
                    .weight(1f)
                    .height(cellHeight)
            )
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
        }
    }
}

@Composable
private fun ToolButton(
    vm: VoxelViewModel,
    kind: VoxelToolKind,
    cellHeight: Dp,
    modifier: Modifier
) {
    HudButton(
        label = kind.label,
        active = vm.tool == kind,
        onClick = { vm.selectTool(kind) },
        modifier = modifier.height(cellHeight)
    )
}

/**
 * Floating controls above the thumb grid: per-tool options first, then the
 * Y-Slice stepper. The grid's own bounds never change, so muscle memory and the
 * thumb-reach geometry stay put whichever tool is active.
 */
@Composable
private fun BoxScope.FloatingControlColumn(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    drawButtonsOnLeft: Boolean,
    isWideWorkspace: Boolean
) {
    Column(
        horizontalAlignment = if (drawButtonsOnLeft) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .align(if (drawButtonsOnLeft) Alignment.BottomStart else Alignment.BottomEnd)
            .padding(
                start = 8.dp,
                end = 8.dp,
                bottom = thumbBottomInset(isWideWorkspace) + thumbGridHeight(isWideWorkspace) + 8.dp
            )
    ) {
        ToolOptionsBar(vm, canvasView)
        if (vm.ySliceEnabled) {
            YSliceStepperPill(vm, canvasView)
        }
    }
}

@Composable
private fun ToolOptionsBar(vm: VoxelViewModel, canvasView: VoxelCanvasView?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.92f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .horizontalScroll(rememberScrollState())
    ) {
        // First in the row so it stays visible if the row ever has to scroll.
        HudButton(
            label = "2D\u21923D",
            active = false,
            onClick = { vm.openExtrude2DDialog() },
            modifier = Modifier.size(width = 64.dp, height = 44.dp)
        )
        if (vm.tool == VoxelToolKind.BOX) {
            HudButton(
                label = if (vm.boxHollow) "Hollow" else "Filled",
                active = vm.boxHollow,
                onClick = { vm.toggleBoxHollow() },
                modifier = Modifier.size(width = 60.dp, height = 44.dp)
            )
        }
        if (vm.tool.isAnchored && vm.anchor != null) {
            HudButton(
                label = "Cancel",
                active = true,
                onClick = {
                    vm.clearAnchor()
                    canvasView?.resyncCursor()
                },
                modifier = Modifier.size(width = 60.dp, height = 44.dp)
            )
        }
        if (vm.tool.usesBrush) {
            HudButton(
                label = if (vm.brushShape == BrushShape.SPHERE) "Sph" else "Cube",
                active = vm.brushShape == BrushShape.SPHERE,
                onClick = { vm.cycleBrushShape() },
                modifier = Modifier.size(44.dp)
            )
            HudButton(
                label = "-",
                active = false,
                onClick = { vm.nudgeBrushSize(-1) },
                modifier = Modifier.size(44.dp)
            )
            HudButton(
                label = "B${vm.brushSize}",
                active = false,
                onClick = { vm.cycleBrushSize() },
                modifier = Modifier.size(44.dp)
            )
            HudButton(
                label = "+",
                active = false,
                onClick = { vm.nudgeBrushSize(1) },
                modifier = Modifier.size(44.dp)
            )
        }
    }
}

@Composable
private fun YSliceStepperPill(vm: VoxelViewModel, canvasView: VoxelCanvasView?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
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

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(52.dp)
            .background(StudioColors.Panel.copy(alpha = 0.92f))
    ) {
        HudButton(
            label = "Mat",
            active = vm.showMaterialSheet,
            onClick = { vm.openMaterialSheet() },
            modifier = Modifier
                .padding(start = 6.dp)
                .size(width = 48.dp, height = 44.dp)
        )
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 6.dp),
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

/** Shared HUD chip: also used by the camera cube and the Phase 2 sheets. */
@Composable
internal fun HudButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true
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
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            color = when {
                !enabled -> StudioColors.TextMuted
                active -> StudioColors.AccentPrimary
                else -> StudioColors.TextPrimary
            }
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

/** Clears the two-row top bar (now a chip taller for Shader/Render) so the gizmo never draws over the volume chips. */
private val TOP_RIGHT_TOP_INSET = 104.dp

private const val STATUS_VISIBLE_MS = 2200L
