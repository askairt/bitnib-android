package com.bitnib.studio.voxel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelGeometryTest {

    private val info = VoxelInfo(width = 32, height = 32, depth = 32)

    // ---- Brush -------------------------------------------------------------

    @Test
    fun brushSizeOneIsTheSingleTargetCell() {
        assertEquals(listOf(VoxelCell(0, 0, 0)), VoxelGeometry.brushOffsets(1, sphere = false))
        assertEquals(listOf(VoxelCell(0, 0, 0)), VoxelGeometry.brushOffsets(1, sphere = true))
    }

    @Test
    fun cubeBrushIsSquareAndCentred() {
        val three = VoxelGeometry.brushOffsets(3, sphere = false)
        assertEquals(27, three.size)
        assertTrue(three.contains(VoxelCell(-1, -1, -1)))
        assertTrue(three.contains(VoxelCell(1, 1, 1)))
        assertEquals(125, VoxelGeometry.brushOffsets(5, sphere = false).size)

        // Even sizes lean towards the negative side, matching the engine's
        // `-(size/2)` origin, so the ghost and the write agree.
        val two = VoxelGeometry.brushOffsets(2, sphere = false)
        assertEquals(8, two.size)
        assertTrue(two.contains(VoxelCell(-1, -1, -1)))
        assertTrue(two.contains(VoxelCell(0, 0, 0)))
        assertFalse(two.contains(VoxelCell(1, 1, 1)))
    }

    @Test
    fun sphereBrushClipsCornersButKeepsEdges() {
        val five = VoxelGeometry.brushOffsets(5, sphere = true)
        assertEquals(81, five.size)
        assertTrue(five.contains(VoxelCell(0, 0, 0)))
        assertTrue(five.contains(VoxelCell(2, 0, 0)))
        assertTrue(five.contains(VoxelCell(1, 1, 1)))
        // 2,2,0 is 8 away from the centre, past the 2.5 radius.
        assertFalse(five.contains(VoxelCell(2, 2, 0)))
        assertFalse(five.contains(VoxelCell(2, 2, 2)))
    }

    @Test
    fun brushSizeIsClampedToTheSupportedRange() {
        assertEquals(1, VoxelGeometry.clampBrushSize(0))
        assertEquals(5, VoxelGeometry.clampBrushSize(99))
        assertEquals(3, VoxelGeometry.clampBrushSize(3))
    }

    @Test
    fun brushCellsFollowTheCursorAndStayInsideTheVolume() {
        val centre = VoxelGeometry.brushCells(VoxelCell(3, 3, 3), 3, sphere = false, info = info)
        assertEquals(27, centre.size)
        assertTrue(centre.contains(VoxelCell(4, 4, 4)))

        val corner = VoxelGeometry.brushCells(VoxelCell(0, 0, 0), 3, sphere = false, info = info)
        assertEquals(8, corner.size)
        assertTrue(corner.all { VoxelMath.isInside(it, info) })
    }

    // ---- Box ---------------------------------------------------------------

    @Test
    fun boxBoundsNormaliseEitherCornerOrder() {
        val forward = VoxelGeometry.boxBounds(VoxelCell(2, 3, 4), VoxelCell(5, 1, 0))
        val reverse = VoxelGeometry.boxBounds(VoxelCell(5, 1, 0), VoxelCell(2, 3, 4))
        assertEquals(forward, reverse)
        assertEquals(VoxelCell(2, 1, 0), forward.min)
        assertEquals(VoxelCell(5, 3, 4), forward.max)
        assertEquals(4, forward.sizeX)
        assertEquals(3, forward.sizeY)
        assertEquals(5, forward.sizeZ)
        assertEquals(60, forward.cellCount)
        assertEquals(54, forward.shellCount)
    }

    @Test
    fun boxCellsAreClippedToTheVolumeFootprint() {
        val clipped = VoxelGeometry.boxCells(
            VoxelCell(30, 30, 30), VoxelCell(34, 34, 34), hollow = false, info = info
        )
        assertEquals(8, clipped.size)
        assertTrue(clipped.all { VoxelMath.isInside(it, info) })
        assertTrue(clipped.contains(VoxelCell(31, 31, 31)))
    }

    @Test
    fun hollowBoxKeepsOnlyTheWalls() {
        val solid = VoxelGeometry.boxCells(VoxelCell(2, 2, 2), VoxelCell(5, 5, 5), false, info)
        val hollow = VoxelGeometry.boxCells(VoxelCell(2, 2, 2), VoxelCell(5, 5, 5), true, info)
        assertEquals(64, solid.size)
        assertEquals(56, hollow.size)
        assertFalse(hollow.contains(VoxelCell(3, 3, 3)))
        assertTrue(hollow.contains(VoxelCell(2, 3, 3)))
    }

    // ---- Line --------------------------------------------------------------

    @Test
    fun lineRunsThroughEveryCellOnTheDominantAxis() {
        val line = VoxelGeometry.lineCells(VoxelCell(0, 0, 0), VoxelCell(5, 0, 0))
        assertEquals(6, line.size)
        assertEquals(VoxelCell(0, 0, 0), line.first())
        assertEquals(VoxelCell(5, 0, 0), line.last())
        assertEquals((0..5).map { VoxelCell(it, 0, 0) }, line)
    }

    @Test
    fun lineIsConnectedAndKeepsBothEndpoints() {
        val from = VoxelCell(1, 2, 3)
        val to = VoxelCell(9, -4, 7)
        val line = VoxelGeometry.lineCells(from, to)
        assertEquals(9, line.size)
        assertEquals(from, line.first())
        assertEquals(to, line.last())
        for (index in 1 until line.size) {
            val previous = line[index - 1]
            val current = line[index]
            val step = maxOf(
                kotlin.math.abs(current.x - previous.x),
                kotlin.math.abs(current.y - previous.y),
                kotlin.math.abs(current.z - previous.z)
            )
            assertEquals("cells must stay 4-connected", 1, step)
        }
    }

    @Test
    fun lineAsymmetricRoundingMatchesTheEngineAccumulator() {
        // Regression for the float-lerp version, which rounded -0.5 towards zero
        // on the JVM and away from zero in C++.
        val line = VoxelGeometry.lineCells(VoxelCell(0, 0, 0), VoxelCell(2, -1, 0))
        assertEquals(listOf(VoxelCell(0, 0, 0), VoxelCell(1, 0, 0), VoxelCell(2, -1, 0)), line)
    }

    @Test
    fun degenerateLineIsTheSingleCellAndRespectsThePreviewBudget() {
        assertEquals(listOf(VoxelCell(4, 4, 4)), VoxelGeometry.lineCells(VoxelCell(4, 4, 4), VoxelCell(4, 4, 4)))
        val capped = VoxelGeometry.lineCells(VoxelCell(0, 0, 0), VoxelCell(999, 0, 0), limit = 64)
        assertEquals(64, capped.size)
    }

    // ---- Sprite quantization and placement ---------------------------------

    @Test
    fun uniqueColorsSkipTransparentPixelsAndKeepOrder() {
        val pixels = intArrayOf(
            0x00000000,
            0xFF112233.toInt(),
            0xFF112233.toInt(),
            0x00FFFFFF,
            0xFF445566.toInt()
        )
        assertEquals(
            listOf(0xFF112233.toInt(), 0xFF445566.toInt()),
            VoxelGeometry.uniqueSpriteColors(pixels)
        )
        assertEquals(1, VoxelGeometry.uniqueSpriteColors(pixels, limit = 1).size)
    }

    @Test
    fun uprightExtrudeStandsTheSpriteOnTheGroundPlane() {
        val pixels = opaqueGrid(width = 4, height = 2)
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(pixels),
            srcWidth = 4,
            srcHeight = 2,
            info = info,
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 3,
            sliceThickness = 1
        )
        assertEquals(24, plan.voxels.size)
        assertEquals(0, plan.outOfBounds)
        // Sprite top row (sy = 0) sits on top of the standing cut-out.
        assertEquals(VoxelCell(14, 1, 15), plan.voxels.first().cell)
        assertTrue(plan.voxels.any { it.cell == VoxelCell(14, 0, 15) })
        assertTrue(plan.voxels.any { it.cell == VoxelCell(17, 1, 17) })
        assertTrue(plan.voxels.all { it.cell.y in 0..1 })
    }

    @Test
    fun flatExtrudeLaysTheSpriteDownAndGrowsUpwards() {
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(opaqueGrid(width = 4, height = 2)),
            srcWidth = 4,
            srcHeight = 2,
            info = info,
            axis = SpriteExtrudeAxis.FLAT_Y,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 2,
            sliceThickness = 1
        )
        assertEquals(16, plan.voxels.size)
        assertEquals(VoxelCell(14, 0, 15), plan.voxels.first().cell)
        assertTrue(plan.voxels.all { it.cell.y in 0..1 })
        assertTrue(plan.voxels.any { it.cell == VoxelCell(17, 1, 16) })
    }

    @Test
    fun layerStackGivesEveryFrameItsOwnSlice() {
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(opaqueGrid(4, 2), opaqueGrid(4, 2)),
            srcWidth = 4,
            srcHeight = 2,
            info = info,
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.LAYER_STACK,
            depth = 16,
            sliceThickness = 2
        )
        assertEquals(16, plan.voxels.size)
        val depths = plan.voxels.map { it.cell.z }.toSortedSet()
        assertEquals(sortedSetOf(15, 17), depths)
    }

    @Test
    fun importClipsPixelsOutsideTheVolumeAndReportsThem() {
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(opaqueGrid(32, 32)),
            srcWidth = 32,
            srcHeight = 32,
            info = VoxelInfo(width = 16, height = 16, depth = 16),
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 1,
            sliceThickness = 1
        )
        assertEquals(256, plan.voxels.size)
        assertEquals(768, plan.outOfBounds)
        assertTrue(plan.voxels.all { VoxelMath.isInside(it.cell, VoxelInfo(16, 16, 16)) })
    }

    @Test
    fun transparentPixelsAreNeverImported() {
        val pixels = IntArray(4) { 0 }
        pixels[0] = 0xFF00FF00.toInt()
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(pixels),
            srcWidth = 2,
            srcHeight = 2,
            info = info,
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 4,
            sliceThickness = 1
        )
        assertEquals(4, plan.voxels.size)
        assertEquals(listOf(0xFF00FF00.toInt()), plan.uniqueColors)
        assertTrue(plan.voxels.all { it.color == 0xFF00FF00.toInt() })
    }

    @Test
    fun paletteSlotsFromQuantizationTravelWithThePlan() {
        val pixels = intArrayOf(0xFFAA0000.toInt(), 0xFF00AA00.toInt())
        val plan = VoxelGeometry.planSpriteImport(
            frames = listOf(pixels),
            srcWidth = 2,
            srcHeight = 1,
            info = info,
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 1,
            sliceThickness = 1,
            slots = mapOf(0xFFAA0000.toInt() to 12, 0xFF00AA00.toInt() to 13)
        )
        assertEquals(listOf(12, 13), plan.voxels.map { it.slot })
    }

    @Test
    fun emptySpriteProducesAnEmptyPlan() {
        val plan = VoxelGeometry.planSpriteImport(
            frames = emptyList(),
            srcWidth = 4,
            srcHeight = 4,
            info = info,
            axis = SpriteExtrudeAxis.UPRIGHT_Z,
            mode = SpriteExtrudeMode.EXTRUDE,
            depth = 4,
            sliceThickness = 1
        )
        assertTrue(plan.isEmpty)

        val transparent = VoxelGeometry.planSpriteImport(
            frames = listOf(IntArray(16)),
            srcWidth = 4,
            srcHeight = 4,
            info = info,
            axis = SpriteExtrudeAxis.FLAT_Y,
            mode = SpriteExtrudeMode.LAYER_STACK,
            depth = 4,
            sliceThickness = 1
        )
        assertTrue(transparent.isEmpty)
    }

    private fun opaqueGrid(width: Int, height: Int): IntArray =
        IntArray(width * height) { index -> 0xFF000000.toInt() or (index + 1) }
}
