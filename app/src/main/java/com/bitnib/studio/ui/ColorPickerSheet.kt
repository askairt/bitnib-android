package com.bitnib.studio.ui

import android.graphics.Color as AndroidColor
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

data class PalettePreset(
    val name: String,
    val colorsArgb: IntArray
)

object PalettePresets {
    private fun rgb(vararg hex: Int): IntArray = IntArray(hex.size) { i -> (0xFF shl 24) or hex[i] }

    val all = listOf(
        PalettePreset(
            "Endesga-32",
            rgb(
                0x000000, 0xbe4a2f, 0xd77643, 0xead4aa, 0xe4a672, 0xb86f50, 0x733e39, 0x3e2731,
                0xa22633, 0xe43b44, 0xf77622, 0xfeae34, 0xfee761, 0x63c74d, 0x3e8948, 0x265c42,
                0x193c3e, 0x124e89, 0x0099db, 0x2ce8f5, 0xffffff, 0xc0cbdc, 0x8b9bb4, 0x5a6988,
                0x3a4466, 0x262b44, 0x181425, 0xff0044, 0x68386c, 0xb55088, 0xf6757a, 0xe8b796
            )
        ),
        PalettePreset(
            "PICO-8",
            rgb(
                0x000000, 0x1D2B53, 0x7E2553, 0x008751, 0xAB5236, 0x5F574F, 0xC2C3C7, 0xFFF1E8,
                0xFF004D, 0xFFA300, 0xFFEC27, 0x00E436, 0x29ADFF, 0x83769C, 0xFF77A8, 0xFFCCAA
            )
        ),
        PalettePreset(
            "Sweetie-16",
            rgb(
                0x1a1c2c, 0x5d275d, 0xb13e53, 0xef7d57, 0xffcd75, 0xa7f070, 0x38b764, 0x257179,
                0x29366f, 0x3b5dc9, 0x41a6f6, 0x73eff7, 0xf4f4f4, 0x94b0c2, 0x566c86, 0x333c57
            )
        ),
        PalettePreset(
            "GameBoy-4",
            rgb(0x0f380f, 0x306230, 0x8bac0f, 0x9bbc0f)
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val initArgb = vm.canvasConfig.colorArgb
    val hsvInit = remember(initArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(initArgb, it) }
    }
    var hue by remember(initArgb) { mutableFloatStateOf(hsvInit[0]) }
    var sat by remember(initArgb) { mutableFloatStateOf(hsvInit[1]) }
    var value by remember(initArgb) { mutableFloatStateOf(hsvInit[2]) }
    var alpha by remember(initArgb) { mutableFloatStateOf(((initArgb ushr 24) and 0xFF) / 255f) }

    val previewArgb = remember(hue, sat, value, alpha) {
        val aInt = (alpha * 255f).toInt().coerceIn(0, 255)
        AndroidColor.HSVToColor(aInt, floatArrayOf(hue, sat, value))
    }

    val rampColors = remember(hue, sat, value) {
        buildHueShiftedRamp(hue, sat, value)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(previewArgb))
                            .border(2.dp, Color.White, RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Color & Palette", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        val aByte = (previewArgb ushr 24) and 0xFF
                        val rByte = (previewArgb ushr 16) and 0xFF
                        val gByte = (previewArgb ushr 8) and 0xFF
                        val bByte = previewArgb and 0xFF
                        val hexLabel = if (aByte == 255) {
                            String.format(Locale.US, "#%02X%02X%02X", rByte, gByte, bByte)
                        } else {
                            String.format(Locale.US, "#%02X%02X%02X%02X", rByte, gByte, bByte, aByte)
                        }
                        Text(
                            hexLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }
                Button(
                    onClick = {
                        vm.selectColor(previewArgb)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
                ) {
                    Text("Use Color", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))
            ColorSliderRow("H", "${hue.toInt()}°", hue / 360f) { hue = it * 360f }
            ColorSliderRow("S", "${(sat * 100).toInt()}%", sat) { sat = it }
            ColorSliderRow("V", "${(value * 100).toInt()}%", value) { value = it }
            ColorSliderRow("A", "${(alpha * 100).toInt()}%", alpha) { alpha = it }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            // Hue-Shifted Shading Ramp
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Hue-Shifted Ramp", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                OutlinedButton(onClick = {
                    vm.appendRampToPalette(rampColors)
                    vm.selectColor(previewArgb)
                }) {
                    Text("+ Add Ramp to Palette", fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rampColors.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(argb))
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                            .clickable {
                                vm.selectColor(argb)
                                onDismiss()
                            }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Palette Presets", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                PalettePresets.all.forEach { preset ->
                    OutlinedButton(onClick = {
                        vm.applyPalettePreset(preset.colorsArgb)
                        vm.showStatus("Loaded ${preset.name} palette")
                    }) {
                        Text(preset.name, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    valueText: String,
    fraction: Float,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.width(18.dp)
        )
        Slider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = onChange,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.AccentPrimary,
                activeTrackColor = StudioColors.AccentPrimary
            ),
            modifier = Modifier.weight(1f).height(40.dp)
        )
        Text(
            valueText,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = StudioColors.TextMuted,
            modifier = Modifier.width(42.dp)
        )
    }
}

private fun buildHueShiftedRamp(h: Float, s: Float, v: Float): IntArray {
    // 5-step ramp: cool shadow -> mid -> highlight (warm shift toward yellow 60°)
    val steps = listOf(-2, -1, 0, 1, 2)
    return IntArray(steps.size) { idx ->
        val step = steps[idx]
        val nh = when {
            step < 0 -> (h + step * 10f + 360f) % 360f
            step > 0 -> (h + step * 8f) % 360f
            else -> h
        }
        val ns = (s - step * 0.08f).coerceIn(0.08f, 1f)
        val nv = (v + step * 0.16f).coerceIn(0.12f, 1f)
        AndroidColor.HSVToColor(255, floatArrayOf(nh, ns, nv))
    }
}
