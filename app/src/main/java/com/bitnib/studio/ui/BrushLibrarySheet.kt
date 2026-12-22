package com.bitnib.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.storage.BrushLibrary
import com.bitnib.studio.storage.SavedBrush

private val BrushSizePresets = listOf(1, 2, 3, 5)
private val DitherPatternNames = listOf("50% Checker", "25% Weave", "Diagonal", "Noise")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrushLibrarySheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var brushName by remember { mutableStateOf("") }
    var selectedPattern by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        vm.refreshSavedBrushes(context)
    }

    val paletteColors = remember(vm.spriteInfo.paletteHex) {
        vm.spriteInfo.paletteHex.map { parseHexToArgbInt(it) }
    }
    val ditherSecondColor = paletteColors.firstOrNull { it != vm.canvasConfig.colorArgb }
        ?: vm.canvasConfig.colorArgb

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        val maxContentHeight = (LocalConfiguration.current.screenHeightDp / StudioColors.uiScale * 0.80f)
            .coerceAtLeast(220f).dp
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .width(StudioTokens.MenuSheetWidth)
                    .heightIn(max = maxContentHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                // Header
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Brush, contentDescription = null, tint = StudioColors.AccentPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Brush Library",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${vm.savedBrushes.size}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = StudioColors.TextMuted
                    )
                }

                Spacer(Modifier.height(8.dp))
                SectionHeaderText("Pixel Presets")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BrushSizePresets.forEach { size ->
                        val active = vm.canvasConfig.brushSize == size
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(StudioTokens.CardShape)
                                .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                                .border(
                                    StudioTokens.FlatOutline,
                                    if (active) StudioColors.AccentPrimary else StudioColors.Border,
                                    StudioTokens.CardShape
                                )
                                .clickable { vm.setBrushSize(size) }
                                .padding(vertical = 6.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size((4 + size * 3).dp)
                                        .background(if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary)
                                )
                            }
                            Text(
                                "${size}px",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                SectionHeaderText("Dither Patterns")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DitherPatternNames.forEachIndexed { idx, name ->
                        val active = selectedPattern == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(StudioTokens.CardShape)
                                .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.14f) else StudioColors.PanelElevated)
                                .border(
                                    StudioTokens.FlatOutline,
                                    if (active) StudioColors.AccentMcp else StudioColors.Border,
                                    StudioTokens.CardShape
                                )
                                .clickable { selectedPattern = idx }
                                .padding(vertical = 5.dp)
                        ) {
                            Canvas(modifier = Modifier.size(26.dp)) {
                                val cells = 8
                                val cw = size.width / cells
                                val ch = size.height / cells
                                for (y in 0 until cells) {
                                    for (x in 0 until cells) {
                                        val on = when (idx) {
                                            0 -> (x + y) % 2 == 0
                                            1 -> x % 2 == 0 && y % 2 == 0
                                            2 -> (x + y) % 4 < 2
                                            else -> (x * 7 + y * 13 + x * y * 3) % 5 < 2
                                        }
                                        if (on) {
                                            drawRect(
                                                color = StudioColors.TextPrimary,
                                                topLeft = androidx.compose.ui.geometry.Offset(x * cw, y * ch),
                                                size = androidx.compose.ui.geometry.Size(cw, ch)
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                name,
                                fontSize = 8.sp,
                                color = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        vm.ditherGradient(ditherSecondColor, 0, selectedPattern)
                        vm.showStatus("Dither ${DitherPatternNames[selectedPattern]}")
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 3.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(vm.canvasConfig.colorArgb))
                                .border(1.dp, StudioColors.Border, RoundedCornerShape(2.dp))
                        )
                        Text("Apply to Selection / Frame", fontSize = 10.sp, maxLines = 1)
                    }
                }

                Spacer(Modifier.height(10.dp))
                SectionHeaderText("Saved Stamps (${vm.savedBrushes.size})")
                if (vm.savedBrushes.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .clip(StudioTokens.CardShape)
                            .background(StudioColors.Bg)
                            .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
                    ) {
                        Text(
                            "No saved stamps yet.\nMake a selection or copy pixels, then save below.",
                            color = StudioColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    ) {
                        items(vm.savedBrushes, key = { it.id }) { brush ->
                            SavedBrushRow(
                                brush = brush,
                                onUse = {
                                    vm.equipSavedBrush(context, brush)
                                    onDismiss()
                                },
                                onDelete = { vm.deleteSavedBrush(context, brush.id) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = brushName,
                    onValueChange = { brushName = it },
                    label = { Text("Brush name", fontSize = 10.sp) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        vm.saveCurrentAsBrush(context, brushName.trim())
                        brushName = ""
                    },
                    enabled = vm.selection.active || vm.hasClipboard,
                    border = BorderStroke(StudioTokens.FlatOutline, StudioColors.AccentPrimary),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = StudioColors.AccentPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "Save Selection as Brush",
                        color = StudioColors.AccentPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun SectionHeaderText(title: String) {
    Text(
        title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = StudioColors.TextMuted,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun SavedBrushRow(
    brush: SavedBrush,
    onUse: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val preview = remember(brush.id, brush.fileName) {
        BrushLibrary.loadPreviewBitmap(context, brush)
    }
    DisposableEffect(preview) {
        onDispose { preview?.recycle() }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioTokens.CardShape)
            .background(StudioColors.PanelElevated)
            .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
            .clickable { onUse() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(StudioColors.Bg)
                .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = brush.name,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(brush.name, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = StudioColors.TextPrimary)
            Text(
                "${brush.width}×${brush.height} px · Tap to equip Stamp",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = StudioColors.TextMuted,
                maxLines = 1
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Delete, contentDescription = "Delete Brush", tint = StudioColors.StatusErr, modifier = Modifier.size(16.dp))
        }
    }
}
