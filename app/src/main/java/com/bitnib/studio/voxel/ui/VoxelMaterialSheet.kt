package com.bitnib.studio.voxel.ui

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.bitnib.studio.ui.ImmersiveDialogEffect
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.VoxelColor
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import java.util.Locale

private enum class ColorChannelMode(val label: String) { HSV("HSV"), RGB("RGB") }

/**
 * Palette-linked PBR editor for the active voxel slot.
 *
 * Every control writes straight through to the engine, so the viewport updates
 * while a slider is still moving. Colour and the PBR scalars live in the 256x2
 * palette LUT and therefore need no remesh; switching a slot between an opaque
 * and a translucent family re-buckets its faces and is the only control here
 * that rebuilds chunk meshes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoxelMaterialSheet(vm: VoxelViewModel, onDismiss: () -> Unit) {
    val slot = vm.activeSlot
    val initial = remember(slot) { vm.activeMaterial() }
    val initialHsv = remember(slot) {
        FloatArray(3).also { AndroidColor.colorToHSV(initial.colorArgb, it) }
    }

    var hue by remember(slot) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(slot) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(slot) { mutableFloatStateOf(initialHsv[2]) }
    var red by remember(slot) { mutableFloatStateOf(VoxelColor.red(initial.colorArgb).toFloat()) }
    var green by remember(slot) { mutableFloatStateOf(VoxelColor.green(initial.colorArgb).toFloat()) }
    var blue by remember(slot) { mutableFloatStateOf(VoxelColor.blue(initial.colorArgb).toFloat()) }
    var channelMode by remember(slot) { mutableStateOf(ColorChannelMode.HSV) }

    var type by remember(slot) { mutableStateOf(initial.type) }
    var roughness by remember(slot) { mutableFloatStateOf(initial.roughness) }
    var metallic by remember(slot) { mutableFloatStateOf(initial.metallic) }
    var emission by remember(slot) { mutableFloatStateOf(initial.emission) }
    var opacity by remember(slot) { mutableFloatStateOf(initial.opacity) }
    var ior by remember(slot) { mutableFloatStateOf(initial.ior) }

    val previewArgb = AndroidColor.HSVToColor(
        255,
        floatArrayOf(hue, saturation, value)
    )

    fun pushColor() {
        val argb = AndroidColor.HSVToColor(255, floatArrayOf(hue, saturation, value))
        red = VoxelColor.red(argb).toFloat()
        green = VoxelColor.green(argb).toFloat()
        blue = VoxelColor.blue(argb).toFloat()
        vm.updateActiveMaterial(colorArgb = argb)
    }

    fun pushRgb() {
        val argb = AndroidColor.rgb(
            red.toInt().coerceIn(0, 255),
            green.toInt().coerceIn(0, 255),
            blue.toInt().coerceIn(0, 255)
        )
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
        vm.updateActiveMaterial(colorArgb = argb)
    }

    fun pushType(next: VoxelMaterialType) {
        type = next
        val defaults = MATERIAL_DEFAULTS[next] ?: return
        roughness = defaults.roughness
        metallic = defaults.metallic
        emission = defaults.emission
        opacity = defaults.opacity
        ior = defaults.ior
            vm.updateActiveMaterial(
                type = next,
                roughness = roughness,
                metallic = metallic,
                emission = emission,
                opacity = opacity,
                ior = ior
            )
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(previewArgb))
                        .border(2.dp, Color.White, RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Slot #$slot  ${type.badge}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        hexLabel(previewArgb, opacity),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted
                    )
                }
                HudButton(
                    label = "Done",
                    active = true,
                    onClick = onDismiss,
                    modifier = Modifier.size(width = 72.dp, height = 44.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            Text("Material Type", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                VoxelMaterialType.entries.forEach { candidate ->
                    HudButton(
                        label = candidate.name.lowercase().replaceFirstChar { it.uppercase() },
                        active = type == candidate,
                        onClick = { pushType(candidate) },
                        modifier = Modifier
                            .height(44.dp)
                            .width(88.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Color", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ColorChannelMode.entries.forEach { mode ->
                        HudButton(
                            label = mode.label,
                            active = channelMode == mode,
                            onClick = { channelMode = mode },
                            modifier = Modifier.size(width = 52.dp, height = 44.dp)
                        )
                    }
                }
            }

            when (channelMode) {
                ColorChannelMode.HSV -> {
                    MaterialSliderRow("H", "${hue.toInt()}\u00B0", hue / 360f) {
                        hue = it * 360f
                        pushColor()
                    }
                    MaterialSliderRow("S", "${(saturation * 100).toInt()}%", saturation) {
                        saturation = it
                        pushColor()
                    }
                    MaterialSliderRow("V", "${(value * 100).toInt()}%", value) {
                        value = it
                        pushColor()
                    }
                }

                ColorChannelMode.RGB -> {
                    MaterialSliderRow("R", red.toInt().toString(), red / 255f) {
                        red = it * 255f
                        pushRgb()
                    }
                    MaterialSliderRow("G", green.toInt().toString(), green / 255f) {
                        green = it * 255f
                        pushRgb()
                    }
                    MaterialSliderRow("B", blue.toInt().toString(), blue / 255f) {
                        blue = it * 255f
                        pushRgb()
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                QUICK_SWATCHES.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(argb))
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                            .clickable {
                                val hsv = FloatArray(3)
                                AndroidColor.colorToHSV(argb, hsv)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                                pushColor()
                            }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))
            Text("Surface", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(2.dp))

            MaterialSliderRow("Rgh", format(roughness), roughness) {
                roughness = it
                vm.updateActiveMaterial(roughness = it)
            }
            MaterialSliderRow("Met", format(metallic), metallic) {
                metallic = it
                vm.updateActiveMaterial(metallic = it)
            }
            MaterialSliderRow("Emi", format(emission), emission / MAX_EMISSION) {
                emission = it * MAX_EMISSION
                vm.updateActiveMaterial(emission = emission)
            }
            MaterialSliderRow("Opa", format(opacity), opacity) {
                opacity = it
                vm.updateActiveMaterial(opacity = it)
            }
            MaterialSliderRow(
                "IOR",
                format(ior),
                (ior - MIN_IOR) / (MAX_IOR - MIN_IOR)
            ) {
                ior = MIN_IOR + it * (MAX_IOR - MIN_IOR)
                vm.updateActiveMaterial(ior = ior)
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HudButton(
                    label = "Reset ${type.name.lowercase()} defaults",
                    active = false,
                    onClick = {
                        MATERIAL_DEFAULTS[type]?.let { defaults ->
                            roughness = defaults.roughness
                            metallic = defaults.metallic
                            emission = defaults.emission
                            opacity = defaults.opacity
                            ior = defaults.ior
                            vm.updateActiveMaterial(
                                roughness = roughness,
                                metallic = metallic,
                                emission = emission,
                                opacity = opacity,
                                ior = ior
                            )
                        }
                    },
                    modifier = Modifier.height(44.dp)
                )
            }
            // Keeps the last control clear of the bottom-edge system gesture strip.
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun MaterialSliderRow(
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
            modifier = Modifier.width(34.dp)
        )
        Slider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = onChange,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.AccentPrimary,
                activeTrackColor = StudioColors.AccentPrimary
            ),
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
        )
        Text(
            valueText,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = StudioColors.TextMuted,
            modifier = Modifier.width(46.dp)
        )
    }
}

private fun format(value: Float): String = String.format(Locale.US, "%.2f", value)

private fun hexLabel(argb: Int, opacity: Float): String {
    val r = VoxelColor.red(argb)
    val g = VoxelColor.green(argb)
    val b = VoxelColor.blue(argb)
    val a = (opacity.coerceIn(0f, 1f) * 255f).toInt()
    return if (a >= 255) {
        String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    } else {
        String.format(Locale.US, "#%02X%02X%02X \u00B7 %d%%", r, g, b, (opacity * 100).toInt())
    }
}

private const val MAX_EMISSION = 4f
private const val MIN_IOR = 1.0f
private const val MAX_IOR = 2.5f

/** Sensible PBR starting points per material family. */
private val MATERIAL_DEFAULTS: Map<VoxelMaterialType, VoxelMaterial> = mapOf(
    VoxelMaterialType.MATTE to VoxelMaterial(0, 0, VoxelMaterialType.MATTE, 0.85f, 0f, 0f, 1f, 1.45f),
    VoxelMaterialType.METAL to VoxelMaterial(0, 0, VoxelMaterialType.METAL, 0.28f, 1f, 0f, 1f, 1.6f),
    VoxelMaterialType.GLASS to VoxelMaterial(0, 0, VoxelMaterialType.GLASS, 0.06f, 0f, 0f, 0.3f, 1.5f),
    VoxelMaterialType.WATER to VoxelMaterial(0, 0, VoxelMaterialType.WATER, 0.08f, 0f, 0f, 0.55f, 1.33f),
    VoxelMaterialType.EMISSIVE to VoxelMaterial(0, 0, VoxelMaterialType.EMISSIVE, 0.4f, 0f, 1.2f, 1f, 1.45f)
)

private val QUICK_SWATCHES = intArrayOf(
    0xFFFFFFFF.toInt(), 0xFFD3D9E1.toInt(), 0xFF7D8797.toInt(), 0xFF101216.toInt(),
    0xFFFF6B4A.toInt(), 0xFFFFC0A0.toInt(), 0xFFFF5FD2.toInt(), 0xFFAC7AD6.toInt(),
    0xFF3E72C4.toInt(), 0xFF2AA5B0.toInt(), 0xFF4AA35C.toInt(), 0xFFE0B24A.toInt(),
    0xFFC47444.toInt(), 0xFFD9A47C.toInt(), 0xFFF472B6.toInt(), 0xFF67E8F9.toInt()
)
