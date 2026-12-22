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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.engine.LayerInfo

private data class DisplayLayerRow(
    val layer: LayerInfo,
    val ancestorHidden: Boolean,
    val ancestorLocked: Boolean
)

private fun buildDisplayLayers(layers: List<LayerInfo>): List<DisplayLayerRow> {
    if (layers.isEmpty()) return emptyList()
    val out = ArrayList<DisplayLayerRow>(layers.size)

    fun walk(start: Int, end: Int, parentHidden: Boolean, parentLocked: Boolean) {
        val blocks = ArrayList<Pair<Int, Int>>()
        var i = start
        while (i < end) {
            var blockEnd = i + 1
            if (layers[i].isGroup) {
                val gLevel = layers[i].childLevel
                while (blockEnd < end && layers[blockEnd].childLevel > gLevel) {
                    blockEnd++
                }
            }
            blocks.add(i to blockEnd)
            i = blockEnd
        }
        for (b in blocks.lastIndex downTo 0) {
            val (s, e) = blocks[b]
            val l = layers[s]
            out.add(DisplayLayerRow(l, parentHidden, parentLocked))
            if (l.isGroup && !l.collapsed && s + 1 < e) {
                walk(
                    start = s + 1,
                    end = e,
                    parentHidden = parentHidden || !l.visible,
                    parentLocked = parentLocked || l.locked
                )
            }
        }
    }

    walk(0, layers.size, parentHidden = false, parentLocked = false)
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineLayersSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        TimelineLayersContent(
            vm = vm,
            onDone = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

/**
 * Reusable Timeline & Layers detail (cel matrix, layer list, tags, playback). Hosted in the modal
 * sheet wrapper and in the bottom-docked, vertically resizable timeline panel.
 */
@Composable
fun TimelineLayersContent(
    vm: StudioViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    showCollapseButton: Boolean = true
) {
    val info = vm.spriteInfo
    val activeLayerObj = info.layers.getOrNull(info.activeLayer)
    val activeFrameObj = info.frames.getOrNull(info.activeFrame)
    val celMap = remember(info.cels) { info.cels.associateBy { it.layer to it.frame } }
    val activeCel = celMap[info.activeLayer to info.activeFrame]
    val matrixHScroll = rememberScrollState()

    var renamingLayerIndex by remember { mutableStateOf<Int?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var showNestMenu by remember { mutableStateOf(false) }
    val fps = (1000 / (activeFrameObj?.durationMs ?: 100).coerceAtLeast(1)).coerceIn(1, 60)

    val blendModes = listOf(
        0 to "Normal",
        1 to "Multiply",
        2 to "Screen",
        3 to "Overlay",
        4 to "Darken",
        5 to "Lighten",
        14 to "Add"
    )

        Column(
            modifier = modifier.verticalScroll(rememberScrollState())
        ) {
            // Header: Frames & Layers + Quick Playback / Ghost / Add Frame
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            "Animation Timeline",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            "${info.frameCount} Frames · $fps FPS · ${info.layerCount} Layers",
                            fontSize = 10.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ModifierDropdownPill("$fps FPS", false, compact = true) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(6, 8, 12, 24, 30).forEach { f ->
                                QuickTogglePill("${f}F", fps == f) {
                                    val dur = (1000 / f).coerceAtLeast(20)
                                    info.frames.forEach { fr -> vm.setFrameDuration(fr.index, dur) }
                                }
                            }
                        }
                    }
                    FilterChip(
                        selected = vm.canvasConfig.onionMode > 0,
                        onClick = { vm.cycleOnionMode() },
                        label = {
                            Text(
                                when (vm.canvasConfig.onionMode) {
                                    1 -> "Ghost"
                                    2 -> "Onion"
                                    else -> "Ghost:Off"
                                },
                                fontSize = 11.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioColors.AccentMcp.copy(alpha = 0.25f),
                            selectedLabelColor = StudioColors.AccentMcp
                        )
                    )
                    IconButton(onClick = { vm.togglePlayback() }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = StudioColors.AccentPrimary
                        )
                    }
                    IconButton(onClick = { vm.addFrame(copyActive = false) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "Add blank frame")
                    }
                    IconButton(onClick = { vm.addFrame(copyActive = true) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate frame", modifier = Modifier.size(18.dp))
                    }
                    if (showCollapseButton) {
                        IconButton(onClick = onDone, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = "Collapse timeline",
                                tint = StudioColors.TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Compact Layer x Frame Cel Matrix (pinned left layer controls + synced horizontal frame scroll)
            val displayRows = remember(info.layers) { buildDisplayLayers(info.layers) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.Bg)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                    .padding(6.dp)
            ) {
                // Pinned Left Column: Header + Layers
                Column(modifier = Modifier.width(148.dp)) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            "Layer \\ Frame",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = StudioColors.TextMuted
                        )
                    }
                    displayRows.forEach { row ->
                        val layer = row.layer
                        val isLayerActive = layer.index == info.activeLayer
                        val effectiveVis = layer.visible && !row.ancestorHidden
                        val effectiveLock = layer.locked || row.ancestorLocked
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .padding(vertical = 1.dp)
                                .padding(start = (layer.childLevel.coerceAtMost(4) * 8).dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        isLayerActive -> StudioColors.AccentPrimary.copy(alpha = 0.16f)
                                        layer.isGroup -> StudioColors.Panel
                                        else -> StudioColors.PanelElevated
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (isLayerActive) StudioColors.AccentPrimary else StudioColors.Border,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { vm.selectLayer(layer.index) }
                                .padding(horizontal = 4.dp)
                        ) {
                            if (layer.isGroup) {
                                Icon(
                                    imageVector = if (layer.collapsed) {
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight
                                    } else {
                                        Icons.Default.KeyboardArrowDown
                                    },
                                    contentDescription = if (layer.collapsed) "Expand group" else "Collapse group",
                                    tint = StudioColors.AccentMcp,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { vm.toggleLayerCollapsed(layer.index) }
                                )
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = StudioColors.AccentMcp,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                            }
                            Icon(
                                imageVector = if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = when {
                                    effectiveVis -> StudioColors.TextPrimary
                                    layer.visible && row.ancestorHidden -> StudioColors.TextMuted.copy(alpha = 0.45f)
                                    else -> StudioColors.TextMuted
                                },
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { vm.toggleLayerVisibility(layer.index) }
                            )
                            Spacer(Modifier.width(3.dp))
                            Icon(
                                imageVector = if (effectiveLock) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = "Toggle lock",
                                tint = when {
                                    layer.locked -> StudioColors.AccentPrimary
                                    row.ancestorLocked -> StudioColors.AccentPrimary.copy(alpha = 0.45f)
                                    else -> StudioColors.TextMuted
                                },
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { vm.toggleLayerLocked(layer.index) }
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = layer.name,
                                fontSize = 11.sp,
                                fontWeight = if (isLayerActive || layer.isGroup) FontWeight.Bold else FontWeight.Medium,
                                color = if (isLayerActive) StudioColors.TextPrimary else StudioColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(6.dp))

                // Horizontally Scrollable Frame Columns
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(matrixHScroll)
                ) {
                    // Frame Column Headers
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        info.frames.forEach { frame ->
                            val isFrameActive = frame.index == info.activeFrame
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (isFrameActive) StudioColors.AccentPrimary.copy(alpha = 0.2f)
                                        else StudioColors.Panel
                                    )
                                    .clickable { vm.selectFrame(frame.index) }
                            ) {
                                Text(
                                    text = "F${frame.index + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = if (isFrameActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isFrameActive) StudioColors.AccentPrimary else StudioColors.TextMuted
                                )
                            }
                        }
                    }

                    // Layer x Frame Cells
                    displayRows.forEach { row ->
                        val layer = row.layer
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(34.dp)
                        ) {
                            info.frames.forEach { frame ->
                                val isActiveCell = layer.index == info.activeLayer && frame.index == info.activeFrame
                                val cel = celMap[layer.index to frame.index]
                                val isLinked = (cel?.linkedFrame ?: -1) >= 0
                                val hasPixels = cel?.hasPixels == true

                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(width = 34.dp, height = 30.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            when {
                                                layer.isGroup -> if (isActiveCell) {
                                                    StudioColors.AccentMcp.copy(alpha = 0.16f)
                                                } else {
                                                    StudioColors.Panel
                                                }
                                                isActiveCell -> StudioColors.AccentPrimary.copy(alpha = 0.24f)
                                                isLinked -> StudioColors.AccentMcp.copy(alpha = 0.14f)
                                                else -> StudioColors.PanelElevated
                                            }
                                        )
                                        .border(
                                            width = if (isActiveCell) 1.5.dp else 1.dp,
                                            color = when {
                                                layer.isGroup -> if (isActiveCell) {
                                                    StudioColors.AccentMcp
                                                } else {
                                                    StudioColors.Border.copy(alpha = 0.5f)
                                                }
                                                isActiveCell -> StudioColors.AccentPrimary
                                                isLinked -> StudioColors.AccentMcp.copy(alpha = 0.7f)
                                                else -> StudioColors.Border
                                            },
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable { vm.selectLayerFrame(layer.index, frame.index) }
                                ) {
                                    when {
                                        layer.isGroup -> Box(
                                            modifier = Modifier
                                                .width(12.dp)
                                                .height(2.dp)
                                                .background(StudioColors.AccentMcp.copy(alpha = 0.45f))
                                        )
                                        isLinked -> Icon(
                                            imageVector = Icons.Default.Link,
                                            contentDescription = "Linked cel",
                                            tint = StudioColors.AccentMcp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        hasPixels -> Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isActiveCell) StudioColors.AccentPrimary
                                                    else StudioColors.TextPrimary
                                                )
                                        )
                                        else -> Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .border(1.2.dp, StudioColors.TextMuted.copy(alpha = 0.6f), CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Active Cel Action Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Cel L${info.activeLayer + 1}·F${info.activeFrame + 1}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = StudioColors.TextMuted
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                ) {
                    if (activeLayerObj?.isGroup != true) {
                        QuickTogglePill("Copy Cel", false) {
                            vm.copyCel(info.activeFrame, info.activeLayer)
                        }
                        if (vm.hasCopiedCel) {
                            QuickTogglePill("Paste Cel", true) {
                                vm.pasteCel(info.activeFrame, info.activeLayer)
                            }
                        }
                        QuickTogglePill("Clear", false) {
                            vm.clearCel(info.activeFrame, info.activeLayer)
                        }
                        if (info.activeFrame > 0 && (activeCel?.linkedFrame ?: -1) < 0) {
                            QuickTogglePill("Link Prev", false) {
                                vm.linkCel(info.activeFrame - 1, info.activeFrame, info.activeLayer)
                            }
                        }
                        if ((activeCel?.linkedFrame ?: -1) >= 0) {
                            QuickTogglePill("Unlink", true) {
                                vm.unlinkCel(info.activeFrame, info.activeLayer)
                            }
                        }
                    }
                    if (info.frameCount > 1) {
                        QuickTogglePill("Del Frame", false) {
                            vm.deleteFrame(info.activeFrame)
                        }
                    }
                }
            }

            // Frame Duration + Reorder + Tags Header
            if (activeFrameObj != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "F${activeFrameObj.index + 1}: ${activeFrameObj.durationMs}ms",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                    ) {
                        if (info.frameCount > 1) {
                            if (activeFrameObj.index > 0) {
                                QuickTogglePill("← Move", false) {
                                    vm.moveFrame(activeFrameObj.index, -1)
                                }
                            }
                            if (activeFrameObj.index < info.frameCount - 1) {
                                QuickTogglePill("Move →", false) {
                                    vm.moveFrame(activeFrameObj.index, +1)
                                }
                            }
                        }
                        QuickTogglePill("-20ms", false) {
                            vm.setFrameDuration(activeFrameObj.index, (activeFrameObj.durationMs - 20).coerceAtLeast(20))
                        }
                        QuickTogglePill("+20ms", false) {
                            vm.setFrameDuration(activeFrameObj.index, (activeFrameObj.durationMs + 20).coerceAtMost(5000))
                        }
                        QuickTogglePill("+ Tag", false) {
                            showAddTagDialog = true
                        }
                    }
                }
            }

            if (info.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(info.tags.indices.toList()) { ti ->
                        val t = info.tags[ti]
                        val selectedTag = vm.activeTagIndex == ti
                        val dirGlyph = when (t.direction) {
                            1 -> "←"
                            2 -> "↔"
                            else -> "→"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (selectedTag) StudioColors.AccentMcp.copy(alpha = 0.28f)
                                    else StudioColors.PanelElevated
                                )
                                .border(
                                    1.dp,
                                    if (selectedTag) StudioColors.AccentMcp else StudioColors.Border,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { vm.selectPlaybackTag(ti) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "${t.name} F${t.fromFrame + 1}–F${t.toFrame + 1} $dirGlyph",
                                fontSize = 11.sp,
                                fontWeight = if (selectedTag) FontWeight.Bold else FontWeight.Medium,
                                color = if (selectedTag) StudioColors.AccentMcp else StudioColors.TextPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "×",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = StudioColors.StatusErr,
                                modifier = Modifier.clickable { vm.deleteTag(ti) }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(8.dp))

            // Active Layer Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    activeLayerObj?.let {
                        if (it.isGroup) "Group: ${it.name}" else "Layer: ${it.name}"
                    } ?: "Layers (${info.layerCount})",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { vm.addGroupLayer() }) {
                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+ Group", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { vm.addLayer() }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Layer", fontSize = 11.sp)
                }
            }

            if (activeLayerObj != null) {
                val activeSubEnd = remember(info.layers, activeLayerObj.index) {
                    if (!activeLayerObj.isGroup) activeLayerObj.index + 1
                    else {
                        var e = activeLayerObj.index + 1
                        while (e < info.layers.size && info.layers[e].childLevel > activeLayerObj.childLevel) {
                            e++
                        }
                        e
                    }
                }
                val nestableGroups = remember(info.layers, activeLayerObj.index, activeSubEnd) {
                    info.layers.filter { g ->
                        g.isGroup && (g.index < activeLayerObj.index || g.index >= activeSubEnd)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Opacity ${((activeLayerObj.opacity / 255f) * 100).toInt()}%",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted,
                        modifier = Modifier.width(86.dp)
                    )
                    Slider(
                        value = activeLayerObj.opacity / 255f,
                        onValueChange = { f ->
                            vm.setLayerOpacity(activeLayerObj.index, (f * 255f).toInt().coerceIn(0, 255))
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = StudioColors.AccentPrimary,
                            activeTrackColor = StudioColors.AccentPrimary
                        ),
                        modifier = Modifier.weight(1f).height(38.dp)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(blendModes) { (modeId, label) ->
                        QuickTogglePill(label, activeLayerObj.blendMode == modeId) {
                            vm.setLayerBlendMode(activeLayerObj.index, modeId)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        QuickTogglePill("Rename", false) {
                            renamingLayerIndex = activeLayerObj.index
                            renameDraft = activeLayerObj.name
                        }
                    }
                    item {
                        QuickTogglePill(if (activeLayerObj.locked) "Unlock" else "Lock", activeLayerObj.locked) {
                            vm.toggleLayerLocked(activeLayerObj.index)
                        }
                    }
                    if (nestableGroups.isNotEmpty()) {
                        item {
                            Box {
                                QuickTogglePill("Nest", false) {
                                    if (nestableGroups.size == 1) {
                                        vm.setLayerParent(activeLayerObj.index, nestableGroups[0].index)
                                    } else {
                                        showNestMenu = true
                                    }
                                }
                                DropdownMenu(
                                    expanded = showNestMenu,
                                    onDismissRequest = { showNestMenu = false }
                                ) {
                                    nestableGroups.forEach { grp ->
                                        DropdownMenuItem(
                                            text = { Text("Into ${grp.name}") },
                                            onClick = {
                                                showNestMenu = false
                                                vm.setLayerParent(activeLayerObj.index, grp.index)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (activeLayerObj.childLevel > 0) {
                        item {
                            QuickTogglePill("Ungroup", false) {
                                vm.setLayerParent(activeLayerObj.index, -1)
                            }
                        }
                    }
                    item { QuickTogglePill("Up ↑", false) { vm.moveLayer(activeLayerObj.index, +1) } }
                    item { QuickTogglePill("Down ↓", false) { vm.moveLayer(activeLayerObj.index, -1) } }
                    if (!activeLayerObj.isGroup) {
                        item { QuickTogglePill("Dup", false) { vm.duplicateLayer(activeLayerObj.index) } }
                        if (activeLayerObj.index > 0 && info.layerCount > 1 &&
                            !info.layers[activeLayerObj.index - 1].isGroup
                        ) {
                            item { QuickTogglePill("Merge ↓", false) { vm.mergeLayerDown(activeLayerObj.index) } }
                        }
                    }
                    if (info.layerCount > 1) {
                        item {
                            QuickTogglePill("Delete", false) { vm.removeLayer(activeLayerObj.index) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
    }

    val layerToRename = renamingLayerIndex
    if (layerToRename != null) {
        AlertDialog(
            onDismissRequest = { renamingLayerIndex = null },
            containerColor = StudioColors.Panel,
            title = { Text("Rename Layer") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("Layer name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.renameLayer(layerToRename, renameDraft)
                        renamingLayerIndex = null
                    },
                    enabled = renameDraft.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingLayerIndex = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAddTagDialog) {
        AddTagDialog(
            defaultName = "anim_${info.tags.size + 1}",
            maxFrameIndex = (info.frameCount - 1).coerceAtLeast(0),
            defaultFrom = info.activeFrame,
            defaultTo = (info.frameCount - 1).coerceAtLeast(info.activeFrame),
            onAdd = { name, from, to, dir ->
                vm.addTag(name, from, to, dir)
                showAddTagDialog = false
            },
            onDismiss = { showAddTagDialog = false }
        )
    }
}

@Composable
private fun AddTagDialog(
    defaultName: String,
    maxFrameIndex: Int,
    defaultFrom: Int,
    defaultTo: Int,
    onAdd: (name: String, fromFrame: Int, toFrame: Int, direction: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var fromText by remember { mutableStateOf((defaultFrom + 1).toString()) }
    var toText by remember { mutableStateOf((defaultTo + 1).toString()) }
    var direction by remember { mutableIntStateOf(0) }
    val dirs = listOf(0 to "Forward →", 1 to "Reverse ←", 2 to "Ping-Pong ↔")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("New Animation Tag") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tag name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fromText,
                        onValueChange = { fromText = it.filter(Char::isDigit) },
                        label = { Text("From (1..${maxFrameIndex + 1})") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = toText,
                        onValueChange = { toText = it.filter(Char::isDigit) },
                        label = { Text("To (1..${maxFrameIndex + 1})") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dirs.forEach { (id, label) ->
                        QuickTogglePill(label, direction == id) {
                            direction = id
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val f0 = ((fromText.toIntOrNull() ?: 1) - 1).coerceIn(0, maxFrameIndex)
                val f1 = ((toText.toIntOrNull() ?: (maxFrameIndex + 1)) - 1).coerceIn(f0, maxFrameIndex)
                onAdd(name.ifBlank { defaultName }, f0, f1, direction)
            }) {
                Text("Add Tag")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Slim bottom timeline strip (Blender-style): header + playback/frame buttons, frame chips and
 * active-layer quick controls. Shown while the bottom panel is compact; drag the top handle up
 * past the expand threshold to reveal the full cel matrix (also hosted in the sidebar Layers tab).
 */
@Composable
fun TimelineCompactStrip(
    vm: StudioViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = vm.spriteInfo
    val activeLayer = info.layers.getOrNull(info.activeLayer)
    val frameScroll = rememberScrollState()
    LaunchedEffect(info.activeFrame) {
        runCatching { frameScroll.animateScrollTo(info.activeFrame * 64) }
    }
    val ghostLabel = when (vm.canvasConfig.onionMode) {
        1 -> "Ghost:Prev"
        2 -> "Ghost:Both"
        else -> "Ghost:Off"
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        // Header: title, ghost, playback, add/duplicate frame, collapse
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Default.Layers,
                contentDescription = null,
                tint = StudioColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
            Text(
                "Timeline (${info.layerCount}L × ${info.frameCount}F)",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            QuickTogglePill(ghostLabel, vm.canvasConfig.onionMode > 0) { vm.cycleOnionMode() }
            IconButton(onClick = { vm.togglePlayback() }, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = { vm.addFrame(copyActive = false) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Add blank frame", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { vm.addFrame(copyActive = true) }, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = "Duplicate frame",
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = onDone, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Collapse timeline",
                    tint = StudioColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Frame chips (active frame uses AccentPrimary)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(frameScroll)
        ) {
            info.frames.forEach { frame ->
                val active = frame.index == info.activeFrame
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentPrimary else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentPrimary else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { vm.selectFrame(frame.index) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        "F${frame.index + 1}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) Color.White else StudioColors.TextPrimary
                    )
                }
            }
        }

        // Active layer quick controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "L${info.activeLayer + 1} · ${activeLayer?.name ?: "Layer"}",
                fontSize = 11.sp,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (activeLayer != null) {
                IconButton(onClick = { vm.toggleLayerVisibility(activeLayer.index) }, modifier = Modifier.size(26.dp)) {
                    Icon(
                        imageVector = if (activeLayer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = "Toggle Visibility",
                        tint = if (activeLayer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
                IconButton(onClick = { vm.toggleLayerLocked(activeLayer.index) }, modifier = Modifier.size(26.dp)) {
                    Icon(
                        imageVector = if (activeLayer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Toggle Lock",
                        tint = if (activeLayer.locked) StudioColors.AccentPrimary else StudioColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    "${(activeLayer.opacity * 100 / 255)}%",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = StudioColors.TextMuted
                )
            }
            QuickTogglePill("+ Layer", false) { vm.addLayer() }
        }
    }
}
