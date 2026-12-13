package com.bitnib.studio.voxel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelMathTest {

    private val info = VoxelInfo(width = 32, height = 32, depth = 32)
    private val oddInfo = VoxelInfo(width = 33, height = 33, depth = 33)

    private val surfaceHit =
        VoxelRaycastHit(true, false, 5, 6, 7, 0, 1, 0, 5, 7, 7)

    @Test
    fun chunkIndexUsesFloorDivision() {
        assertEquals(0, VoxelMath.chunkIndex(0))
        assertEquals(0, VoxelMath.chunkIndex(15))
        assertEquals(1, VoxelMath.chunkIndex(16))
        assertEquals(-1, VoxelMath.chunkIndex(-1))
        assertEquals(15, VoxelMath.chunkLocal(-1))
        assertEquals(0, VoxelMath.chunkLocal(16))
    }

    @Test
    fun chunkCountRoundsUpToWholeChunks() {
        assertEquals(1, VoxelMath.chunkCountFor(1))
        assertEquals(1, VoxelMath.chunkCountFor(16))
        assertEquals(2, VoxelMath.chunkCountFor(17))
        assertEquals(8, VoxelMath.chunkCountFor(128))
    }

    @Test
    fun boundsCheckRejectsEveryNegativeAxis() {
        assertTrue(VoxelMath.isInside(VoxelCell(0, 0, 0), info))
        assertTrue(VoxelMath.isInside(VoxelCell(31, 31, 31), info))
        assertEquals(false, VoxelMath.isInside(VoxelCell(32, 0, 0), info))
        assertEquals(false, VoxelMath.isInside(VoxelCell(0, -1, 0), info))
        assertEquals(false, VoxelMath.isInside(VoxelCell(0, 0, 32), info))
    }

    @Test
    fun symmetryExpandsToEightCellsWhenOffCentre() {
        val cells = VoxelMath.symmetryTargets(VoxelCell(2, 3, 4), info, true, true, true)
        assertEquals(8, cells.size)
        assertTrue(cells.contains(VoxelCell(2, 3, 4)))
        assertTrue(cells.contains(VoxelCell(29, 28, 27)))
    }

    @Test
    fun symmetryCollapsesOnItsOwnMirror() {
        val cells = VoxelMath.symmetryTargets(VoxelCell(16, 16, 16), oddInfo, true, true, true)
        assertEquals(1, cells.size)
        assertEquals(VoxelCell(16, 16, 16), cells[0])
    }

    @Test
    fun symmetryFlagsAreIndependent() {
        val single = VoxelMath.symmetryTargets(VoxelCell(4, 4, 4), info, false, false, false)
        assertEquals(1, single.size)
        val mirroredX = VoxelMath.symmetryTargets(VoxelCell(4, 4, 4), info, true, false, false)
        assertEquals(2, mirroredX.size)
        assertTrue(mirroredX.contains(VoxelCell(27, 4, 4)))
    }

    @Test
    fun axisLockPinsTheAnchoredCoordinate() {
        val locked = VoxelMath.applyAxisLock(surfaceHit, AxisLock.Y, VoxelCell(0, 9, 0))
        assertEquals(9, locked.voxelY)
        assertEquals(9, locked.placeY)
        assertEquals(0, locked.normalY)
        assertEquals(5, locked.voxelX)
        assertEquals(7, locked.voxelZ)
        assertEquals(false, locked.isGroundPlane)
    }

    @Test
    fun axisLockNeedsAnAnchorToDoAnything() {
        assertEquals(surfaceHit, VoxelMath.applyAxisLock(surfaceHit, AxisLock.X, null))
        assertEquals(surfaceHit, VoxelMath.applyAxisLock(surfaceHit, AxisLock.NONE, VoxelCell(1, 1, 1)))
    }

    @Test
    fun attachAndSurfaceTargetsResolveDifferentCells() {
        assertEquals(VoxelCell(5, 7, 7), VoxelMath.attachTarget(surfaceHit, info))
        assertEquals(VoxelCell(5, 6, 7), VoxelMath.surfaceTarget(surfaceHit, info))
    }

    @Test
    fun targetsOutsideTheVolumeAreRejected() {
        val outside = VoxelRaycastHit(true, false, 5, 32, 7, 0, 1, 0, 5, 33, 7)
        assertNull(VoxelMath.attachTarget(outside, info))
        assertNull(VoxelMath.surfaceTarget(outside, info))
        assertNull(VoxelMath.attachTarget(null, info))
        assertNull(VoxelMath.surfaceTarget(null, info))

        val aboveSurface = VoxelRaycastHit(true, false, 5, 31, 7, 0, 1, 0, 5, 32, 7)
        assertEquals(VoxelCell(5, 31, 7), VoxelMath.surfaceTarget(aboveSurface, info))
        assertNull(VoxelMath.attachTarget(aboveSurface, info))
    }

    @Test
    fun coordinateReadoutFallsBackWhenNothingIsHit() {
        assertEquals("5, 6, 7", VoxelMath.formatCoordinates(surfaceHit))
        val plane = VoxelRaycastHit(true, true, 3, 0, 4, 0, 1, 0, 3, 0, 4)
        assertEquals("3, 0, 4", VoxelMath.formatCoordinates(plane))
        assertEquals("- - -", VoxelMath.formatCoordinates(null))
        assertEquals(
            "- - -",
            VoxelMath.formatCoordinates(VoxelRaycastHit(false, false, -1, -1, -1, 0, 0, 0, 0, 0, 0))
        )
    }

    @Test
    fun snapIntoBoundsPullsCellsBackInsideTheVolume() {
        assertEquals(VoxelCell(0, 31, 0), VoxelMath.snapIntoBounds(VoxelCell(-1, 40, -3), info))
        assertEquals(VoxelCell(5, 6, 7), VoxelMath.snapIntoBounds(VoxelCell(5, 6, 7), info))
        assertEquals(VoxelCell(0, 0, 0), VoxelMath.snapIntoBounds(VoxelCell(0, 0, 0), VoxelInfo(1, 1, 1)))
    }

    @Test
    fun groundPlaneHitsSnapIntoTheFootprintAfterClear() {
        // An empty volume only offers the y = 0 plane, and the Iso framing lands
        // the screen centre a fraction of a voxel past the corner: the raw hit is
        // (-1, 0, -1), which used to make the next tap do nothing at all.
        val raw = VoxelRaycastHit(true, true, -1, 0, -1, 0, 1, 0, -1, 0, -1)
        assertNull(VoxelMath.attachTarget(raw, info))

        val snapped = VoxelMath.snapPlaneHit(raw, info)
        assertEquals(VoxelCell(0, 0, 0), VoxelMath.attachTarget(snapped, info))
        assertEquals(0, snapped.voxelX)
        assertEquals(0, snapped.voxelZ)
        assertEquals(1, snapped.normalY)
        assertTrue(snapped.isGroundPlane)
        assertEquals("0, 0, 0", VoxelMath.formatCoordinates(snapped))
    }

    @Test
    fun snappingLeavesSurfaceHitsAndInBoundsPlanesAlone() {
        assertEquals(surfaceHit, VoxelMath.snapPlaneHit(surfaceHit, info))

        val inside = VoxelRaycastHit(true, true, 3, 0, 4, 0, 1, 0, 3, 0, 4)
        assertEquals(inside, VoxelMath.snapPlaneHit(inside, info))
    }
}
