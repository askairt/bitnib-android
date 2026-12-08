package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
            // Timeline header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Frames (${info.frameCount})", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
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
                                fontSize = 12.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioColors.AccentMcp.copy(alpha = 0.25f),
                            selectedLabelColor = StudioColors.AccentMcp
                        )
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = { vm.togglePlayback() }) {
                        Icon(
                            imageVector = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = StudioColors.AccentPrimary
                        )
                    }
                    IconButton(onClick = { vm.addFrame(copyActive = false) }) {
                        Icon(Icons.Default.Add, contentDescription = "Add blank frame")
                    }
                    IconButton(onClick = { vm.addFrame(copyActive = true) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate frame")
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(info.frames) { frame ->
                    val active = frame.index == info.activeFrame
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { vm.selectFrame(frame.index) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "F${frame.index + 1}",
                            fontWeight = FontWeight.Bold,
                            color = if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary,
                            fontSize = 13.sp
                        )
                        Text(
                            "${frame.durationMs}ms",
                            fontSize = 11.sp,
                            color = StudioColors.TextMuted
                        )
                        if (info.frameCount > 1 && active) {
                            Spacer(Modifier.height(4.dp))
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete frame",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { vm.deleteFrame(frame.index) },
                                tint = StudioColors.StatusErr
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (activeFrameObj != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Frame ${activeFrameObj.index + 1} Duration: ${activeFrameObj.durationMs}ms",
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
                            vm.addTag("anim_${info.tags.size + 1}", 0, info.frameCount - 1)
                        }
                    }
                }
            }

            if (info.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(info.tags.indices.toList()) { ti ->
                        val t = info.tags[ti]
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(StudioColors.AccentMcp.copy(alpha = 0.16f))
                                .border(1.dp, StudioColors.AccentMcp, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "${t.name} (${t.fromFrame + 1}-${t.toFrame + 1})",
                                fontSize = 11.sp,
                                color = StudioColors.AccentMcp
                            )
                            Spacer(Modifier.width(4.dp))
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

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            // Layers header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Layers (${info.layerCount})", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickTogglePill("Up ↑", false) { vm.moveLayer(activeLayerObj.index, +1) }
                    QuickTogglePill("Down ↓", false) { vm.moveLayer(activeLayerObj.index, -1) }
                    QuickTogglePill("Dup", false) { vm.duplicateLayer(activeLayerObj.index) }
                    if (activeLayerObj.index > 0 && info.layerCount > 1) {
                        QuickTogglePill("Merge ↓", false) { vm.mergeLayerDown(activeLayerObj.index) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            ) {
                items(info.layers.reversed()) { layer ->
                    val active = layer.index == info.activeLayer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { vm.selectLayer(layer.index) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        IconButton(
                            onClick = { vm.toggleLayerVisibility(layer.index) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                layer.name,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 14.sp
                            )
                            Text(
                                "Opacity ${((layer.opacity / 255f) * 100).toInt()}%",
                                fontSize = 11.sp,
                                color = StudioColors.TextMuted
                            )
                        }
                        if (info.layerCount > 1) {
                            IconButton(
                                onClick = { vm.removeLayer(layer.index) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete layer",
                                    tint = StudioColors.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
