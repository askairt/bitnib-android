package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact dropdown pill (`label ▾`) used by the consolidated modifier popovers in the landscape
 * top bar and the portrait context strip. Active groups show an accent dot so canvas/view state
 * stays readable without opening the menu.
 */
@Composable
internal fun ModifierDropdownPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    content: @Composable () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                .background(if (active) StudioColors.PanelElevated else StudioColors.Panel)
                .border(
                    StudioTokens.FlatOutline,
                    if (active) StudioColors.TextMuted.copy(alpha = 0.45f) else StudioColors.Border,
                    RoundedCornerShape(StudioTokens.CornerRadius)
                )
                .clickable { expanded = !expanded }
                .padding(
                    start = if (active) 5.dp else 6.dp,
                    end = 3.dp,
                    top = if (compact) 2.dp else 4.dp,
                    bottom = if (compact) 2.dp else 4.dp
                )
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
                fontSize = if (compact) 10.sp else 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) StudioColors.TextPrimary else StudioColors.TextMuted,
                maxLines = 1
            )
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = "$label options",
                tint = StudioColors.TextMuted,
                modifier = Modifier.size(if (compact) 13.dp else 14.dp)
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

/**
 * Consolidated View / Grid popover content: pixel-perfect, tiling, grid, tile grid, ghost/onion,
 * cursor & preview toggles plus Fit Canvas. Used by the landscape top-bar popover and the
 * portrait `View/Grid ▾` chip.
 */
@Composable
internal fun ViewGridPopoverContent(
    vm: StudioViewModel,
    onFitCanvas: () -> Unit
) {
    val cfg = vm.canvasConfig
    val ghostLabel = when (cfg.onionMode) {
        1 -> "Ghost:Prev"
        2 -> "Ghost:Both"
        else -> "Ghost:Off"
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QuickTogglePill("PP", cfg.pixelPerfect) { vm.togglePixelPerfect() }
            QuickTogglePill("Tile", cfg.tiled) { vm.toggleTiled() }
            QuickTogglePill("3×3", cfg.tilePreview3x3) { vm.toggleTilePreview3x3() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QuickTogglePill("Grid", cfg.showGrid) { vm.toggleGrid() }
            QuickTogglePill(
                if (cfg.tileGridSize > 0) "TGrid:${cfg.tileGridSize}" else "TGrid:Off",
                cfg.tileGridSize > 0
            ) { vm.cycleTileGridSize() }
            QuickTogglePill(ghostLabel, cfg.onionMode > 0) { vm.cycleOnionMode() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QuickTogglePill("Cursor", cfg.virtualCursor) { vm.toggleVirtualCursor() }
            QuickTogglePill("Preview", vm.showFloatingPreview) { vm.toggleFloatingPreview() }
            QuickTogglePill("Fit", false) { onFitCanvas() }
        }
    }
}

/** Consolidated Symmetry popover content; Draw:L remains wired here while Smart Cursor is on. */
@Composable
internal fun SymPopoverContent(vm: StudioViewModel) {
    val cfg = vm.canvasConfig
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QuickTogglePill("SymH", cfg.symmetryH) { vm.toggleSymmetryH() }
            QuickTogglePill("SymV", cfg.symmetryV) { vm.toggleSymmetryV() }
        }
        if (cfg.virtualCursor) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                QuickTogglePill(
                    if (vm.drawButtonsOnLeft) "Draw:L" else "Draw:R",
                    true
                ) { vm.toggleDrawButtonsSide() }
            }
        }
    }
}

/** Combined landscape `View / Grid / Sym ▾` popover (everything in one dropdown). */
@Composable
internal fun ViewGridSymPopoverContent(
    vm: StudioViewModel,
    onFitCanvas: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ViewGridPopoverContent(vm = vm, onFitCanvas = onFitCanvas)
        Box(modifier = Modifier.padding(top = 2.dp)) {
            SymPopoverContent(vm = vm)
        }
    }
}

/** Compact toggle pill used inside popovers (kept here so the flat outline token is shared). */
@Composable
internal fun ToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
    val bg = if (active) StudioColors.PanelElevated else StudioColors.Panel
    val border = if (active) StudioColors.TextMuted.copy(alpha = 0.5f) else StudioColors.Border
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(StudioTokens.FlatOutline, border, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) StudioColors.TextPrimary else StudioColors.TextMuted,
            maxLines = 1
        )
    }
}

/** Flat status dot used in compact readouts. */
@Composable
internal fun StatusDot(color: Color, sizeDp: Int = 7) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
    )
}
