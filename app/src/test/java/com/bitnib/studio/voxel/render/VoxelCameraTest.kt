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

    /** Projects a world point to NDC through the camera's own view-projection. */
    private fun project(camera: VoxelCamera, point: Vec3, aspect: Float): FloatArray {
        val clip = transform(camera.viewProjection(aspect), point)
        val w = if (abs(clip[3]) < 1e-6f) 1e-6f else clip[3]
        return floatArrayOf(clip[0] / w, clip[1] / w)
    }

    private fun abs(value: Float): Float = if (value < 0f) -value else value

    @Test
    fun draggingRightMovesTheModelRightOnScreen() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val handle = camera.target
        val before = project(camera, handle, 1f)

        camera.pan(120f, 0f, 1000)

        val after = project(camera, handle, 1f)
        assertTrue("model must follow the finger right, ndc ${after[0]} vs ${before[0]}", after[0] > before[0] + 0.05f)
        assertEquals(before[1], after[1], 1e-3f)
    }

    @Test
    fun draggingDownMovesTheModelDownOnScreen() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val handle = camera.target
        val before = project(camera, handle, 1f)

        camera.pan(0f, 120f, 1000)

        val after = project(camera, handle, 1f)
        assertTrue("model must follow the finger down, ndc ${after[1]} vs ${before[1]}", after[1] < before[1] - 0.05f)
        assertEquals(before[0], after[0], 1e-3f)
    }

    @Test
    fun panUsesTheCameraBasisOnARotatedView() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        val right = camera.right()
        val up = camera.up()
        val forward = camera.forward()
        val before = camera.target

        camera.pan(80f, 0f, 1000)
        val horizontal = camera.target - before
        assertTrue("right drag must travel along -right", horizontal.dot(right) < 0f)
        assertEquals("pan must stay in the view plane", 0f, horizontal.dot(forward), 1e-3f)

        camera.pan(0f, 80f, 1000)
        val vertical = camera.target - before - horizontal
        assertTrue("down drag must travel along +up", vertical.dot(up) > 0f)
        assertEquals(0f, vertical.dot(forward), 1e-3f)
    }

    @Test
    fun panScaleMatchesTheTargetPlane() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        val before = camera.target
        // One screen-height drag should slide the world by the visible height at
        // the target plane, which is 2 * distance * tan(fov/2).
        camera.pan(0f, 1000f, 1000)
        assertEquals(2f * camera.orthoHalfHeight, (camera.target - before).length(), 1e-2f)
    }

    // ---- Orthographic projection -------------------------------------------

    @Test
    fun orthographicProjectionKeepsTheTargetCentredAndFramed() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        camera.orthographic = true

        val centred = project(camera, camera.target, 1.5f)
        assertEquals(0f, centred[0], 1e-3f)
        assertEquals(0f, centred[1], 1e-3f)

        // A point exactly one ortho half-height above the target lands on the top
        // edge, which is the same framing the perspective projection gives at the
        // target depth, so toggling projection never re-frames the model.
        val top = camera.target + camera.up() * camera.orthoHalfHeight
        assertEquals(1f, project(camera, top, 1.5f)[1], 1e-3f)
        camera.orthographic = false
        assertEquals(1f, project(camera, top, 1.5f)[1], 1e-2f)
    }

    @Test
    fun orthographicMatrixHasNoPerspectiveDivide() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        camera.orthographic = true
        val matrix = camera.projectionMatrix(1.5f)
        // Column-major: row 3 of the third column must stay 0 and w stays 1.
        assertEquals(0f, matrix[11], 1e-6f)
        val clip = transform(matrix, camera.target)
        assertEquals(1f, clip[3], 1e-6f)
    }

    @Test
    fun orthographicRaysAreParallelAndSlideAcrossTheViewPlane() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        camera.orthographic = true
        val aspect = 2f
        val forward = camera.forward()

        val centre = camera.screenToRay(0f, 0f, aspect)
        val corner = camera.screenToRay(1f, 1f, aspect)
        assertEquals(forward.x, centre.direction.x, 1e-4f)
        assertEquals(forward.y, centre.direction.y, 1e-4f)
        assertEquals(forward.z, centre.direction.z, 1e-4f)
        assertEquals(forward.x, corner.direction.x, 1e-4f)
        assertEquals(forward.z, corner.direction.z, 1e-4f)

        // The origin must sit on the pixel: right * halfWidth + up * halfHeight.
        val halfHeight = camera.orthoHalfHeight
        val expected = camera.eye() + camera.right() * (halfHeight * aspect) + camera.up() * halfHeight
        assertEquals(expected.x, corner.origin.x, 1e-3f)
        assertEquals(expected.y, corner.origin.y, 1e-3f)
        assertEquals(expected.z, corner.origin.z, 1e-3f)
    }

    @Test
    fun orthographicTapsStillLandOnTheRightVoxel() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.FRONT, info)
        camera.orthographic = true
        // A tap right of centre must produce a ray that passes right of the target.
        val ray = camera.screenToRay(0.5f, 0f, 1f)
        val toOrigin = ray.origin - camera.target
        val perpendicular = toOrigin - camera.forward() * toOrigin.dot(camera.forward())
        assertEquals(0.5f * camera.orthoHalfHeight, perpendicular.dot(camera.right()), 1e-3f)
        assertEquals(0f, perpendicular.dot(camera.up()), 1e-3f)
        // ...from the same distance the perspective camera sits at.
        assertEquals(-camera.distance, toOrigin.dot(camera.forward()), 1e-2f)
    }

    @Test
    fun zoomingKeepsOrthographicFramingProportionalToTheDistance() {
        val camera = VoxelCamera()
        camera.applyPreset(CameraPreset.ISO, info)
        camera.orthographic = true
        val wide = camera.orthoHalfHeight
        camera.zoomBy(2f)
        assertEquals(wide / 2f, camera.orthoHalfHeight, 1e-3f)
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
