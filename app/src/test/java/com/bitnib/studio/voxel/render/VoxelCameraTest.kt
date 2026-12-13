package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.VoxelInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelCameraTest {

    private val info = VoxelInfo(width = 32, height = 32, depth = 32)

    /** Independent column-major multiply, so the test does not lean on the camera's own matrix code. */
    private fun transform(matrix: FloatArray, point: Vec3): FloatArray {
        val x = matrix[0] * point.x + matrix[4] * point.y + matrix[8] * point.z + matrix[12]
        val y = matrix[1] * point.x + matrix[5] * point.y + matrix[9] * point.z + matrix[13]
        val z = matrix[2] * point.x + matrix[6] * point.y + matrix[10] * point.z + matrix[14]
        val w = matrix[3] * point.x + matrix[7] * point.y + matrix[11] * point.z + matrix[15]
        return floatArrayOf(x, y, z, w)
    }

    @Test
    fun frontPresetLooksDownPositiveZ() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val direction = camera.orbitDirection()
        assertEquals(0f, direction.x, 1e-4f)
        assertEquals(0f, direction.y, 1e-4f)
        assertEquals(1f, direction.z, 1e-4f)
    }

    @Test
    fun sideAndTopPresetsFaceTheirAxes() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.RIGHT, info)
        assertEquals(1f, camera.orbitDirection().x, 1e-3f)
        assertEquals(0f, camera.orbitDirection().y, 1e-4f)

        camera.applyPreset(CameraPreset.TOP, info)
        assertTrue(camera.orbitDirection().y > 0.99f)
    }

    @Test
    fun everyAxisPresetPointsAtItsOwnSide() {
        val camera = VoxelCamera()
        val expected = mapOf(
            CameraPreset.FRONT to Vec3(0f, 0f, 1f),
            CameraPreset.BACK to Vec3(0f, 0f, -1f),
            CameraPreset.RIGHT to Vec3(1f, 0f, 0f),
            CameraPreset.LEFT to Vec3(-1f, 0f, 0f)
        )
        for ((preset, direction) in expected) {
            camera.applyPreset(preset, info)
            assertEquals(preset.label, direction.x, camera.orbitDirection().x, 1e-3f)
            assertEquals(preset.label, direction.y, camera.orbitDirection().y, 1e-3f)
            assertEquals(preset.label, direction.z, camera.orbitDirection().z, 1e-3f)
        }

        camera.applyPreset(CameraPreset.TOP, info)
        assertTrue(camera.orbitDirection().y > 0.99f)
        camera.applyPreset(CameraPreset.BOTTOM, info)
        assertTrue(camera.orbitDirection().y < -0.99f)
    }

    @Test
    fun increasingPitchLiftsTheEyeAboveTheTarget() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val groundLevel = camera.eye().y - camera.target.y

        camera.orbit(0f, 20f)
        assertTrue("pitch must lift the eye", camera.eye().y - camera.target.y > groundLevel)

        camera.orbit(0f, -40f)
        assertTrue("negative pitch must drop the eye", camera.eye().y - camera.target.y < groundLevel)
    }

    @Test
    fun orientTowardSnapsYawAndPitchWithoutMovingTheTarget() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        val target = camera.target
        val distance = camera.distance

        camera.orientToward(210f, -35f)

        assertEquals(210f, camera.yawDeg, 1e-3f)
        assertEquals(-35f, camera.pitchDeg, 1e-3f)
        assertEquals(target, camera.target)
        assertEquals(distance, camera.distance, 1e-4f)
        // Alias yaw still normalises into 0..360 like every other camera write.
        camera.orientToward(-90f, 0f)
        assertEquals(270f, camera.yawDeg, 1e-3f)
    }

    @Test
    fun pitchClampsAndYawWraps() {
        val camera = VoxelCamera()
        camera.pitchDeg = 200f
        assertEquals(VoxelCamera.MAX_PITCH_DEG, camera.pitchDeg, 1e-4f)
        camera.yawDeg = -90f
        assertEquals(270f, camera.yawDeg, 1e-3f)
    }

    @Test
    fun orbitTargetStaysCentredInTheFrustum() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        val aspect = 16f / 9f
        val clip = transform(camera.viewProjection(aspect), camera.target)
        assertTrue(clip[3] > 0f)
        assertEquals(0f, clip[0] / clip[3], 1e-3f)
        assertEquals(0f, clip[1] / clip[3], 1e-3f)
    }

    @Test
    fun centreRayIsTheViewDirectionFromTheEye() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        val ray = camera.screenToRay(0f, 0f, 1.5f)
        val forward = camera.forward()
        val eye = camera.eye()
        assertEquals(forward.x, ray.direction.x, 1e-4f)
        assertEquals(forward.y, ray.direction.y, 1e-4f)
        assertEquals(forward.z, ray.direction.z, 1e-4f)
        assertEquals(eye.x, ray.origin.x, 1e-4f)
        assertEquals(eye.z, ray.origin.z, 1e-4f)
    }

    @Test
    fun edgeRaysTiltTowardTheirViewportCorner() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        assertTrue(camera.screenToRay(1f, 0f, 1f).direction.x > 0f)
        assertTrue(camera.screenToRay(0f, 1f, 1f).direction.y > 0f)
        assertTrue(camera.screenToRay(0f, -1f, 1f).direction.z < 0f)
    }

    @Test
    fun panSlidesTheTargetAgainstTheDrag() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val before = camera.target
        camera.pan(10f, 0f, 1000)
        assertTrue(camera.target.x < before.x)
        assertEquals(before.z, camera.target.z, 1e-3f)
        assertEquals(0f, camera.forward().y, 1e-3f)
    }

    @Test
    fun zoomKeepsDistanceInsideItsLimits() {
        val camera = VoxelCamera()
        camera.zoomBy(0.0001f)
        assertTrue(camera.distance >= VoxelCamera.MIN_DISTANCE)
        assertTrue(camera.distance <= VoxelCamera.MAX_DISTANCE)
        repeat(40) { camera.zoomBy(5f) }
        assertEquals(VoxelCamera.MIN_DISTANCE, camera.distance, 1e-3f)
        repeat(200) { camera.zoomBy(0.2f) }
        assertEquals(VoxelCamera.MAX_DISTANCE, camera.distance, 1e-3f)
    }

    @Test
    fun fitDistanceGrowsWithTheVolume() {
        val camera = VoxelCamera()
        val small = camera.fitDistance(VoxelInfo(16, 16, 16))
        val large = camera.fitDistance(VoxelInfo(128, 128, 128))
        assertTrue(large > small * 4f)
    }

    @Test
    fun fitPresetRestoresIsoFraming() {
        val camera = VoxelCamera()
        camera.yawDeg = 200f
        camera.pitchDeg = -40f
        camera.distance = 5f
        camera.target = Vec3(-30f, -30f, -30f)

        camera.applyPreset(CameraPreset.FIT, info)

        assertEquals(VoxelCamera.ISO_YAW_DEG, camera.yawDeg, 1e-3f)
        assertEquals(VoxelCamera.ISO_PITCH_DEG, camera.pitchDeg, 1e-3f)
        assertEquals(camera.fitDistance(info), camera.distance, 1e-3f)
        assertEquals(info.width / 2f, camera.target.x, 1e-3f)
        assertEquals(info.height * 0.38f, camera.target.y, 1e-3f)
        assertEquals(info.depth / 2f, camera.target.z, 1e-3f)
    }

    @Test
    fun fitPresetIsNotANoOpWhenAlreadyFitted() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        camera.orbit(120f, -50f)

        camera.applyPreset(CameraPreset.FIT, info)

        assertEquals(VoxelCamera.ISO_YAW_DEG, camera.yawDeg, 1e-3f)
        assertEquals(VoxelCamera.ISO_PITCH_DEG, camera.pitchDeg, 1e-3f)
    }

    @Test
    fun matrixProductIsColumnMajor() {
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        assertArrayEquals(identity, VoxelCamera.multiply(identity, identity), 1e-6f)

        val translate = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            5f, 6f, 7f, 1f
        )
        val translated = transform(VoxelCamera.multiply(translate, identity), Vec3(1f, 2f, 3f))
        assertEquals(6f, translated[0], 1e-5f)
        assertEquals(8f, translated[1], 1e-5f)
        assertEquals(10f, translated[2], 1e-5f)
    }
}
