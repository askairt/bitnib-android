package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.canvas.CanvasTool

internal data class ToolSpec(
    val tool: CanvasTool,
    val label: String,
    val icon: ImageVector
)

internal val StudioTools: List<ToolSpec> = listOf(
    ToolSpec(CanvasTool.PENCIL, "Draw", Icons.Default.Brush),
    ToolSpec(CanvasTool.ERASER, "Erase", Icons.Default.AutoFixHigh),
    ToolSpec(CanvasTool.EYEDROPPER, "Pick", Icons.Default.Colorize),
    ToolSpec(CanvasTool.BUCKET, "Fill", Icons.Default.FormatColorFill),
    ToolSpec(CanvasTool.LINE, "Line", Icons.AutoMirrored.Filled.ShowChart),
    ToolSpec(CanvasTool.RECT, "Rect", Icons.Default.CropSquare),
    ToolSpec(CanvasTool.ELLIPSE, "Oval", Icons.Default.Circle),
    ToolSpec(CanvasTool.SHADING, "Shade", Icons.Default.Gradient),
    ToolSpec(CanvasTool.DITHER, "Dither", Icons.Default.GridOn),
    ToolSpec(CanvasTool.SELECT, "Select", Icons.Default.SelectAll),
    ToolSpec(CanvasTool.WAND, "Wand", Icons.Default.AutoAwesome),
    ToolSpec(CanvasTool.LASSO, "Lasso", Icons.Default.Gesture),
    ToolSpec(CanvasTool.STAMP, "Stamp", Icons.Default.ContentPaste)
)

/**
 * Tools already covered by the floating pad's momentary buttons while Smart Cursor is active.
 * Draw (Pencil) always stays in the list: the pad's DRAW button uses the ACTIVE tool, so the
 * user must be able to switch back to Pencil after picking another tool.
 */
internal val SmartCursorPadTools: Set<CanvasTool> = setOf(
    CanvasTool.ERASER,
    CanvasTool.EYEDROPPER
)

internal fun nextBrushSize(current: Int): Int = when (current) {
    1 -> 2
    2 -> 3
    3 -> 5
    else -> 1
}

/**
 * Landscape floating left sidebar: a compact TOOLS folder pinned to the canvas' top-left corner.
 * Collapsed, it is one small card; tapping it drops the full tool panel out to the right
 * (3-column grid + colour/brush footer). The Studio menu sheet opens as a left-side drawer.
 */
@Composable
fun FloatingToolTray(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val open = vm.showToolTray
    val hidePadTools = vm.canvasConfig.virtualCursor
    val visibleTools = StudioTools.filter { !(hidePadTools && it.tool in SmartCursorPadTools) }

    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // TOOLS folder button: always visible, toggles the expanded tool panel.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier
                    .width(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioColors.Panel.copy(alpha = 0.96f))
                    .border(
                        StudioTokens.FlatOutline,
                        if (open) StudioColors.AccentPrimary else StudioColors.Border,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { vm.toggleToolTray() }
                    .padding(vertical = 6.dp)
            ) {
                Icon(
                    Icons.Default.Build,
                    contentDescription = "Tools folder",
                    tint = if (open) StudioColors.AccentPrimary else StudioColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    "TOOLS",
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    color = if (open) StudioColors.AccentPrimary else StudioColors.TextMuted
                )
                Icon(
                    if (open) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = StudioColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        if (open) {
            Spacer(Modifier.width(4.dp))
            ToolTrayPanel(vm = vm, onOpenColorPicker = onOpenColorPicker)
        }
    }
}

/** Expanded all-tools panel dropped out to the right of the floating TOOLS folder. */
@Composable
private fun ToolTrayPanel(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hidePadTools = vm.canvasConfig.virtualCursor
    val visibleTools = StudioTools.filter { !(hidePadTools && it.tool in SmartCursorPadTools) }
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .width(184.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.97f))
            .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            visibleTools.chunked(3).forEach { rowTools ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowTools.forEach { spec ->
                        ToolTrayButton(
                            spec = spec,
                            active = vm.canvasConfig.tool == spec.tool,
                            onClick = { vm.selectTool(spec.tool) }
                        )
                    }
                    repeat(3 - rowTools.size) {
                        Spacer(Modifier.width(54.dp))
                    }
                }
            }
        }

        // Footer: active colour swatch + brush-size cycler.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(StudioColors.PanelElevated)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(vm.canvasConfig.colorArgb))
                    .border(2.dp, StudioColors.TextPrimary, RoundedCornerShape(6.dp))
                    .clickable { onOpenColorPicker() }
            )
            Spacer(Modifier.weight(1f))
            androidx.compose.foundation.layout.Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.Panel)
                    .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                    .clickable { vm.setBrushSize(nextBrushSize(vm.canvasConfig.brushSize)) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    "${vm.canvasConfig.brushSize}px",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = StudioColors.TextPrimary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ToolTrayButton(
    spec: ToolSpec,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.18f) else Color.Transparent)
            .border(
                StudioTokens.FlatOutline,
                if (active) StudioColors.AccentPrimary else Color.Transparent,
                RoundedCornerShape(StudioTokens.CornerRadius)
            )
            .clickable { onClick() }
            .padding(vertical = 5.dp)
    ) {
        Icon(
            imageVector = spec.icon,
            contentDescription = spec.label,
            tint = if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary,
            modifier = Modifier.size(17.dp)
        )
        Text(
            spec.label,
            fontSize = 8.5.sp,
            maxLines = 1,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted
        )
    }
}
