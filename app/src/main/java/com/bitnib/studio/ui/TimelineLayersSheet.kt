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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineLayersSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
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

    val blendModes = listOf(
        0 to "Normal",
        1 to "Multiply",
        2 to "Screen",
        3 to "Overlay",
        4 to "Darken",
        5 to "Lighten",
        14 to "Add"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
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
                    Text(
                        "Timeline (${info.layerCount}L × ${info.frameCount}F)",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                }
            }

            Spacer(Modifier.height(6.dp))

            // Compact Layer x Frame Cel Matrix (pinned left layer controls + synced horizontal frame scroll)
            val layersTopDown = info.layers.reversed()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.Bg)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                    .padding(6.dp)
            ) {
                // Pinned Left Column: Header + Layers
                Column(modifier = Modifier.width(126.dp)) {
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
                    layersTopDown.forEach { layer ->
                        val isLayerActive = layer.index == info.activeLayer
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .padding(vertical = 1.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isLayerActive) StudioColors.AccentPrimary.copy(alpha = 0.16f)
                                    else StudioColors.PanelElevated
                                )
                                .border(
                                    1.dp,
                                    if (isLayerActive) StudioColors.AccentPrimary else StudioColors.Border,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { vm.selectLayer(layer.index) }
                                .padding(horizontal = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { vm.toggleLayerVisibility(layer.index) }
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = if (layer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = "Toggle lock",
                                tint = if (layer.locked) StudioColors.AccentPrimary else StudioColors.TextMuted,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { vm.toggleLayerLocked(layer.index) }
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = layer.name,
                                fontSize = 11.sp,
                                fontWeight = if (isLayerActive) FontWeight.Bold else FontWeight.Medium,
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
                    layersTopDown.forEach { layer ->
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
                                                isActiveCell -> StudioColors.AccentPrimary.copy(alpha = 0.24f)
                                                isLinked -> StudioColors.AccentMcp.copy(alpha = 0.14f)
                                                else -> StudioColors.PanelElevated
                                            }
                                        )
                                        .border(
                                            width = if (isActiveCell) 1.5.dp else 1.dp,
                                            color = when {
                                                isActiveCell -> StudioColors.AccentPrimary
                                                isLinked -> StudioColors.AccentMcp.copy(alpha = 0.7f)
                                                else -> StudioColors.Border
                                            },
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable { vm.selectLayerFrame(layer.index, frame.index) }
                                ) {
                                    when {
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
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Cel L${info.activeLayer + 1}·F${info.activeFrame + 1}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = StudioColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    if (info.frameCount > 1) {
                        QuickTogglePill("Del Frame", false) {
                            vm.deleteFrame(info.activeFrame)
                        }
                    }
                }
            }

            // Frame Duration + Tags Header
            if (activeFrameObj != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "F${activeFrameObj.index + 1} Duration: ${activeFrameObj.durationMs}ms",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    activeLayerObj?.let { "Layer: ${it.name}" } ?: "Layers (${info.layerCount})",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { vm.addLayer() }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Layer", fontSize = 12.sp)
                }
            }

            if (activeLayerObj != null) {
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
                    item { QuickTogglePill("Up ↑", false) { vm.moveLayer(activeLayerObj.index, +1) } }
                    item { QuickTogglePill("Down ↓", false) { vm.moveLayer(activeLayerObj.index, -1) } }
                    item { QuickTogglePill("Dup", false) { vm.duplicateLayer(activeLayerObj.index) } }
                    if (activeLayerObj.index > 0 && info.layerCount > 1) {
                        item { QuickTogglePill("Merge ↓", false) { vm.mergeLayerDown(activeLayerObj.index) } }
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
