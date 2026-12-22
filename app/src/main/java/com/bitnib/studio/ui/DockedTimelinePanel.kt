package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** FPS presets offered by the timeline strip's FPS dropdown. */
private val TimelineFpsPresets = listOf(6, 8, 12, 24, 30)

/**
 * Collapsible Timeline drawer that sits directly under the top bar (landscape) or context strip
 * (portrait).
 *
 * Compact: a fixed 44dp strip with drag grip, play/pause, Ghost toggle, FPS dropdown, compact
 * frame chips, add/duplicate frame, expand and close buttons. Expanded: the same strip plus the
 * full cel-matrix [TimelineLayersContent] below it; its height is persisted (`timeline_expanded`
 * + `timeline_panel_height_dp`). Dragging the grip past the 208dp threshold expands or collapses,
 * double-tapping the grip resets the height.
 */
@Composable
internal fun DockedTimelinePanel(
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp / StudioColors.uiScale
    val expanded = vm.timelineExpanded
    val defaultExpandedDp = if (screenHeightDp >= 700f) 250f else 225f
    val maxHeightDp = maxOf(208f, screenHeightDp * 0.58f)
    val expandedHeightDp = (if (vm.timelinePanelHeightDp >= 208f) vm.timelinePanelHeightDp else defaultExpandedDp)
        .coerceIn(208f, maxHeightDp)
    val panelHeightDp = if (expanded) expandedHeightDp else StudioTokens.TimelineStripHeight.value
    val latestExpandedHeightDp by rememberUpdatedState(expandedHeightDp)
    var resizing by remember { mutableStateOf(false) }

    val info = vm.spriteInfo
    val ghostLabel = when (vm.canvasConfig.onionMode) {
        1 -> "Ghost:Prev"
        2 -> "Ghost:Both"
        else -> "Ghost:Off"
    }
    val activeDurMs = info.frames.getOrNull(info.activeFrame)?.durationMs ?: 100
    val currentFps = (1000 / activeDurMs.coerceAtLeast(1)).coerceIn(1, 60)
    val frameScroll = rememberScrollState()
    LaunchedEffect(info.activeFrame) {
        runCatching { frameScroll.animateScrollTo(info.activeFrame * 52) }
    }
    val applyFps: (Int) -> Unit = { fps ->
        val dur = (1000 / fps).coerceAtLeast(20)
        info.frames.forEach { frame -> vm.setFrameDuration(frame.index, dur) }
    }

    Column(
        modifier = modifier
            .height(panelHeightDp.dp)
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border)
    ) {
        // 44dp strip directly under the chrome.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(StudioTokens.TimelineStripHeight)
                .background(StudioColors.Panel)
                .padding(horizontal = 4.dp)
        ) {
            // Drag grip: drag up/down to grow/shrink or expand/collapse; double-tap resets.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(20.dp)
                    .fillMaxHeight()
                    .pointerInput(maxHeightDp) {
                        detectDragGestures(
                            onDragStart = { resizing = true },
                            onDragEnd = { resizing = false },
                            onDragCancel = { resizing = false },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val current = if (vm.timelineExpanded) latestExpandedHeightDp else StudioTokens.TimelineStripHeight.value
                                val next = (current - dragAmount.y / density.density).coerceIn(120f, maxHeightDp)
                                vm.setTimelinePanelHeight(next)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { vm.resetTimelinePanelHeight() })
                    }
                    .semantics { contentDescription = "Resize timeline panel" }
            ) {
                Icon(
                    Icons.Default.DragIndicator,
                    contentDescription = null,
                    tint = if (resizing) StudioColors.AccentPrimary else StudioColors.TextMuted.copy(alpha = 0.7f),
                    modifier = Modifier.size(15.dp)
                )
            }

            IconButton(onClick = { vm.togglePlayback() }, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            QuickTogglePill(ghostLabel, vm.canvasConfig.onionMode > 0) { vm.cycleOnionMode() }

            ModifierDropdownPill("${currentFps} FPS", false, compact = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TimelineFpsPresets.forEach { fps ->
                        QuickTogglePill("${fps}F", currentFps == fps) { applyFps(fps) }
                    }
                }
            }

            // Compact frame chips (active frame uses AccentPrimary).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(frameScroll)
                    .padding(horizontal = 2.dp)
            ) {
                info.frames.forEach { frame ->
                    val active = frame.index == info.activeFrame
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                            .background(if (active) StudioColors.AccentPrimary else StudioColors.PanelElevated)
                            .border(
                                StudioTokens.FlatOutline,
                                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                                RoundedCornerShape(StudioTokens.CornerRadius)
                            )
                            .clickable { vm.selectFrame(frame.index) }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "F${frame.index + 1}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else StudioColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            IconButton(onClick = { vm.addFrame(copyActive = false) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Add blank frame", modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { vm.addFrame(copyActive = true) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate frame", modifier = Modifier.size(15.dp))
            }
            IconButton(
                onClick = {
                    if (expanded) vm.setTimelinePanelHeight(140f)
                    else vm.setTimelinePanelHeight(defaultExpandedDp)
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.OpenInFull,
                    contentDescription = if (expanded) "Collapse timeline" else "Expand timeline",
                    tint = StudioColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = { vm.closeTimelinePanel() }, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Close timeline",
                    tint = StudioColors.TextMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(StudioTokens.FlatOutline)
                    .background(StudioColors.Border)
            )
            TimelineLayersContent(
                vm = vm,
                onDone = { vm.setTimelinePanelHeight(140f) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                showCollapseButton = false
            )
        }
    }
}
