package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

class ShaderModConfigTest {

    private fun luminance(color: FloatArray): Float =
        0.2126f * color[0] + 0.7152f * color[1] + 0.0722f * color[2]

    // ---- Presets -----------------------------------------------------------

    @Test
    fun fiveSelectablePresetsAndACustomState() {
        assertEquals(5, ShaderPreset.chips.size)
        assertEquals(
            listOf("Vanilla", "BSL-Warm", "Night", "Clay", "Fast"),
            ShaderPreset.chips.map { it.chipLabel }
        )
        assertFalse(ShaderPreset.CUSTOM.selectable)
    }

    @Test
    fun presetTableMatchesTheShaderModSpec() {
        val vanilla = ShaderModMath.presetDefaults(ShaderPreset.VANILLA)
        assertEquals(ShadowQuality.MED, vanilla.shadows)
        assertTrue(vanilla.aoEnabled)
        assertFalse(vanilla.bloom)
        assertTrue(vanilla.waterGlassFx)
        assertTrue(vanilla.skyAndFog)
        assertFalse(vanilla.unlit)

        val warm = ShaderModMath.presetDefaults(ShaderPreset.BSL_WARM)
        assertEquals(ShadowQuality.HIGH, warm.shadows)
        assertTrue(warm.aoEnabled && warm.bloom && warm.waterGlassFx && warm.skyAndFog)
        assertTrue("golden hour must sit low", warm.sunElevationDeg < 20f)

        val night = ShaderModMath.presetDefaults(ShaderPreset.NIGHT_EMISSIVE)
        assertEquals(ShadowQuality.MED, night.shadows)
        assertTrue(night.bloom)
        assertTrue("Night bloom is the strong one", night.bloomStrength > warm.bloomStrength)
        assertTrue(night.sunElevationDeg < 0f)

        val clay = ShaderModMath.presetDefaults(ShaderPreset.TOY_CLAY)
        assertEquals(ShadowQuality.MED, clay.shadows)
        assertEquals(1f, clay.aoStrength, 1e-4f)
        assertFalse(clay.bloom)
        assertFalse(clay.waterGlassFx)
        assertFalse(clay.skyAndFog)
        assertTrue("clay needs a rim term", clay.rimStrength > 0.2f)

        val fast = ShaderModMath.presetDefaults(ShaderPreset.UNLIT_FAST)
        assertEquals(ShadowQuality.OFF, fast.shadows)
        assertFalse(fast.aoEnabled)
        assertFalse(fast.bloom)
        assertFalse(fast.waterGlassFx)
        assertFalse(fast.skyAndFog)
        assertTrue(fast.unlit)
    }

    @Test
    fun unlitModeFoldsEveryExpensivePassAway() {
        val fast = ShaderModMath.presetDefaults(ShaderPreset.UNLIT_FAST)
        assertFalse(fast.shadowsEnabled)
        assertFalse(fast.bloomActive)
        assertFalse(fast.waterGlassActive)
        assertEquals(0f, fast.fogDensity, 1e-6f)
        assertFalse(fast.toneMapEnabled())

        val lit = ShaderModMath.presetDefaults(ShaderPreset.VANILLA)
        assertTrue(lit.shadowsEnabled)
        assertTrue(lit.waterGlassActive)
        assertTrue(lit.fogDensity > 0f)
        assertTrue(lit.toneMapEnabled())
    }

    @Test
    fun individualOverridesBecomeCustom() {
        val base = ShaderModConfig()
        assertEquals(ShaderPreset.CUSTOM, base.withAo(false).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withBloom(true).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withShadowQuality(ShadowQuality.HIGH).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withWaterGlassFx(false).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withSkyAndFog(false).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withUnlit(true).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withSunElevation(10f).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withSunAzimuth(10f).preset)
        assertEquals(ShaderPreset.CUSTOM, base.withExposure(1f).preset)
    }

    @Test
    fun viewPreferencesSurvivePresetAndOverrideChanges() {
        val base = ShaderModConfig()
        assertEquals(ShaderPreset.VANILLA, base.withGrid(false).preset)
        assertEquals(ShaderPreset.VANILLA, base.withOrthographic(true).preset)

        val tuned = base.withOrthographic(true).withGrid(false)
        val next = tuned.withPreset(ShaderPreset.NIGHT_EMISSIVE)
        assertTrue(next.orthographic)
        assertFalse(next.gridEnabled)
        assertEquals(ShaderPreset.NIGHT_EMISSIVE, next.preset)
        assertEquals(-14f, next.sunElevationDeg, 1e-4f)

        // The AO override keeps the ortho/grid preferences too.
        assertTrue(tuned.withAo(false).orthographic)
        assertFalse(tuned.withAo(false).gridEnabled)
    }

    @Test
    fun shaderValuesClampIntoRange() {
        val low = ShaderModConfig().withSunElevation(-400f)
        assertEquals(ShaderModConfig.MIN_SUN_ELEVATION, low.sunElevationDeg, 1e-4f)
        val high = ShaderModConfig().withSunElevation(400f)
        assertEquals(ShaderModConfig.MAX_SUN_ELEVATION, high.sunElevationDeg, 1e-4f)
        assertEquals(270f, ShaderModConfig().withSunAzimuth(-90f).sunAzimuthDeg, 1e-3f)
        assertEquals(ShaderModConfig.MAX_EXPOSURE_EV, ShaderModConfig().withExposure(9f).exposureEv, 1e-4f)
    }

    @Test
    fun shadowQualityCyclesOffMedHigh() {
        assertEquals(ShadowQuality.MED, ShadowQuality.OFF.next())
        assertEquals(ShadowQuality.HIGH, ShadowQuality.MED.next())
        assertEquals(ShadowQuality.OFF, ShadowQuality.HIGH.next())
        assertEquals(1024, ShadowQuality.MED.resolution)
        assertEquals(2048, ShadowQuality.HIGH.resolution)
        assertFalse(ShadowQuality.OFF.isEnabled)
    }

    @Test
    fun exposureGainDoublesPerStop() {
        assertEquals(1f, ShaderModMath.exposureGain(0f), 1e-4f)
        assertEquals(2f, ShaderModMath.exposureGain(1f), 1e-4f)
        assertEquals(0.5f, ShaderModMath.exposureGain(-1f), 1e-4f)
        assertEquals(1.5f, ShaderModConfig().withExposure(0.585f).exposureGain(), 1e-2f)
    }

    // ---- Sun ---------------------------------------------------------------

    @Test
    fun sunDirectionIsUnitLengthAndFollowsTheYawConvention() {
        val noon = ShaderModMath.sunDirection(90f, 123f)
        assertEquals(0f, noon.x, 1e-4f)
        assertEquals(1f, noon.y, 1e-4f)
        assertEquals(0f, noon.z, 1e-4f)

        val horizonSouth = ShaderModMath.sunDirection(0f, 0f)
        assertEquals(1f, horizonSouth.z, 1e-4f)
        val horizonEast = ShaderModMath.sunDirection(0f, 90f)
        assertEquals(1f, horizonEast.x, 1e-4f)

        for (elevation in listOf(-15f, 0f, 24f, 52f, 90f)) {
            for (azimuth in listOf(0f, 45f, 135f, 270f, 359f)) {
                val direction = ShaderModMath.sunDirection(elevation, azimuth)
                assertEquals("elev=$elevation az=$azimuth", 1f, direction.length(), 1e-3f)
            }
        }
    }

    @Test
    fun nightKeyLightIsTheMoonAndComesFromAbove() {
        val sun = ShaderModMath.sunDirection(-14f, 300f)
        assertTrue("the sun is below the horizon at night", sun.y < 0f)
        val light = ShaderModMath.lightDirection(-14f, 300f)
        assertTrue("the key light must still come from above", light.y > 0f)
        assertEquals(-sun.x, light.x, 1e-4f)
        assertEquals(-sun.y, light.y, 1e-4f)
        assertEquals(-sun.z, light.z, 1e-4f)

        val day = ShaderModMath.lightDirection(52f, 135f)
        val daySun = ShaderModMath.sunDirection(52f, 135f)
        assertEquals(daySun.y, day.y, 1e-4f)
    }

    @Test
    fun bounceLightIsOppositeTheKeyAndLifted() {
        val bounce = ShaderModMath.bounceDirection(9f, 250f)
        assertEquals(1f, bounce.length(), 1e-3f)
        assertTrue("fill light must be soft from above", bounce.y > 0.4f)
        val key = ShaderModMath.lightDirection(9f, 250f)
        assertTrue("fill comes from the far side", key.x * bounce.x + key.z * bounce.z < 0f)
    }

    @Test
    fun nightKeyLightIsCoolAndDayKeyLightIsWarm() {
        val moon = ShaderModMath.sunColor(-14f)
        assertTrue("moonlight must be cool, got ${moon.toList()}", moon[2] > moon[0] + 0.2f)
        assertEquals(1f, ShaderModMath.nightFactor(-14f), 1e-4f)

        val noon = ShaderModMath.sunColor(52f)
        assertTrue(noon[0] > 0.9f)
        assertTrue(noon[0] >= noon[2])
        assertEquals(0f, ShaderModMath.nightFactor(52f), 1e-4f)

        val golden = ShaderModMath.sunColor(8f)
        assertTrue("golden hour must be warm", golden[0] - golden[2] > 0.3f)

        assertTrue(luminance(moon) < luminance(noon))
    }

    @Test
    fun skyGradientDarkensTowardsNight() {
        assertTrue(luminance(ShaderModMath.skyZenith(-14f)) < luminance(ShaderModMath.skyZenith(52f)) * 0.25f)
        assertTrue(luminance(ShaderModMath.skyHorizon(-14f)) < luminance(ShaderModMath.skyHorizon(52f)))
        assertTrue(luminance(ShaderModMath.groundColor(-14f)) < luminance(ShaderModMath.groundColor(52f)))
        assertTrue("golden horizon is the warm end", ShaderModMath.skyHorizon(8f)[0] > ShaderModMath.skyZenith(8f)[0])
        assertTrue("day zenith is the blue end", ShaderModMath.skyZenith(52f)[2] > ShaderModMath.skyZenith(52f)[0])
    }

    @Test
    fun skyPaletteHasNoJumpsBetweenKeyframes() {
        var previous = ShaderModMath.skyZenith(-90f)
        var elevation = -90f
        while (elevation <= 90f) {
            val current = ShaderModMath.skyZenith(elevation)
            for (channel in 0..2) {
                assertTrue(
                    "skyZenith jumped at $elevation: $previous -> $current",
                    abs(current[channel] - previous[channel]) < 0.05f
                )
            }
            previous = current
            elevation += 1f
        }
    }

    @Test
    fun discIsSmallerAtNight() {
        assertTrue(ShaderModMath.discSize(-14f) < ShaderModMath.discSize(52f))
        val moonDisc = ShaderModMath.discColor(-14f)
        assertTrue(moonDisc[2] >= moonDisc[0])
    }

    // ---- Shadow frustum ----------------------------------------------------

    @Test
    fun boundingRadiusIsTheHalfDiagonal() {
        assertEquals(sqrt(3f) * 16f, ShaderModMath.boundingRadius(32, 32, 32), 1e-3f)
        assertEquals(sqrt(3f) * 64f, ShaderModMath.boundingRadius(128, 128, 128), 1e-3f)
        assertTrue(ShaderModMath.boundingRadius(0, 0, 0) > 0f)
    }

    @Test
    fun texelWorldSizeCoversTheFrustum() {
        val texel = ShaderModMath.texelWorldSize(50f, 1024)
        assertEquals(100f / 1024f, texel, 1e-6f)
        // Doubling the resolution halves the texel.
        assertEquals(texel / 2f, ShaderModMath.texelWorldSize(50f, 2048), 1e-6f)
    }

    @Test
    fun texelSnappingQuantisesToTheNearestGridLine() {
        val texel = ShaderModMath.texelWorldSize(50f, 1024)
        assertEquals(0f, ShaderModMath.snapToTexel(0.01f, texel), 1e-6f)
        assertEquals(0f, ShaderModMath.snapToTexel(texel * 0.4f, texel), 1e-4f)
        assertEquals(texel, ShaderModMath.snapToTexel(texel * 0.6f, texel), 1e-4f)
        assertEquals(-texel, ShaderModMath.snapToTexel(-texel * 0.6f, texel), 1e-4f)
        assertEquals(3f * texel, ShaderModMath.snapToTexel(texel * 3.1f, texel), 1e-4f)
        // Degenerate grid: leave the value alone rather than dividing by zero.
        assertEquals(2.5f, ShaderModMath.snapToTexel(2.5f, 0f), 1e-5f)
    }

    @Test
    fun shadowFrustumDoesNotCrawlForSubTexelMovement() {
        val radius = 40f
        val resolution = 1024
        val halfExtent = radius * ShaderModMath.SHADOW_MARGIN
        val texel = ShaderModMath.texelWorldSize(halfExtent, resolution)
        // Phase the centre onto a known quarter-texel so the rounding is deterministic.
        val phased = { value: Float -> floor(value / texel) * texel + 0.25f * texel }
        val base = Vec3(phased(16f), phased(16f), 16f)
        val light = Vec3(0f, 0f, 1f)

        val anchor = ShaderModMath.buildShadowLightSpace(base, radius, light, resolution)
        val nudged = ShaderModMath.buildShadowLightSpace(
            base + Vec3(0.2f * texel, 0.2f * texel, 0.2f * texel), radius, light, resolution
        )
        assertEquals("a sub-texel pan must not move the shadow grid", anchor.snappedX, nudged.snappedX, 1e-4f)
        assertEquals(anchor.snappedY, nudged.snappedY, 1e-4f)
        assertEquals(anchor.texelWorldSize, nudged.texelWorldSize, 1e-6f)

        // ...and a full texel of movement advances the grid by exactly one texel.
        val stepped = ShaderModMath.buildShadowLightSpace(
            base + Vec3(0.6f * texel, 0.6f * texel, 0f), radius, light, resolution
        )
        assertEquals(texel, abs(stepped.snappedX - anchor.snappedX), 1e-4f)
        assertEquals(texel, abs(stepped.snappedY - anchor.snappedY), 1e-4f)
    }

    @Test
    fun shadowFrustumFitsTheWholeVolume() {
        val center = Vec3(16f, 16f, 16f)
        val radius = ShaderModMath.boundingRadius(32, 32, 32)
        val light = ShaderModMath.lightDirection(45f, 135f)
        val space = ShaderModMath.buildShadowLightSpace(center, radius, light, 2048)

        for (x in listOf(0f, 32f)) {
            for (y in listOf(0f, 32f)) {
                for (z in listOf(0f, 32f)) {
                    val clip = ShaderModMath.transformPoint(space.viewProj, Vec3(x, y, z))
                    assertTrue("corner $x,$y,$z x=${clip.x}", abs(clip.x) <= 1f)
                    assertTrue("corner $x,$y,$z y=${clip.y}", abs(clip.y) <= 1f)
                    assertTrue("corner $x,$y,$z z=${clip.z}", clip.z >= -1.001f && clip.z <= 1.001f)
                }
            }
        }
    }

    @Test
    fun shadowFrustumIsStableWhateverTheCameraDoes() {
        val center = Vec3(16f, 16f, 16f)
        val radius = ShaderModMath.boundingRadius(32, 32, 32)
        val light = ShaderModMath.lightDirection(28f, 135f)
        val first = ShaderModMath.buildShadowLightSpace(center, radius, light, 1024)
        val second = ShaderModMath.buildShadowLightSpace(center, radius, light, 1024)
        assertEquals(first.snappedX, second.snappedX, 1e-5f)
        assertEquals(first.snappedY, second.snappedY, 1e-5f)
        for (index in first.viewProj.indices) {
            assertEquals(first.viewProj[index], second.viewProj[index], 1e-5f)
        }
        // A tighter fit uses smaller texels, so edges get sharper rather than moving.
        val high = ShaderModMath.buildShadowLightSpace(center, radius, light, 2048)
        assertEquals(first.texelWorldSize / 2f, high.texelWorldSize, 1e-6f)
    }

    // ---- Turntable ---------------------------------------------------------

    @Test
    fun turntableStepsEvenlyThroughAFullTurn() {
        val frames = 24
        val start = 45f
        assertEquals(45f, ShaderModMath.turntableYawDegrees(start, 0, frames), 1e-3f)
        assertEquals(135f, ShaderModMath.turntableYawDegrees(start, 6, frames), 1e-3f)
        assertEquals(225f, ShaderModMath.turntableYawDegrees(start, 12, frames), 1e-3f)
        assertEquals(315f, ShaderModMath.turntableYawDegrees(start, 18, frames), 1e-3f)

        var previous = ShaderModMath.turntableYawDegrees(start, 0, frames)
        for (frame in 1 until frames) {
            val current = ShaderModMath.turntableYawDegrees(start, frame, frames)
            val step = ((current - previous) + 360f) % 360f
            assertEquals("step at frame $frame", 15f, step, 1e-3f)
            previous = current
        }
        // Looping back to frame 0 closes the 360 with the same step.
        val wrap = ((ShaderModMath.turntableYawDegrees(start, 0, frames) - previous) + 360f) % 360f
        assertEquals(15f, wrap, 1e-3f)
    }

    @Test
    fun turntableFpsAndDurationAreConsistent() {
        assertEquals(2000L, ShaderModMath.turntableDurationMs(24, 12))
        assertEquals(2000L, ShaderModMath.turntableDurationMs(48, 24))
        assertEquals(83, ShaderModMath.frameDurationMs(12))
        assertEquals(41, ShaderModMath.frameDurationMs(24))
        assertEquals(33, ShaderModMath.frameDurationMs(30))
    }
}
