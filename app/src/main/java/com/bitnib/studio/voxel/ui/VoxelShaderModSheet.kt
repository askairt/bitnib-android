package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.render.ShadowQuality
import com.bitnib.studio.voxel.render.ShaderModConfig
import com.bitnib.studio.voxel.render.ShaderModMath
import com.bitnib.studio.voxel.render.ShaderPreset
import java.util.Locale

/**
 * The Phase 3 ShaderMod control surface: five presets, the individual
 * performance toggles, the sun placement and exposure, and the gesture legend
 * for the active navigation mode.
 *
 * Everything writes straight through to [VoxelViewModel.shaderMod] so the
 * viewport updates while a slider is still moving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoxelShaderModSheet(vm: VoxelViewModel, onDismiss: () -> Unit) {
    val config = vm.shaderMod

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "ShaderMod",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        "${config.preset.label} \u00B7 ${config.preset.mood}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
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
            Text("Preset", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                ShaderPreset.chips.forEach { preset ->
                    HudButton(
                        label = preset.chipLabel,
                        active = config.preset == preset,
                        onClick = { vm.setShaderPreset(preset) },
                        modifier = Modifier
                            .height(44.dp)
                            .width(78.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Text("Navigation", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VoxelCursorMode.entries.forEach { mode ->
                    HudButton(
                        label = mode.label,
                        active = vm.cursorMode == mode,
                        onClick = { vm.selectCursorMode(mode) },
                        modifier = Modifier
                            .height(44.dp)
                            .width(84.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                vm.cursorMode.hint,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextMuted
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Text("Pipeline", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Shadows",
                    fontSize = 12.sp,
                    color = StudioColors.TextMuted,
                    modifier = Modifier.width(64.dp)
                )
                ShadowQuality.entries.forEach { quality ->
                    HudButton(
                        label = quality.label,
                        active = config.shadows == quality,
                        onClick = { vm.setShadowQuality(quality) },
                        modifier = Modifier
                            .height(44.dp)
                            .width(64.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            ToggleRow(
                first = ToggleSpec("Voxel AO", config.aoEnabled) { vm.toggleAo() },
                second = ToggleSpec("Bloom", config.bloom) { vm.toggleBloom() }
            )
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                first = ToggleSpec("Water/Glass FX", config.waterGlassFx) { vm.toggleWaterGlassFx() },
                second = ToggleSpec("Sky & Fog", config.skyAndFog) { vm.toggleSkyAndFog() }
            )
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                first = ToggleSpec(
                    if (config.orthographic) "Ortho" else "Persp",
                    config.orthographic
                ) { vm.toggleProjection() },
                second = ToggleSpec("Grid", config.gridEnabled) { vm.toggleGrid() }
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Unlit fast path",
                fontSize = 11.sp,
                color = StudioColors.TextMuted
            )
            Spacer(Modifier.height(4.dp))
            HudButton(
                label = if (config.unlit) "Unlit: on" else "Unlit: off",
                active = config.unlit,
                onClick = { vm.toggleUnlitFast() },
                modifier = Modifier
                    .height(44.dp)
                    .width(140.dp)
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Text("Sun & Exposure", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(2.dp))
            ShaderSliderRow(
                label = "Elev",
                valueText = "${config.sunElevationDeg.toInt()}\u00B0",
                fraction = (config.sunElevationDeg - ShaderModConfig.MIN_SUN_ELEVATION) /
                    (ShaderModConfig.MAX_SUN_ELEVATION - ShaderModConfig.MIN_SUN_ELEVATION)
            ) {
                vm.setSunElevation(
                    ShaderModConfig.MIN_SUN_ELEVATION +
                        it * (ShaderModConfig.MAX_SUN_ELEVATION - ShaderModConfig.MIN_SUN_ELEVATION)
                )
            }
            ShaderSliderRow(
                label = "Azim",
                valueText = "${config.sunAzimuthDeg.toInt()}\u00B0",
                fraction = config.sunAzimuthDeg / 360f
            ) {
                vm.setSunAzimuth(it * 360f)
            }
            ShaderSliderRow(
                label = "Expo",
                valueText = String.format(Locale.US, "%+.2f", config.exposureEv),
                fraction = (config.exposureEv - ShaderModConfig.MIN_EXPOSURE_EV) /
                    (ShaderModConfig.MAX_EXPOSURE_EV - ShaderModConfig.MIN_EXPOSURE_EV)
            ) {
                vm.setExposure(
                    ShaderModConfig.MIN_EXPOSURE_EV +
                        it * (ShaderModConfig.MAX_EXPOSURE_EV - ShaderModConfig.MIN_EXPOSURE_EV)
                )
            }

            Spacer(Modifier.height(6.dp))
            SunPreview(vm)

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val defaults = ShaderModMath.presetDefaults(ShaderPreset.VANILLA)
                HudButton(
                    label = "Reset Vanilla look",
                    active = false,
                    onClick = { vm.setShaderPreset(ShaderPreset.VANILLA) },
                    modifier = Modifier.height(44.dp)
                )
                HudButton(
                    label = "Fit camera",
                    active = false,
                    onClick = { vm.fitCamera() },
                    modifier = Modifier.height(44.dp)
                )
                if (config.sunElevationDeg != defaults.sunElevationDeg) {
                    HudButton(
                        label = "Sun 52\u00B0",
                        active = false,
                        onClick = { vm.setSunElevation(defaults.sunElevationDeg) },
                        modifier = Modifier.height(44.dp)
                    )
                }
            }

            // Keeps the last control clear of the bottom-edge system gesture strip.
            Spacer(Modifier.height(72.dp))
        }
    }
}

private class ToggleSpec(val label: String, val active: Boolean, val onClick: () -> Unit)

@Composable
private fun ToggleRow(first: ToggleSpec, second: ToggleSpec) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        HudButton(
            label = first.label,
            active = first.active,
            onClick = first.onClick,
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
        )
        HudButton(
            label = second.label,
            active = second.active,
            onClick = second.onClick,
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
        )
    }
}

/** Small sun/moon readout so the two angle sliders have a visible consequence. */
@Composable
private fun SunPreview(vm: VoxelViewModel) {
    val config = vm.shaderMod
    val sun = vm.sunDirection()
    val discColor = ShaderModMath.discColor(config.sunElevationDeg)
    val discArgb = android.graphics.Color.rgb(
        (discColor[0] * 255f).toInt().coerceIn(0, 255),
        (discColor[1] * 255f).toInt().coerceIn(0, 255),
        (discColor[2] * 255f).toInt().coerceIn(0, 255)
    )
    val zenith = ShaderModMath.skyZenith(config.sunElevationDeg)
    val skyArgb = android.graphics.Color.rgb(
        (zenith[0] * 255f).toInt().coerceIn(0, 255),
        (zenith[1] * 255f).toInt().coerceIn(0, 255),
        (zenith[2] * 255f).toInt().coerceIn(0, 255)
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(skyArgb))
                .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(discArgb))
            )
        }
        Text(
            "light ${if (vm.isNightLighting()) "moon" else "sun"}  " +
                String.format(Locale.US, "dir %.2f, %.2f, %.2f", sun[0], sun[1], sun[2]),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = StudioColors.TextMuted
        )
    }
}

@Composable
private fun ShaderSliderRow(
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
            modifier = Modifier.width(38.dp)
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
            modifier = Modifier.width(52.dp)
        )
    }
}
