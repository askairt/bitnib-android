package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.canvas.CanvasTool
import kotlin.math.roundToInt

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
 * 56dp scrollable landscape tool rail inside the display-cutout safe area.
 *
 * The tool stack scrolls vertically and routes around a left-edge camera punch-hole by inserting
 * a spacer over the cutout band (`cutout.leftCutoutTopPx..leftCutoutBottomPx`). The rail footer
 * keeps the active colour swatch and brush-size indicator pinned with zero clipping; the top
 * `ALL` button toggles the expanded all-tools panel (`vm.showToolTray`).
 */
@Composable
fun VerticalToolRail(
    vm: StudioViewModel,
    cutout: CutoutMetrics,
    onOpenColorPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val hidePadTools = vm.canvasConfig.virtualCursor
    val visibleTools = StudioTools.filter { !(hidePadTools && it.tool in SmartCursorPadTools) }
    val headerDp = 34f
    val itemPitchDp = 42f

    // Cutout band relative to the rail top (rail starts directly under the 44dp top bar).
    val barHeightPx = with(density) {
        StudioTokens.TopBarLandscapeHeight.toPx().toInt() + cutout.topInsetPx
    }
    val bandTopDp = with(density) { (cutout.leftCutoutTopPx - barHeightPx).coerceAtLeast(0).toDp().value }
    val bandBottomDp = with(density) { (cutout.leftCutoutBottomPx - barHeightPx).coerceAtLeast(0).toDp().value }
    val bandHeightDp = if (cutout.leftCutoutBottomPx > cutout.leftCutoutTopPx && bandBottomDp > bandTopDp) {
        (bandBottomDp - bandTopDp) + 10f
    } else {
        0f
    }
    val spacerBeforeIndex = if (bandHeightDp > 0f) {
        ((bandTopDp - headerDp - 10f) / itemPitchDp).roundToInt().coerceAtLeast(0)
    } else {
        -1
    }

    Row(modifier = modifier.fillMaxHeight()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(StudioTokens.ToolRailWidth)
                .fillMaxHeight()
                .background(StudioColors.Panel)
                .border(StudioTokens.FlatOutline, StudioColors.Border)
        ) {
            // Top: expandable all-tools panel toggle.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerDp.dp)
                    .background(if (vm.showToolTray) StudioColors.PanelElevated else Color.Transparent)
                    .clickable { vm.toggleToolTray() }
            ) {
                Spacer(Modifier.height(3.dp))
                Icon(
                    Icons.Default.Apps,
                    contentDescription = "All tools panel",
                    tint = if (vm.showToolTray) StudioColors.AccentPrimary else StudioColors.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    "ALL",
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    color = if (vm.showToolTray) StudioColors.AccentPrimary else StudioColors.TextMuted
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(StudioTokens.FlatOutline)
                    .background(StudioColors.Border)
            )

            // Scrollable tool stack, routed around the camera cutout band when present.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 3.dp)
            ) {
                if (spacerBeforeIndex == 0 && bandHeightDp > 0f) {
                    Spacer(Modifier.height(bandHeightDp.dp))
                }
                visibleTools.forEachIndexed { index, spec ->
                    RailToolButton(
                        spec = spec,
                        active = vm.canvasConfig.tool == spec.tool,
                        onClick = { vm.selectTool(spec.tool) }
                    )
                    if (index == spacerBeforeIndex && bandHeightDp > 0f) {
                        Spacer(Modifier.height(bandHeightDp.dp))
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(StudioTokens.FlatOutline)
                    .background(StudioColors.Border)
            )
            // Footer: active colour swatch + brush-size indicator (pinned, never clipped).
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(vm.canvasConfig.colorArgb))
                        .border(2.dp, StudioColors.TextPrimary, RoundedCornerShape(6.dp))
                        .clickable { onOpenColorPicker() }
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioColors.PanelElevated)
                        .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                        .clickable { vm.setBrushSize(nextBrushSize(vm.canvasConfig.brushSize)) }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        "${vm.canvasConfig.brushSize}px",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = StudioColors.TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        // Optional expanded all-tools drawer (preserves the old floating tray layout).
        if (vm.showToolTray) {
            Spacer(Modifier.width(4.dp))
            ToolTrayPanel(
                vm = vm,
                onOpenColorPicker = onOpenColorPicker,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun RailToolButton(
    spec: ToolSpec,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp)
            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
            .background(if (active) StudioColors.AccentPrimary else Color.Transparent)
            .border(
                StudioTokens.FlatOutline,
                if (active) StudioColors.AccentPrimary else Color.Transparent,
                RoundedCornerShape(StudioTokens.CornerRadius)
            )
            .clickable { onClick() }
            .padding(vertical = 3.dp)
    ) {
        Icon(
            imageVector = spec.icon,
            contentDescription = spec.label,
            tint = if (active) Color.White else StudioColors.TextPrimary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            spec.label,
            fontSize = 8.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) Color.White else StudioColors.TextMuted,
            maxLines = 1
        )
    }
}

/** Expanded all-tools panel toggled from the rail's `ALL` header button. */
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
            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(StudioTokens.CornerRadius))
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                .background(StudioColors.PanelElevated)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(StudioTokens.CornerRadius))
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(vm.canvasConfig.colorArgb))
                    .border(2.dp, StudioColors.TextPrimary, RoundedCornerShape(6.dp))
                    .clickable { onOpenColorPicker() }
            )
            Spacer(Modifier.weight(1f))
            Box(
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
