package com.bitnib.studio.voxel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the MagicaVoxel `.vox` v150 contract that `voxel/vox_io.cpp` implements.
 * The mirror codec is pure Kotlin, so this runs on the JVM with no native
 * library; the on-device smoke test verifies the real codec's byte output.
 */
class VoxCodecTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun palette(): IntArray = IntArray(256) { slot ->
        argb(0xFF, slot, 255 - slot, (slot * 7) and 0xFF)
    }

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun id(bytes: ByteArray, offset: Int): String =
        String(bytes, offset, 4, Charsets.US_ASCII)

    @Test
    fun headerIsVoxVersion150() {
        val bytes = VoxTestCodec.write(
            width = 8, height = 4, depth = 6,
            voxels = emptyList(),
            paletteArgb = palette()
        )
        assertEquals("VOX ", id(bytes, 0))
        assertEquals(150, leInt(bytes, 4))
        assertEquals("MAIN", id(bytes, 8))
        assertEquals(0, leInt(bytes, 12))
        // The MAIN container is the last chunk and its children cover the tail.
        val childrenSize = leInt(bytes, 16)
        assertEquals(bytes.size, 8 + 12 + childrenSize)
    }

    @Test
    fun sizeChunkUsesMagicaVoxelAxisOrder() {
        // Bitnib is Y-up: (width, height, depth) = (8, 4, 6) becomes
        // MagicaVoxel (x, y, z) = (8, 6, 4).
        val parsed = VoxTestCodec.parse(
            VoxTestCodec.write(
                width = 8, height = 4, depth = 6,
                voxels = emptyList(),
                paletteArgb = palette()
            )
        )
        assertEquals(8, parsed.sizeX)
        assertEquals(6, parsed.sizeY)
        assertEquals(4, parsed.sizeZ)
    }

    @Test
    fun xyziSwapsYAndZAndRoundTrips() {
        val source = listOf(
            VoxTestCodec.Voxel(1, 2, 3, 7),
            VoxTestCodec.Voxel(0, 0, 0, 1),
            VoxTestCodec.Voxel(31, 15, 9, 255)
        )
        val parsed = VoxTestCodec.parse(
            VoxTestCodec.write(
                width = 32, height = 32, depth = 32,
                voxels = source,
                paletteArgb = palette()
            )
        )
        // Stored as (x, z, y): the Bitnib Y-up axis is MagicaVoxel's Z-up axis.
        assertEquals(1, parsed.voxels[0].x)
        assertEquals(3, parsed.voxels[0].y)
        assertEquals(2, parsed.voxels[0].z)
        assertEquals(7, parsed.voxels[0].slot)
        assertEquals(9, parsed.voxels[2].y)
        assertEquals(15, parsed.voxels[2].z)
        assertEquals(source, parsed.bitnibVoxels())
    }

    @Test
    fun rgbaCarriesSlotMinusOnePaletteEntry() {
        val colors = palette()
        colors[7] = argb(0xFF, 0x12, 0x34, 0x56)
        colors[200] = argb(0xFF, 0xAB, 0xCD, 0xEF)
        val parsed = VoxTestCodec.parse(
            VoxTestCodec.write(
                width = 4, height = 4, depth = 4,
                voxels = listOf(VoxTestCodec.Voxel(1, 1, 1, 7)),
                paletteArgb = colors
            )
        )
        assertEquals(256, parsed.paletteArgb.size)
        assertEquals(colors[7], parsed.paletteArgb[6])
        assertEquals(colors[200], parsed.paletteArgb[199])
    }

    @Test
    fun matlChunksCarryEveryMaterialFamily() {
        val matls = listOf(
            VoxTestCodec.Matl(1, "_diffuse", 0.85f, 1.45f, 0f, 1f),
            VoxTestCodec.Matl(2, "_metal", 0.25f, 1.45f, 0f, 1f),
            VoxTestCodec.Matl(3, "_glass", 0.10f, 1.52f, 0f, 0.6f),
            VoxTestCodec.Matl(4, "_glass", 0.06f, 1.33f, 0f, 0.8f),
            VoxTestCodec.Matl(5, "_emit", 0.40f, 1.45f, 1.7f, 1f)
        )
        val parsed = VoxTestCodec.parse(
            VoxTestCodec.write(
                width = 4, height = 4, depth = 4,
                voxels = listOf(VoxTestCodec.Voxel(1, 1, 1, 1)),
                paletteArgb = palette(),
                matls = matls
            )
        )
        assertEquals(5, parsed.matls.size)
        assertEquals("_diffuse", parsed.matls[0].type)
        assertEquals("_metal", parsed.matls[1].type)
        assertEquals("_glass", parsed.matls[2].type)
        // Water rides the glass type with a low roughness and a 1.33 IOR.
        assertEquals("_glass", parsed.matls[3].type)
        assertTrue(parsed.matls[3].rough < 0.15f)
        assertEquals(1.33f, parsed.matls[3].ior, 0.001f)
        assertEquals("_emit", parsed.matls[4].type)
        assertEquals(1.7f, parsed.matls[4].emit, 0.001f)
    }

    @Test
    fun unknownChunksWithChildrenAreSkippedCleanly() {
        val pack = Triple("PACK", byteArrayOf(1, 0, 0, 0), ByteArray(0))
        // nTRN carries nested children, so the skip must honour content AND
        // children sizes rather than just the content.
        val nestedChildren = VoxTestCodec.write(
            width = 1, height = 1, depth = 1,
            voxels = emptyList(),
            paletteArgb = IntArray(256) { 0xFF000000.toInt() }
        )
        val sceneGraph = Triple("nTRN", ByteArray(16) { it.toByte() }, nestedChildren)
        val note = Triple("NOTE", "hello bitnib".toByteArray(), ByteArray(0))
        val layer = Triple("LAYR", ByteArray(4), ByteArray(8))
        val voxels = listOf(VoxTestCodec.Voxel(2, 3, 4, 9))
        val parsed = VoxTestCodec.parse(
            VoxTestCodec.write(
                width = 16, height = 16, depth = 16,
                voxels = voxels,
                paletteArgb = palette(),
                extraChunks = listOf(pack, sceneGraph, note, layer)
            )
        )
        assertEquals(voxels, parsed.bitnibVoxels())
        assertEquals(16, parsed.sizeX)
    }

    @Test
    fun roundTripKeepsPaletteAndVoxelSet() {
        val colors = palette()
        val voxels = buildList {
            for (z in 0 until 5) {
                for (y in 0 until 5) {
                    for (x in 0 until 5) {
                        if ((x + y + z) % 3 == 0) {
                            add(VoxTestCodec.Voxel(x, y, z, 1 + ((x + y + z) % 5)))
                        }
                    }
                }
            }
        }
        val bytes = VoxTestCodec.write(8, 8, 8, voxels, colors)
        val parsed = VoxTestCodec.parse(bytes)
        assertEquals(voxels.toSet(), parsed.bitnibVoxels().toSet())
        for (slot in 1..255) {
            assertEquals(colors[slot], parsed.paletteArgb[slot - 1])
        }
    }
}
