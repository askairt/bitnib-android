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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

enum class ScaledExportTarget(val label: String) {
    PNG("Export PNG"),
    WEBP("Export WebP"),
    GIF("Export Animated GIF"),
    SPRITE_SHEET("Export Sprite Sheet + JSON")
}

/**
 * Caps the scrollable dialog text area to the available screen height so AlertDialogs never clip
 * their bottom controls in short landscape viewports (e.g. 457dp tall).
 */
@Composable
private fun dialogTextMaxHeight(): Dp {
    val screenDp = LocalConfiguration.current.screenHeightDp / StudioColors.uiScale
    return (screenDp * 0.56f).coerceAtLeast(170f).dp
}

@Composable
fun ExportScaleDialog(
    target: ScaledExportTarget,
    curW: Int,
    curH: Int,
    frameCount: Int,
    initialScale: Int = 1,
    onExport: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var scale by remember(target) { mutableIntStateOf(initialScale.coerceIn(1, 8)) }
    val outW = if (target == ScaledExportTarget.SPRITE_SHEET) curW * frameCount.coerceAtLeast(1) * scale else curW * scale
    val outH = curH * scale

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text(target.label, color = StudioColors.TextPrimary) },
        text = {
            ImmersiveDialogEffect()
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = dialogTextMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Choose crisp nearest-neighbor export scale:",
                    fontSize = 12.sp,
                    color = StudioColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4, 8).forEach { s ->
                        QuickTogglePill("${s}×", scale == s) { scale = s }
                    }
                }
                Text(
                    "Output size: ${outW}×${outH} px",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = StudioColors.AccentMcp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onExport(scale) }) {
                Text("Export ${scale}×", color = StudioColors.AccentPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.TextMuted) }
        }
    )
}

@Composable
fun PixelTextDialog(
    initialX: Int,
    initialY: Int,
    onDrawText: (text: String, x: Int, y: Int, scale: Int, spacing: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("BITNIB") }
    var xStr by remember(initialX) { mutableStateOf(initialX.toString()) }
    var yStr by remember(initialY) { mutableStateOf(initialY.toString()) }
    var scale by remember { mutableIntStateOf(1) }
    var spacing by remember { mutableIntStateOf(1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("Pixel Text (5×7 Font)", color = StudioColors.TextPrimary) },
        text = {
            ImmersiveDialogEffect()
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = dialogTextMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Text (ASCII, supports multi-line)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xStr,
                        onValueChange = { xStr = it.filter { c -> c.isDigit() || c == '-' } },
                        label = { Text("Start X") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = yStr,
                        onValueChange = { yStr = it.filter { c -> c.isDigit() || c == '-' } },
                        label = { Text("Start Y") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Scale:", fontSize = 12.sp, color = StudioColors.TextMuted)
                    listOf(1, 2, 3).forEach { s ->
                        QuickTogglePill("${s}×", scale == s) { scale = s }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("Gap:", fontSize = 12.sp, color = StudioColors.TextMuted)
                    listOf(1, 2).forEach { sp ->
                        QuickTogglePill("${sp}px", spacing == sp) { spacing = sp }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val px = xStr.toIntOrNull() ?: initialX
                    val py = yStr.toIntOrNull() ?: initialY
                    onDrawText(text, px, py, scale, spacing)
                },
                enabled = text.isNotEmpty()
            ) {
                Text("Stamp Text", color = StudioColors.AccentPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.TextMuted) }
        }
    )
}

@Composable
fun DitherGradientDialog(
    colorAArgb: Int,
    paletteHex: List<String>,
    selectionActive: Boolean,
    onApply: (colorBArgb: Int, direction: Int, pattern: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val paletteColors = remember(paletteHex) { paletteHex.map { parseHexToArgbInt(it) } }
    var colorB by remember {
        mutableIntStateOf(paletteColors.firstOrNull { it != colorAArgb } ?: 0xFF000000.toInt())
    }
    var direction by remember { mutableIntStateOf(0) } // 0=Vert, 1=Horiz, 2=Diag, 3=Radial
    var pattern by remember { mutableIntStateOf(1) } // 0=Bayer2x2, 1=Bayer4x4, 2=Smooth

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("Dither Gradient Fill", color = StudioColors.TextPrimary) },
        text = {
            ImmersiveDialogEffect()
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = dialogTextMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    if (selectionActive) "Fills inside active selection mask." else "Fills active layer cel.",
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("From", fontSize = 12.sp, color = StudioColors.TextMuted)
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(colorAArgb))
                            .border(1.5.dp, StudioColors.TextPrimary, RoundedCornerShape(5.dp))
                    )
                    Text("→ To", fontSize = 12.sp, color = StudioColors.TextMuted)
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(colorB))
                            .border(1.5.dp, StudioColors.AccentMcp, RoundedCornerShape(5.dp))
                    )
                }
                Text("Pick Color B from palette:", fontSize = 11.sp, color = StudioColors.TextMuted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(paletteColors) { argb ->
                        val selected = argb == colorB
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(argb))
                                .border(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) StudioColors.AccentMcp else StudioColors.Border,
                                    RoundedCornerShape(5.dp)
                                )
                                .clickable { colorB = argb }
                        )
                    }
                }
                Text("Direction", fontSize = 11.sp, color = StudioColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickTogglePill("↓ Vert", direction == 0) { direction = 0 }
                    QuickTogglePill("→ Horiz", direction == 1) { direction = 1 }
                    QuickTogglePill("↘ Diag", direction == 2) { direction = 2 }
                    QuickTogglePill("◎ Radial", direction == 3) { direction = 3 }
                }
                Text("Pattern", fontSize = 11.sp, color = StudioColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickTogglePill("Bayer 2×2", pattern == 0) { pattern = 0 }
                    QuickTogglePill("Bayer 4×4", pattern == 1) { pattern = 1 }
                    QuickTogglePill("Smooth", pattern == 2) { pattern = 2 }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(colorB, direction, pattern) }) {
                Text("Apply", color = StudioColors.AccentPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.TextMuted) }
        }
    )
}

@Composable
fun AdjustHsbDialog(
    selectionActive: Boolean,
    onApply: (hueDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var hueDeg by remember { mutableFloatStateOf(0f) }
    var satPct by remember { mutableFloatStateOf(0f) }
    var valPct by remember { mutableFloatStateOf(0f) }
    var allFrames by remember { mutableStateOf(false) }
    var allLayers by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("Adjust Hue / Sat / Bright", color = StudioColors.TextPrimary) },
        text = {
            ImmersiveDialogEffect()
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .heightIn(max = dialogTextMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    if (!allFrames && !allLayers && selectionActive) {
                        "Scope: Active selection on active cel"
                    } else {
                        "Scope: Active cel (or toggle frames/layers below)"
                    },
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted
                )

                Text("Hue: ${hueDeg.roundToInt()}°", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Slider(
                    value = hueDeg,
                    onValueChange = { hueDeg = it },
                    valueRange = -180f..180f,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioColors.AccentPrimary,
                        activeTrackColor = StudioColors.AccentPrimary
                    ),
                    modifier = Modifier.height(28.dp)
                )

                Text("Saturation: ${satPct.roundToInt()}%", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Slider(
                    value = satPct,
                    onValueChange = { satPct = it },
                    valueRange = -100f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioColors.AccentPrimary,
                        activeTrackColor = StudioColors.AccentPrimary
                    ),
                    modifier = Modifier.height(28.dp)
                )

                Text("Brightness: ${valPct.roundToInt()}%", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Slider(
                    value = valPct,
                    onValueChange = { valPct = it },
                    valueRange = -100f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioColors.AccentPrimary,
                        activeTrackColor = StudioColors.AccentPrimary
                    ),
                    modifier = Modifier.height(28.dp)
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("All Frames", fontSize = 12.sp, color = StudioColors.TextPrimary)
                    Switch(checked = allFrames, onCheckedChange = { allFrames = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("All Unlocked Layers", fontSize = 12.sp, color = StudioColors.TextPrimary)
                    Switch(checked = allLayers, onCheckedChange = { allLayers = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onApply(hueDeg, satPct / 100f, valPct / 100f, allFrames, allLayers) },
                enabled = (hueDeg.roundToInt() != 0 || satPct.roundToInt() != 0 || valPct.roundToInt() != 0)
            ) {
                Text("Apply", color = StudioColors.AccentPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.TextMuted) }
        }
    )
}
