package com.pixelforge.studio.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                        selected = vm.canvasConfig.onionSkin,
                        onClick = { vm.toggleOnionSkin() },
                        label = { Text("Onion", fontSize = 12.sp) },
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

            Spacer(Modifier.height(14.dp))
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

            Spacer(Modifier.height(6.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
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
