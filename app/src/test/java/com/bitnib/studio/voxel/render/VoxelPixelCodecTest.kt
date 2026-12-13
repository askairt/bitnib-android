package com.bitnib.studio.voxel.render

import org.junit.Assert.assertEquals
import org.junit.Test

class VoxelPixelCodecTest {

    @Test
    fun argbPackingMatchesAndroidBitmaps() {
        assertEquals(0xFF102030.toInt(), VoxelPixelCodec.packArgb(0x10, 0x20, 0x30, 0xFF))
        assertEquals(0x80112233.toInt(), VoxelPixelCodec.packArgb(0x11, 0x22, 0x33, 0x80))
        assertEquals(0x00000000, VoxelPixelCodec.packArgb(0, 0, 0, 0))
    }

    @Test
    fun abgrPackingMatchesTheGifEncoderByteOrder() {
        val packed = VoxelPixelCodec.packAbgr(0x10, 0x20, 0x30, 0xFF)
        // GifEncoder reads byte 0 as red, byte 1 as green, byte 2 as blue.
        assertEquals(0x10, packed and 0xFF)
        assertEquals(0x20, (packed ushr 8) and 0xFF)
        assertEquals(0x30, (packed ushr 16) and 0xFF)
        assertEquals(0xFF, (packed ushr 24) and 0xFF)
        assertEquals(0xFF302010.toInt(), packed)
    }

    @Test
    fun readbackFlipsRowsToTopDown() {
        // glReadPixels hands back the bottom row first: red, green / blue, white.
        val bytes = byteArrayOf(
            255.toByte(), 0, 0, 255.toByte(),
            0, 255.toByte(), 0, 255.toByte(),
            0, 0, 255.toByte(), 255.toByte(),
            255.toByte(), 255.toByte(), 255.toByte(), 255.toByte()
        )
        val argb = VoxelPixelCodec.rgbaBottomUpToArgb(bytes, 2, 2, opaque = true)
        assertEquals(VoxelPixelCodec.packArgb(0, 0, 255, 255), argb[0])
        assertEquals(VoxelPixelCodec.packArgb(255, 255, 255, 255), argb[1])
        assertEquals(VoxelPixelCodec.packArgb(255, 0, 0, 255), argb[2])
        assertEquals(VoxelPixelCodec.packArgb(0, 255, 0, 255), argb[3])

        val abgr = VoxelPixelCodec.rgbaBottomUpToAbgr(bytes, 2, 2)
        assertEquals(VoxelPixelCodec.packAbgr(0, 0, 255, 255), abgr[0])
        assertEquals(VoxelPixelCodec.packAbgr(255, 0, 0, 255), abgr[2])
    }

    @Test
    fun transparentSnapshotsKeepTheirAlpha() {
        val bytes = byteArrayOf(
            10, 20, 30, 0,
            40, 50, 60, 255.toByte()
        )
        val transparent = VoxelPixelCodec.rgbaBottomUpToArgb(bytes, 2, 1, opaque = false)
        assertEquals(0, (transparent[0] ushr 24) and 0xFF)
        assertEquals(255, (transparent[1] ushr 24) and 0xFF)

        val opaque = VoxelPixelCodec.rgbaBottomUpToArgb(bytes, 2, 1, opaque = true)
        assertEquals(255, (opaque[0] ushr 24) and 0xFF)
    }

    @Test
    fun toLinearMatchesTheShaderDecode() {
        assertEquals(0f, VoxelPixelCodec.toLinear(0f), 1e-6f)
        assertEquals(1f, VoxelPixelCodec.toLinear(1f), 1e-6f)
        assertEquals(0.2176f, VoxelPixelCodec.toLinear(0.5f), 1e-3f)
        assertEquals(0f, VoxelPixelCodec.toLinear(-1f), 1e-6f)
    }
}
