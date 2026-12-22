package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

/**
 * Edge-to-edge, cutout-aware top bar.
 *
 * Landscape (44dp): brand, Undo/Redo, left-side canvas readout pill, centered
 * `View / Grid / Sym ▾` popover, then Frames ▾, Preview, sidebar toggle, MCP pill + overflow.
 * Portrait (48dp): brand, Undo/Redo, AI, MCP pill + overflow; canvas modifiers and Frames move to
 * the 36dp [PortraitContextStrip] below the bar.
 */
@Composable
internal fun TopStudioBar(
    vm: StudioViewModel,
    isWideWorkspace: Boolean,
    showDockedPanel: Boolean,
    cutout: CutoutMetrics,
    onToggleFrames: () -> Unit,
    onToggleDockedPanel: () -> Unit,
    onFitCanvas: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenAiChat: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val density = LocalDensity.current
    val gap = cutout.topBarGap
    val baseHeight = if (isWideWorkspace) StudioTokens.TopBarLandscapeHeight else StudioTokens.TopBarPortraitHeight
    val barHeight = topBarHeight(cutout.topInsetPx, density, baseHeight)
    val leftInsetDp = with(density) { gap.leftInsetPx.toDp() }
    val rightInsetDp = with(density) { gap.rightInsetPx.toDp() }
    val gapLeftDp = with(density) { gap.leftSafeWidthPx.toDp() }
    val gapRightStartDp = with(density) { gap.rightSafeStartPx.toDp() }
    val rightRegionStartDp = if (gap.hasCenterCutout) gapRightStartDp + 4.dp else leftInsetDp + if (isWideWorkspace) 130.dp else 118.dp
    val rightRegionEndDp = if (gap.hasCenterCutout) 4.dp else rightInsetDp + 4.dp
    val showBrand = !gap.hasCenterCutout || gapLeftDp >= 118.dp
    val toggleTint = { on: Boolean -> if (on) StudioColors.TextPrimary else StudioColors.TextMuted }
    val cfg = vm.canvasConfig
    val viewActive = cfg.pixelPerfect || cfg.tiled || cfg.tilePreview3x3 || cfg.onionMode > 0 ||
        cfg.showGrid || cfg.tileGridSize > 0 || cfg.virtualCursor || vm.showFloatingPreview
    val symActive = cfg.symmetryH || cfg.symmetryV

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border)
    ) {
        // Left group: brand + Undo/Redo.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = leftInsetDp + 4.dp)
        ) {
            if (showBrand) {
                Text(
                    "Bitnib",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = StudioColors.TextPrimary,
                    modifier = Modifier.padding(start = 4.dp, end = 2.dp)
                )
            }
            BarIconButton(
                onClick = { vm.undo() },
                enabled = vm.canUndo,
                icon = Icons.AutoMirrored.Filled.Undo,
                description = "Undo",
                tint = if (vm.canUndo) StudioColors.TextPrimary else StudioColors.TextMuted,
                compact = !isWideWorkspace
            )
            BarIconButton(
                onClick = { vm.redo() },
                enabled = vm.canRedo,
                icon = Icons.AutoMirrored.Filled.Redo,
                description = "Redo",
                tint = if (vm.canRedo) StudioColors.TextPrimary else StudioColors.TextMuted,
                compact = !isWideWorkspace
            )
            // Landscape: canvas size + cursor coordinates sit on the left beside Undo/Redo.
            if (isWideWorkspace) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioColors.PanelElevated)
                        .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(
                        "${vm.spriteInfo.width}×${vm.spriteInfo.height} (${vm.hoverX},${vm.hoverY})",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Landscape center: single-line consolidated View / Grid / Sym popover (vertically centered).
        if (isWideWorkspace && !gap.hasCenterCutout) {
            ModifierDropdownPill(
                label = "View / Grid / Sym",
                active = viewActive || symActive,
                modifier = Modifier.align(Alignment.Center)
            ) {
                ViewGridSymPopoverContent(vm = vm, onFitCanvas = onFitCanvas)
            }
        }

        // Right group (scrollable when space is tight).
        Box(
            contentAlignment = Alignment.CenterEnd,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth()
                .padding(start = rightRegionStartDp, end = rightRegionEndDp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isWideWorkspace) 4.dp else 2.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                if (isWideWorkspace) {
                    BarFramesPill(active = vm.showTimelinePanel, onClick = onToggleFrames)
                    BarIconButton(
                        onClick = { vm.toggleFloatingPreview() },
                        icon = Icons.Default.PlayCircleOutline,
                        description = "Toggle Live Preview",
                        tint = toggleTint(vm.showFloatingPreview),
                        active = vm.showFloatingPreview
                    )
                    BarIconButton(
                        onClick = onToggleDockedPanel,
                        icon = Icons.AutoMirrored.Filled.ViewSidebar,
                        description = "Toggle Docked Panel",
                        tint = toggleTint(showDockedPanel),
                        active = showDockedPanel
                    )
                } else {
                    BarIconButton(
                        onClick = onOpenAiChat,
                        icon = Icons.Default.AutoAwesome,
                        description = "AI Chat",
                        tint = StudioColors.AccentPrimary,
                        compact = true
                    )
                }

                // MCP Status Pill
                Spacer(Modifier.width(if (isWideWorkspace) 3.dp else 2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (vm.mcpState.running) StudioColors.AccentMcp.copy(alpha = 0.2f)
                            else StudioColors.PanelElevated
                        )
                        .border(
                            StudioTokens.FlatOutline,
                            if (vm.mcpState.running) StudioColors.AccentMcp else StudioColors.Border,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onOpenMcp() }
                        .padding(horizontal = if (isWideWorkspace) 7.dp else 6.dp, vertical = if (isWideWorkspace) 4.dp else 3.dp)
                ) {
                    StatusDot(if (vm.mcpState.running) StudioColors.StatusOk else StudioColors.TextMuted, 7)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "MCP",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (vm.mcpState.running) StudioColors.AccentMcp else StudioColors.TextMuted
                    )
                }

                BarIconButton(
                    onClick = onOpenMenu,
                    icon = Icons.Default.MoreVert,
                    description = "Menu",
                    tint = StudioColors.TextPrimary,
                    compact = !isWideWorkspace
                )
            }
        }
    }
}

/**
 * Portrait-only 36dp context strip: canvas readout, `View/Grid ▾`, `Sym ▾`, `Frames ▾` and the
 * brush-size pill. Scrolls horizontally instead of clipping on narrow screens.
 */
@Composable
internal fun PortraitContextStrip(
    vm: StudioViewModel,
    onToggleFrames: () -> Unit,
    onFitCanvas: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = vm.canvasConfig
    val viewGridActive = cfg.pixelPerfect || cfg.tiled || cfg.tilePreview3x3 || cfg.onionMode > 0 ||
        cfg.showGrid || cfg.tileGridSize > 0 || cfg.virtualCursor || vm.showFloatingPreview
    val symActive = cfg.symmetryH || cfg.symmetryV
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(StudioTokens.ContextStripHeight)
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp)
    ) {
        Text(
            "${vm.spriteInfo.width}×${vm.spriteInfo.height} (${vm.hoverX},${vm.hoverY})",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.padding(end = 2.dp)
        )
        ModifierDropdownPill("View/Grid", viewGridActive, compact = true) {
            ViewGridPopoverContent(vm = vm, onFitCanvas = onFitCanvas)
        }
        ModifierDropdownPill("Sym", symActive, compact = true) {
            SymPopoverContent(vm = vm)
        }
        BarFramesPill(active = vm.showTimelinePanel, onClick = onToggleFrames, compact = true)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                .background(if (vm.showFloatingPreview) StudioColors.PanelElevated else Color.Transparent)
                .border(
                    StudioTokens.FlatOutline,
                    if (vm.showFloatingPreview) StudioColors.AccentMcp else StudioColors.Border,
                    RoundedCornerShape(StudioTokens.CornerRadius)
                )
                .clickable { vm.toggleFloatingPreview() }
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                "Preview",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (vm.showFloatingPreview) StudioColors.TextPrimary else StudioColors.TextMuted,
                maxLines = 1
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                .background(StudioColors.PanelElevated)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(StudioTokens.CornerRadius))
                .clickable { vm.setBrushSize(nextBrushSize(vm.canvasConfig.brushSize)) }
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                "${cfg.brushSize}px",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

/** Compact `Frames ▾` pill that toggles the Timeline strip under the top bar. */
@Composable
private fun BarFramesPill(active: Boolean, onClick: () -> Unit, compact: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
            .background(if (active) StudioColors.PanelElevated else Color.Transparent)
            .border(
                StudioTokens.FlatOutline,
                if (active) StudioColors.TextMuted.copy(alpha = 0.5f) else Color.Transparent,
                RoundedCornerShape(StudioTokens.CornerRadius)
            )
            .clickable { onClick() }
            .padding(
                start = if (compact) 5.dp else 6.dp,
                end = 2.dp,
                top = if (compact) 2.dp else 4.dp,
                bottom = if (compact) 2.dp else 4.dp
            )
    ) {
        Icon(
            Icons.Default.Movie,
            contentDescription = null,
            tint = if (active) StudioColors.TextPrimary else StudioColors.TextMuted,
            modifier = Modifier.size(if (compact) 14.dp else 16.dp)
        )
        Spacer(Modifier.width(3.dp))
        Text(
            "Frames",
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) StudioColors.TextPrimary else StudioColors.TextMuted,
            maxLines = 1
        )
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = "Frames timeline",
            tint = StudioColors.TextMuted,
            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
        )
    }
}

@Composable
internal fun BarIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
    tint: Color,
    enabled: Boolean = true,
    active: Boolean = false,
    compact: Boolean = false
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(if (compact) 28.dp else 32.dp)
    ) {
        // Active highlight is an inset pill around the icon so adjacent toggles never overlap.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(if (compact) 22.dp else 26.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (active) StudioColors.PanelElevated else Color.Transparent)
                .border(
                    StudioTokens.FlatOutline,
                    if (active) StudioColors.TextMuted.copy(alpha = 0.5f) else Color.Transparent,
                    RoundedCornerShape(7.dp)
                )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(if (compact) 15.dp else 17.dp)
            )
        }
    }
}
