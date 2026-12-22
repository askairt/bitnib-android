package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp

/**
 * Blender-style bottom Timeline dock. Docked to the workspace column (so the right sidebar stays
 * full height) and hidden by default; toggled from `Frames ▾` in the top bar.
 *
 * Compact strip (header + frame chips + active-layer row) by default: 140dp on short landscape
 * screens, 170dp on tall portrait screens. Drag the top grip pill up past 208dp to swap in the
 * full cel-matrix detail ([TimelineLayersContent]); double-tap the grip to reset the height.
 */
@Composable
internal fun DockedTimelinePanel(
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp / StudioColors.uiScale
    // Compact/expanded mode is persisted (vm.timelineExpanded) and flipped by the drag handle
    // when the height crosses the 208dp threshold.
    val expandedDetail = vm.timelineExpanded
    val defaultHeightDp = if (expandedDetail) {
        if (screenHeightDp >= 700f) 250f else 225f
    } else {
        if (screenHeightDp >= 700f) 170f else 140f
    }
    val minHeightDp = 112f
    val maxHeightDp = maxOf(minHeightDp, screenHeightDp * 0.58f)
    val heightDp = (if (vm.timelinePanelHeightDp > 0f) vm.timelinePanelHeightDp else defaultHeightDp)
        .coerceIn(minHeightDp, maxHeightDp)
    val latestHeightDp by rememberUpdatedState(heightDp)
    var resizing by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .height(heightDp.dp)
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
    ) {
        // Top drag handle: drag up/down to grow or shrink the timeline; double-tap resets.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .background(if (resizing) StudioColors.AccentPrimary.copy(alpha = 0.14f) else Color.Transparent)
                .pointerInput(minHeightDp, maxHeightDp) {
                    detectDragGestures(
                        onDragStart = { resizing = true },
                        onDragEnd = { resizing = false },
                        onDragCancel = { resizing = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val current = if (vm.timelinePanelHeightDp > 0f) vm.timelinePanelHeightDp else latestHeightDp
                            val next = (current - dragAmount.y / density.density).coerceIn(minHeightDp, maxHeightDp)
                            vm.setTimelinePanelHeight(next)
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { vm.resetTimelinePanelHeight() })
                }
                .semantics { contentDescription = "Resize timeline panel" }
        ) {
            // Subtle grip pill affordance.
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (resizing) StudioColors.AccentPrimary else StudioColors.TextMuted.copy(alpha = 0.55f)
                    )
            )
        }
        if (expandedDetail) {
            TimelineLayersContent(
                vm = vm,
                onDone = { vm.closeTimelinePanel() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
            )
        } else {
            TimelineCompactStrip(
                vm = vm,
                onDone = { vm.closeTimelinePanel() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}
