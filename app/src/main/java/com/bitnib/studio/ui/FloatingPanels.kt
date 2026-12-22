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
 * Low-profile floating pill bar centered near the top of the canvas workspace:
 * `View ▾ | Grid ▾ | Symmetry ▾`. Each pill opens a compact popover of neutral toggles, keeping
 * the primary accent color reserved for the active tool / frame / selection.
 */
@Composable
fun FloatingModifiersPillBar(
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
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
            .clip(RoundedCornerShape(16.dp))
            .background(StudioColors.Panel.copy(alpha = 0.94f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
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
