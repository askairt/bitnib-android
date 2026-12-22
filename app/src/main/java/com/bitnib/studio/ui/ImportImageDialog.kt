package com.bitnib.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.storage.QuantizeMode

class ImportedImageBuffer(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray
)

/** Caps scrollable import-dialog content so bottom buttons stay visible in short landscape. */
@Composable
private fun importDialogMaxHeight(): Dp {
    val screenDp = LocalConfiguration.current.screenHeightDp / StudioColors.uiScale
    return (screenDp * 0.56f).coerceAtLeast(170f).dp
}

@Composable
fun ImportPngLayerDialog(
    image: ImportedImageBuffer,
    canvasW: Int,
    canvasH: Int,
    onImport: (layerName: String, fitToCanvas: Boolean, quantize: QuantizeMode) -> Unit,
    onDismiss: () -> Unit
) {
    var layerName by remember { mutableStateOf("Imported PNG") }
    var fitToCanvas by remember { mutableStateOf(image.width != canvasW || image.height != canvasH) }
    var quantize by remember { mutableStateOf(QuantizeMode.NONE) }
    val preview = remember(image) {
        runCatching {
            Bitmap.createBitmap(image.argbPixels, image.width, image.height, Bitmap.Config.ARGB_8888)
                .asImageBitmap()
        }.getOrNull()
    }
    val ditherOn = quantize == QuantizeMode.BAYER_4X4
    val quantizeLabel = when (quantize) {
        QuantizeMode.NONE -> "original colors"
        QuantizeMode.NEAREST -> "nearest palette"
        QuantizeMode.BAYER_4X4 -> "Bayer 4×4 dither"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        modifier = Modifier.width(StudioTokens.DialogWidth),
        title = {
            Column {
                Text("Import Image", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Scale & quantize image to canvas", fontSize = 10.5.sp, color = StudioColors.TextMuted)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .heightIn(max = importDialogMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                // Preview card + real source dimensions.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .clip(StudioTokens.CardShape)
                        .background(StudioColors.Bg)
                        .border(StudioTokens.FlatOutline, StudioColors.Border, StudioTokens.CardShape)
                        .padding(4.dp)
                ) {
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = "Import preview",
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Text(
                    "Source: ${image.width}×${image.height}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = StudioColors.TextMuted
                )
                OutlinedTextField(
                    value = layerName,
                    onValueChange = { layerName = it },
                    label = { Text("Layer Name", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // Scaling filter (engine always samples nearest-neighbour for crisp pixels).
                Text(
                    "Scaling Filter",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextMuted
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioColors.PanelElevated)
                        .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        "Nearest Neighbor (Pixel Art)",
                        fontSize = 11.5.sp,
                        color = StudioColors.TextPrimary,
                        maxLines = 1
                    )
                }
                // Fit mode
                Text(
                    "Fit Mode",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OptionChip(
                        label = "Fit to Canvas",
                        selected = fitToCanvas,
                        modifier = Modifier.weight(1f)
                    ) { fitToCanvas = true }
                    OptionChip(
                        label = "Keep 1:1",
                        selected = !fitToCanvas,
                        modifier = Modifier.weight(1f)
                    ) { fitToCanvas = false }
                }
                // Color quantization
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = quantize != QuantizeMode.NONE,
                        onCheckedChange = { on ->
                            quantize = if (on) QuantizeMode.NEAREST else QuantizeMode.NONE
                        }
                    )
                    Text(
                        "Color Quantization (Reduce palette)",
                        fontSize = 11.sp,
                        color = StudioColors.TextPrimary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OptionChip(
                        label = "Nearest Palette",
                        selected = quantize == QuantizeMode.NEAREST,
                        modifier = Modifier.weight(1f)
                    ) { quantize = QuantizeMode.NEAREST }
                    OptionChip(
                        label = "Original",
                        selected = quantize == QuantizeMode.NONE,
                        modifier = Modifier.weight(1f)
                    ) { quantize = QuantizeMode.NONE }
                }
                // Dithering (Bayer 4×4 ordered dither); Floyd-Steinberg is not supported by the
                // import engine, so only real modes are offered.
                Text(
                    "Dithering",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OptionChip(
                        label = "Bayer 4×4",
                        selected = ditherOn,
                        modifier = Modifier.weight(1f)
                    ) { quantize = QuantizeMode.BAYER_4X4 }
                    OptionChip(
                        label = "None",
                        selected = !ditherOn,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (ditherOn) quantize = QuantizeMode.NONE
                    }
                }
                Text(
                    "Target Output: ${if (fitToCanvas) "${canvasW}×${canvasH}" else "${image.width}×${image.height}"} pixels, $quantizeLabel",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextPrimary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onImport(layerName.trim().ifBlank { "Imported PNG" }, fitToCanvas, quantize)
                },
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
            ) {
                Text("Import to Layer", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ImportSpriteSheetDialog(
    image: ImportedImageBuffer,
    onImport: (frameW: Int, frameH: Int, durationMs: Int, skipEmpty: Boolean, quantize: QuantizeMode) -> Unit,
    onDismiss: () -> Unit
) {
    val defaultCell = listOf(16, 32, 64, 8).firstOrNull {
        image.width >= it && image.height >= it && image.width % it == 0 && image.height % it == 0
    } ?: minOf(32, image.width, image.height).coerceAtLeast(1)

    var wText by remember { mutableStateOf(defaultCell.toString()) }
    var hText by remember { mutableStateOf(defaultCell.toString()) }
    var durText by remember { mutableStateOf("100") }
    var skipEmpty by remember { mutableStateOf(true) }
    var quantize by remember { mutableStateOf(QuantizeMode.NONE) }

    val fw = (wText.toIntOrNull() ?: defaultCell).coerceIn(1, image.width.coerceAtLeast(1))
    val fh = (hText.toIntOrNull() ?: defaultCell).coerceIn(1, image.height.coerceAtLeast(1))
    val cols = (image.width / fw).coerceAtLeast(0)
    val rows = (image.height / fh).coerceAtLeast(0)
    val totalCells = (cols * rows).coerceAtMost(64)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("Import Sprite Sheet") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .heightIn(max = importDialogMaxHeight())
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Sheet: ${image.width}×${image.height}  •  Grid: ${cols}×${rows} (${totalCells} max)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = StudioColors.AccentMcp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(8, 16, 24, 32, 48, 64).forEach { sz ->
                        OptionChip(
                            label = "$sz",
                            selected = fw == sz && fh == sz,
                            modifier = Modifier.weight(1f)
                        ) {
                            wText = sz.coerceAtMost(image.width).toString()
                            hText = sz.coerceAtMost(image.height).toString()
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wText,
                        onValueChange = { wText = it.filter(Char::isDigit) },
                        label = { Text("Frame W") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hText,
                        onValueChange = { hText = it.filter(Char::isDigit) },
                        label = { Text("Frame H") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = durText,
                        onValueChange = { durText = it.filter(Char::isDigit) },
                        label = { Text("ms") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = skipEmpty, onCheckedChange = { skipEmpty = it })
                    Text("Skip empty frames", fontSize = 12.sp, color = StudioColors.TextPrimary)
                }
                Text(
                    "Palette Quantizer",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuantizeMode.entries.forEach { mode ->
                        OptionChip(
                            label = mode.label,
                            selected = quantize == mode,
                            modifier = Modifier.weight(1f)
                        ) { quantize = mode }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = cols > 0 && rows > 0,
                onClick = {
                    val dur = (durText.toIntOrNull() ?: 100).coerceIn(17, 10000)
                    onImport(fw, fh, dur, skipEmpty, quantize)
                }
            ) {
                Text("Slice to Frames")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
            .border(
                1.dp,
                if (selected) StudioColors.AccentMcp else StudioColors.Border,
                RoundedCornerShape(6.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary,
            maxLines = 1
        )
    }
}
