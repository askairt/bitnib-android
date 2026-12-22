package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Low-profile floating pill bar `View ▾ | Grid ▾ | Symmetry ▾` over the canvas workspace.
 *
 * Drag the leading grip pill to reposition it anywhere inside the workspace (clamped to
 * [containerSize]); double-tap the grip to snap back to the default top-center position. The
 * offset is persisted in `bitnib_prefs` (dp), and each dropdown menu anchors to its own pill so
 * popovers follow the bar wherever it sits.
 */
@Composable
fun FloatingModifiersPillBar(
    vm: StudioViewModel,
    containerSize: IntSize,
    isWideWorkspace: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var barSize by remember { mutableStateOf(IntSize.Zero) }

    val defaultOffset = remember(containerSize, barSize, isWideWorkspace, density) {
        val topPx = with(density) { (if (isWideWorkspace) 8.dp else 46.dp).toPx() }
        val centeredX = ((containerSize.width - barSize.width) / 2f).coerceAtLeast(0f)
        Offset(centeredX, topPx)
    }
    val storedX = vm.modifiersBarOffsetX
    val storedY = vm.modifiersBarOffsetY
    val offsetPx = if (storedX >= 0f && storedY >= 0f) {
        val maxX = (containerSize.width - barSize.width).coerceAtLeast(0).toFloat()
        val maxY = (containerSize.height - barSize.height).coerceAtLeast(0).toFloat()
        Offset(
            with(density) { storedX.dp.toPx() }.coerceIn(0f, maxX),
            with(density) { storedY.dp.toPx() }.coerceIn(0f, maxY)
        )
    } else {
        defaultOffset
    }
    val latestOffset by rememberUpdatedState(offsetPx)

    val dragModifier = Modifier
        .pointerInput(containerSize, barSize, density) {
            // Accumulate the gesture locally so fast drag events within one frame never lose deltas.
            var dragStartOffset = Offset.Zero
            var dragAccum = Offset.Zero
            detectDragGestures(
                onDragStart = {
                    dragStartOffset = latestOffset
                    dragAccum = Offset.Zero
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    dragAccum += dragAmount
                    val raw = dragStartOffset + dragAccum
                    val maxX = (containerSize.width - barSize.width).coerceAtLeast(0).toFloat()
                    val maxY = (containerSize.height - barSize.height).coerceAtLeast(0).toFloat()
                    val nextX = raw.x.coerceIn(0f, maxX)
                    val nextY = raw.y.coerceIn(0f, maxY)
                    vm.setModifiersBarOffset(
                        with(density) { nextX.toDp().value },
                        with(density) { nextY.toDp().value }
                    )
                }
            )
        }
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { vm.resetModifiersBarOffset() })
        }
        .semantics { contentDescription = "Drag modifiers bar" }

    val cfg = vm.canvasConfig
    val ghostLabel = when (cfg.onionMode) {
        1 -> "Ghost:Prev"
        2 -> "Ghost:Both"
        else -> "Ghost:Off"
    }
    val viewActive = cfg.pixelPerfect || cfg.tiled || cfg.tilePreview3x3 || cfg.onionMode > 0
    val gridActive = cfg.showGrid || cfg.tileGridSize > 0
    val symActive = cfg.symmetryH || cfg.symmetryV

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .onSizeChanged { barSize = it }
            .offset { IntOffset(offsetPx.x.roundToInt(), offsetPx.y.roundToInt()) }
            .clip(RoundedCornerShape(16.dp))
            .background(StudioColors.Panel.copy(alpha = 0.94f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(16.dp))
            .padding(start = 3.dp, end = 4.dp, top = 3.dp, bottom = 3.dp)
    ) {
        // Leading drag grip pill (drag to move, double-tap to reset to top-center).
        Box(
            contentAlignment = Alignment.Center,
            modifier = dragModifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
        ) {
            Icon(
                Icons.Default.DragIndicator,
                contentDescription = null,
                tint = StudioColors.TextMuted.copy(alpha = 0.75f),
                modifier = Modifier.size(15.dp)
            )
        }
        ModifierDropdownPill("View", viewActive) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickTogglePill("PP", cfg.pixelPerfect) { vm.togglePixelPerfect() }
                    QuickTogglePill("Tile", cfg.tiled) { vm.toggleTiled() }
                    QuickTogglePill("3×3", cfg.tilePreview3x3) { vm.toggleTilePreview3x3() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuickTogglePill(ghostLabel, cfg.onionMode > 0) { vm.cycleOnionMode() }
                    if (cfg.virtualCursor) {
                        QuickTogglePill(
                            if (vm.drawButtonsOnLeft) "Draw:L" else "Draw:R",
                            true
                        ) { vm.toggleDrawButtonsSide() }
                    }
                }
            }
        }
        ModifierDropdownPill("Grid", gridActive) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                QuickTogglePill("Grid", cfg.showGrid) { vm.toggleGrid() }
                QuickTogglePill(
                    if (cfg.tileGridSize > 0) "TGrid:${cfg.tileGridSize}" else "TGrid:Off",
                    cfg.tileGridSize > 0
                ) { vm.cycleTileGridSize() }
            }
        }
        ModifierDropdownPill("Symmetry", symActive) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                QuickTogglePill("SymH", cfg.symmetryH) { vm.toggleSymmetryH() }
                QuickTogglePill("SymV", cfg.symmetryV) { vm.toggleSymmetryV() }
            }
        }
    }
}

@Composable
private fun ModifierDropdownPill(
    label: String,
    active: Boolean,
    content: @Composable () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) StudioColors.PanelElevated else Color.Transparent)
                .border(
                    1.dp,
                    if (active) StudioColors.TextMuted.copy(alpha = 0.45f) else Color.Transparent,
                    RoundedCornerShape(10.dp)
                )
                .clickable { expanded = !expanded }
                .padding(start = if (active) 5.dp else 7.dp, end = 3.dp, top = 4.dp, bottom = 4.dp)
        ) {
            if (active) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(StudioColors.AccentPrimary)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                label,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) StudioColors.TextPrimary else StudioColors.TextMuted
            )
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = "$label options",
                tint = StudioColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = StudioColors.Panel
        ) {
            Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                content()
            }
        }
    }
}
