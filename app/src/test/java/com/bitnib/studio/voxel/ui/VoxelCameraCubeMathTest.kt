package com.bitnib.studio.voxel.ui

import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.render.VoxelCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelCameraCubeMathTest {

    private val info = VoxelInfo(width = 32, height = 32, depth = 32)

    @Test
    fun cubeHasEightCornersAndTwelveEdges() {
        assertEquals(8, VoxelCameraCubeMath.CORNERS.size)
        assertEquals(12, VoxelCameraCubeMath.EDGES.size)
        assertEquals(12, VoxelCameraCubeMath.EDGES.toSet().size)
        for ((from, to) in VoxelCameraCubeMath.EDGES) {
            assertTrue(from in 0 until 8)
            assertTrue(to in 0 until 8)
        }
    }

    @Test
    fun projectionUsesAnOrthonormalCameraBasis() {
        for (yaw in intArrayOf(0, 37, 90, 180, 271)) {
            for (pitch in intArrayOf(-89, -45, 0, 28, 89)) {
                val yawF = yaw.toFloat()
                val pitchF = pitch.toFloat()
                val right = VoxelCameraCubeMath.rightAxis(yawF)
                val up = VoxelCameraCubeMath.upAxis(yawF, pitchF)
                val eye = VoxelCameraCubeMath.eyeDirection(yawF, pitchF)
                assertEquals(1f, right.length(), 1e-3f)
                assertEquals(1f, up.length(), 1e-3f)
                assertEquals(1f, eye.length(), 1e-3f)
                assertEquals(0f, right.dot(up), 1e-3f)
                assertEquals(0f, right.dot(eye), 1e-3f)
                assertEquals(0f, up.dot(eye), 1e-3f)
            }
        }
    }

    @Test
    fun frontViewProjectsTheCubeWithoutRotation() {
        val corner = VoxelCameraCubeMath.project(Vec3(1f, 1f, 1f), 0f, 0f)
        assertEquals(1f, corner.x, 1e-4f)
        assertEquals(1f, corner.y, 1e-4f)
        assertEquals(1f, corner.depth, 1e-4f)
    }

    @Test
    fun theCornerFacingTheEyeHasTheGreatestDepth() {
        val yaw = 45f
        val pitch = 28f
        val projected = VoxelCameraCubeMath.CORNERS
            .mapIndexed { index, corner -> index to VoxelCameraCubeMath.project(corner, yaw, pitch) }
        val nearest = projected.maxByOrNull { it.second.depth }
        assertEquals(VoxelCameraCubeMath.CORNERS[7], VoxelCameraCubeMath.CORNERS[nearest!!.first])
        val farthest = projected.minByOrNull { it.second.depth }
        assertEquals(VoxelCameraCubeMath.CORNERS[0], VoxelCameraCubeMath.CORNERS[farthest!!.first])
    }

    @Test
    fun projectionStaysInsideTheGizmoBounds() {
        for (point in VoxelCameraCubeMath.projectAll(33f, -17f)) {
            assertTrue(kotlin.math.abs(point.x) <= 1.75f)
            assertTrue(kotlin.math.abs(point.y) <= 1.75f)
            assertTrue(kotlin.math.abs(point.depth) <= 1.75f)
        }
    }

    @Test
    fun eachPresetShotIsRecognisedAsItself() {
        val camera = VoxelCamera()
        for (preset in listOf(
            CameraPreset.ISO,
            CameraPreset.FRONT,
            CameraPreset.BACK,
            CameraPreset.LEFT,
            CameraPreset.RIGHT,
            CameraPreset.TOP,
            CameraPreset.BOTTOM
        )) {
            camera.applyPreset(preset, info)
            assertEquals(
                preset.label,
                preset,
                VoxelCameraCubeMath.nearestPreset(camera.yawDeg, camera.pitchDeg)
            )
        }
    }

    @Test
    fun nearAxisViewsSnapAndOffAxisViewsReportFreeOrbit() {
        assertEquals(CameraPreset.FRONT, VoxelCameraCubeMath.nearestPreset(12f, 5f))
        assertEquals(CameraPreset.RIGHT, VoxelCameraCubeMath.nearestPreset(100f, -10f))
        assertEquals(CameraPreset.BACK, VoxelCameraCubeMath.nearestPreset(196f, 0f))
        assertEquals(CameraPreset.LEFT, VoxelCameraCubeMath.nearestPreset(280f, 0f))
        assertEquals(CameraPreset.FRONT, VoxelCameraCubeMath.nearestPreset(350f, 0f))
        assertEquals(CameraPreset.ISO, VoxelCameraCubeMath.nearestPreset(45f, 28f))
        assertEquals(CameraPreset.TOP, VoxelCameraCubeMath.nearestPreset(210f, 89f))
        assertEquals(CameraPreset.BOTTOM, VoxelCameraCubeMath.nearestPreset(3f, -89f))

        // Ground-level 45 degree orbit is between two side shots: free, not Iso.
        assertNull(VoxelCameraCubeMath.nearestPreset(45f, 0f))
        assertNull(VoxelCameraCubeMath.nearestPreset(135f, 0f))
        assertNull(VoxelCameraCubeMath.nearestPreset(45f, -60f))
    }

    @Test
    fun angularDeltaTakesTheShortWayAround() {
        assertEquals(20f, VoxelCameraCubeMath.angularDelta(350f, 10f), 1e-4f)
        assertEquals(-20f, VoxelCameraCubeMath.angularDelta(10f, 350f), 1e-4f)
        assertEquals(0f, VoxelCameraCubeMath.angularDelta(270f, 270f), 1e-4f)
        assertEquals(90f, VoxelCameraCubeMath.angularDelta(180f, 270f), 1e-4f)
    }
}
