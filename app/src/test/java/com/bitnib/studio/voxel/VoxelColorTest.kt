package com.bitnib.studio.voxel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelColorTest {

    @Test
    fun channelsUnpackFromArgb() {
        val argb = 0xFF3366CC.toInt()
        assertEquals(0x33, VoxelColor.red(argb))
        assertEquals(0x66, VoxelColor.green(argb))
        assertEquals(0xCC, VoxelColor.blue(argb))
        assertEquals(0xFF, VoxelColor.alpha(argb))
    }

    @Test
    fun glFloatsKeepChannelOrder() {
        val floats = VoxelColor.argbFloats(0xFF804020.toInt())
        assertEquals(0x80 / 255f, floats[0], 1e-5f)
        assertEquals(0x40 / 255f, floats[1], 1e-5f)
        assertEquals(0x20 / 255f, floats[2], 1e-5f)
        assertEquals(1f, floats[3], 1e-5f)
    }

    @Test
    fun withAlphaReplacesOnlyTheAlphaByte() {
        val result = VoxelColor.withAlpha(0xFF112233.toInt(), 0.5f)
        assertEquals(0x80, VoxelColor.alpha(result))
        assertEquals(0x11, VoxelColor.red(result))
        assertEquals(0x22, VoxelColor.green(result))
        assertEquals(0x33, VoxelColor.blue(result))
    }

    @Test
    fun withAlphaClampsOutOfRangeFractions() {
        assertEquals(0, VoxelColor.alpha(VoxelColor.withAlpha(0xFFFFFFFF.toInt(), -3f)))
        assertEquals(255, VoxelColor.alpha(VoxelColor.withAlpha(0x00000000, 9f)))
    }

    @Test
    fun ghostArgbStaysTranslucentAndKeepsTheHue() {
        val ghost = VoxelColor.ghostArgb(0xFFFF6B4A.toInt(), 0.35f)
        assertTrue(VoxelColor.alpha(ghost) in 80..100)
        assertEquals(0xFF6B4A, ghost and 0xFFFFFF)
    }

    @Test
    fun badgeTextStaysReadableOnBothEnds() {
        assertEquals(0xFF101216.toInt(), VoxelColor.badgeTextArgb(0xFFFFFFFF.toInt()))
        assertEquals(0xFFF4F6FA.toInt(), VoxelColor.badgeTextArgb(0xFF000000.toInt()))
    }

    @Test
    fun mixInterpolatesEndpointsAndMidpoint() {
        assertEquals(0xFF000000.toInt(), VoxelColor.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), VoxelColor.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF808080.toInt(), VoxelColor.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
    }

    @Test
    fun materialTypesCarryTheirPassRouting() {
        assertTrue(VoxelMaterialType.GLASS.isTranslucent)
        assertTrue(VoxelMaterialType.WATER.isTranslucent)
        assertEquals(false, VoxelMaterialType.MATTE.isTranslucent)
        assertEquals(false, VoxelMaterialType.METAL.isTranslucent)
        assertEquals(false, VoxelMaterialType.EMISSIVE.isTranslucent)
    }

    @Test
    fun materialTypesAndToolKindsRoundTripThroughNativeIds() {
        VoxelMaterialType.entries.forEach {
            assertEquals(it, VoxelMaterialType.fromNativeId(it.nativeId))
        }
        VoxelToolKind.entries.forEach {
            assertEquals(it, VoxelToolKind.fromNativeId(it.nativeId))
        }
        assertEquals(VoxelMaterialType.MATTE, VoxelMaterialType.fromNativeId(99))
    }

    @Test
    fun badgesStayShortEnoughForThePaletteStrip() {
        VoxelMaterialType.entries.forEach { assertTrue(it.badge.length <= 2) }
        assertEquals("M", VoxelMaterialType.MATTE.badge)
        assertEquals("G", VoxelMaterialType.GLASS.badge)
        assertEquals("W", VoxelMaterialType.WATER.badge)
        assertEquals("\u2726", VoxelMaterialType.EMISSIVE.badge)
    }
}
