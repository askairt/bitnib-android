package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.TouchApp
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
 * Edge-to-edge, bar-band cutout-aware top bar (44dp + top cutout inset).
 *
 * Landscape: brand + Undo/Redo + Fit + Cursor on the left, centered canvas telemetry badge,
 * and Frames ▾ (bottom Timeline dock), Sidebar, Preview, MCP pill + overflow on the right.
 * Portrait: brand + Undo/Redo + Frames on the left; Fit, Preview, Cursor, AI, MCP + overflow on
 * the right, split around a centered punch-hole camera rect.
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
    val barHeight = topBarHeight(cutout.topInsetPx, density)
    // Bar-band-aware insets: a side cutout that sits mid-edge (landscape) does NOT inset the
    // top bar, so its background and controls stay full-bleed from x = 0.
    val leftInsetDp = with(density) { gap.leftInsetPx.toDp() }
    val rightInsetDp = with(density) { gap.rightInsetPx.toDp() }
    val gapLeftDp = with(density) { gap.leftSafeWidthPx.toDp() }
    val gapRightStartDp = with(density) { gap.rightSafeStartPx.toDp() }
    // Portrait with a centered punch-hole: the right group starts after the camera rect.
    // Landscape: right group is wide enough to sit clear of the left group.
    val rightRegionStartDp = if (gap.hasCenterCutout) gapRightStartDp + 4.dp else leftInsetDp + 160.dp
    val rightRegionEndDp = if (gap.hasCenterCutout) 4.dp else rightInsetDp + 4.dp
    val showBrand = !gap.hasCenterCutout || gapLeftDp >= 118.dp
    val toggleTint = { on: Boolean -> if (on) StudioColors.TextPrimary else StudioColors.TextMuted }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(StudioColors.Panel)
    ) {
        // Left group: brand, Undo/Redo (+ Fit/Cursor in landscape, Frames in portrait).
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
            if (isWideWorkspace) {
                BarIconButton(
                    onClick = onFitCanvas,
                    icon = Icons.Default.FitScreen,
                    description = "Fit Canvas",
                    tint = StudioColors.TextPrimary
                )
                BarIconButton(
                    onClick = { vm.toggleVirtualCursor() },
                    icon = if (vm.canvasConfig.virtualCursor) Icons.Default.CenterFocusStrong else Icons.Default.TouchApp,
                    description = "Toggle Virtual Cursor",
                    tint = toggleTint(vm.canvasConfig.virtualCursor),
                    active = vm.canvasConfig.virtualCursor
                )
            } else {
                BarIconButton(
                    onClick = onToggleFrames,
                    icon = Icons.Default.Movie,
                    description = "Frames",
                    tint = toggleTint(vm.showTimelinePanel),
                    active = vm.showTimelinePanel,
                    compact = true
                )
            }
        }

        // Landscape center telemetry badge (hidden when a top cutout splits the bar).
        if (isWideWorkspace && !gap.hasCenterCutout) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    "${vm.spriteInfo.width}×${vm.spriteInfo.height}  (${vm.hoverX},${vm.hoverY})",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = StudioColors.TextMuted
                )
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
                        onClick = onToggleDockedPanel,
                        icon = Icons.AutoMirrored.Filled.ViewSidebar,
                        description = "Toggle Docked Panel",
                        tint = toggleTint(showDockedPanel),
                        active = showDockedPanel
                    )
                    BarIconButton(
                        onClick = { vm.toggleFloatingPreview() },
                        icon = Icons.Default.PlayCircleOutline,
                        description = "Toggle Live Preview",
                        tint = toggleTint(vm.showFloatingPreview),
                        active = vm.showFloatingPreview
                    )
                } else {
                    BarIconButton(
                        onClick = onFitCanvas,
                        icon = Icons.Default.FitScreen,
                        description = "Fit Canvas",
                        tint = StudioColors.TextPrimary,
                        compact = true
                    )
                    BarIconButton(
                        onClick = { vm.toggleFloatingPreview() },
                        icon = Icons.Default.PlayCircleOutline,
                        description = "Toggle Live Preview",
                        tint = toggleTint(vm.showFloatingPreview),
                        active = vm.showFloatingPreview,
                        compact = true
                    )
                    BarIconButton(
                        onClick = { vm.toggleVirtualCursor() },
                        icon = if (vm.canvasConfig.virtualCursor) Icons.Default.CenterFocusStrong else Icons.Default.TouchApp,
                        description = "Toggle Virtual Cursor",
                        tint = toggleTint(vm.canvasConfig.virtualCursor),
                        active = vm.canvasConfig.virtualCursor,
                        compact = true
                    )
                    BarIconButton(
                        onClick = onOpenAiChat,
                        icon = Icons.Default.AutoAwesome,
                        description = "AI Chat",
                        tint = StudioColors.AccentPrimary,
                        compact = true
                    )
                }

                // MCP Status Pill (extra gap so an active toggle's highlight never merges with it)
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
                            1.dp,
                            if (vm.mcpState.running) StudioColors.AccentMcp else StudioColors.Border,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onOpenMcp() }
                        .padding(horizontal = if (isWideWorkspace) 7.dp else 6.dp, vertical = if (isWideWorkspace) 4.dp else 3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (vm.mcpState.running) StudioColors.StatusOk else StudioColors.TextMuted)
                    )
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

/** Compact `Frames ▾` pill that toggles the bottom Timeline dock. */
@Composable
private fun BarFramesPill(active: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) StudioColors.PanelElevated else Color.Transparent)
            .border(
                1.dp,
                if (active) StudioColors.TextMuted.copy(alpha = 0.5f) else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(start = 6.dp, end = 3.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Icon(
            Icons.Default.Movie,
            contentDescription = null,
            tint = if (active) StudioColors.TextPrimary else StudioColors.TextMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(3.dp))
        Text(
            "Frames",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) StudioColors.TextPrimary else StudioColors.TextMuted
        )
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = "Frames timeline",
            tint = StudioColors.TextMuted,
            modifier = Modifier.size(15.dp)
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
                    1.dp,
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
