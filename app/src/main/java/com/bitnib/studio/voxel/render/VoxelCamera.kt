package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelRay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Orbit camera for the voxel viewport. Matrices are column-major to match
 * `glUniformMatrix4fv` with `transpose = false`, and the basis used by
 * [screenToRay] is the same one [viewMatrix] builds, so a tap always lands on
 * the pixel under the finger.
 */
class VoxelCamera {
    var target: Vec3 = Vec3(16f, 11f, 16f)

    var yawDeg: Float = 45f
        set(value) {
            field = wrapDegrees(value)
        }

    var pitchDeg: Float = 28f
        set(value) {
            field = value.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        }

    var distance: Float = 64f
        set(value) {
            field = value.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        }

    var fovYDeg: Float = 50f
        set(value) {
            field = value.coerceIn(20f, 90f)
        }

    /**
     * Switches the projection between perspective and orthographic. The ortho
     * half-height is derived from [distance] and [fovYDeg], so toggling
     * projection keeps the framing at the target plane identical and objects do
     * not jump.
     */
    var orthographic: Boolean = false

    private val pitchRadians: Float get() = Math.toRadians(pitchDeg.toDouble()).toFloat()
    private val yawRadians: Float get() = Math.toRadians(yawDeg.toDouble()).toFloat()
    private val tanHalfFov: Float get() = tan(Math.toRadians(fovYDeg.toDouble() / 2.0).toFloat())

    /** World-space half-height of the orthographic view, matched to the perspective framing. */
    val orthoHalfHeight: Float get() = distance * tanHalfFov

    /** `tan(fovY / 2)`, the factor the procedural sky uses to rebuild view rays. */
    val tanHalfFovRadians: Float get() = tanHalfFov

    /** Unit vector from the target towards the eye. */
    fun orbitDirection(): Vec3 {
        val cosPitch = cos(pitchRadians)
        return Vec3(cosPitch * sin(yawRadians), sin(pitchRadians), cosPitch * cos(yawRadians))
    }

    fun eye(): Vec3 = target + orbitDirection() * distance

    fun forward(): Vec3 = (target - eye()).normalized()

    /** Straight-down views would make `up` degenerate, so they borrow -Z instead. */
    fun right(): Vec3 = forward().cross(worldUp()).normalized()

    fun up(): Vec3 = right().cross(forward()).normalized()

    private fun worldUp(): Vec3 =
        if (abs(forward().y) > 0.999f) Vec3(0f, 0f, -1f) else Vec3(0f, 1f, 0f)

    fun orbit(deltaYawDeg: Float, deltaPitchDeg: Float) {
        yawDeg += deltaYawDeg
        pitchDeg += deltaPitchDeg
    }

    /** Screen-space pan: dragging right slides the model right. */
    fun pan(deltaRightPx: Float, deltaDownPx: Float, viewportHeightPx: Int) {
        val height = viewportHeightPx.coerceAtLeast(1)
        val worldPerPixel = 2f * distance * tanHalfFov / height
        target = target - right() * (deltaRightPx * worldPerPixel) +
            up() * (deltaDownPx * worldPerPixel)
    }

    /** A factor above 1 pulls the camera closer. */
    fun zoomBy(factor: Float) {
        if (factor <= 0f) return
        distance /= factor.coerceIn(0.2f, 5f)
    }

    fun fitDistance(info: VoxelInfo): Float {
        val radius = sqrt(
            (info.width * info.width + info.height * info.height + info.depth * info.depth).toFloat()
        ) / 2f
        return (radius / tanHalfFov) * 1.05f
    }

    fun applyPreset(preset: CameraPreset, info: VoxelInfo) {
        target = Vec3(info.width / 2f, info.height * 0.38f, info.depth / 2f)
        when (preset) {
            CameraPreset.ISO -> {
                yawDeg = ISO_YAW_DEG
                pitchDeg = ISO_PITCH_DEG
                distance = fitDistance(info)
            }
            CameraPreset.FRONT -> {
                yawDeg = 0f
                pitchDeg = 0f
                distance = fitDistance(info)
            }
            CameraPreset.BACK -> {
                yawDeg = 180f
                pitchDeg = 0f
                distance = fitDistance(info)
            }
            CameraPreset.RIGHT -> {
                yawDeg = 90f
                pitchDeg = 0f
                distance = fitDistance(info)
            }
            CameraPreset.LEFT -> {
                yawDeg = 270f
                pitchDeg = 0f
                distance = fitDistance(info)
            }
            CameraPreset.TOP -> {
                yawDeg = 0f
                pitchDeg = MAX_PITCH_DEG
                distance = fitDistance(info)
            }
            CameraPreset.BOTTOM -> {
                yawDeg = 0f
                pitchDeg = MIN_PITCH_DEG
                distance = fitDistance(info)
            }
            // Fit is the "get me un-lost" action: it restores the Iso framing as
            // well as the distance, otherwise it does nothing when already fitted.
            CameraPreset.FIT -> {
                yawDeg = ISO_YAW_DEG
                pitchDeg = ISO_PITCH_DEG
                distance = fitDistance(info)
            }
        }
    }

    /**
     * Snaps the camera to a yaw/pitch pair without touching target or distance;
     * the interactive camera cube drives this while the user drags its faces.
     */
    fun orientToward(yaw: Float, pitch: Float) {
        yawDeg = yaw
        pitchDeg = pitch
    }

    fun viewMatrix(): FloatArray {
        val eyePos = eye()
        val zAxis = (eyePos - target).normalized()
        val upAxis = worldUp()
        val xAxis = upAxis.cross(zAxis).normalized()
        val yAxis = zAxis.cross(xAxis)
        return floatArrayOf(
            xAxis.x, yAxis.x, zAxis.x, 0f,
            xAxis.y, yAxis.y, zAxis.y, 0f,
            xAxis.z, yAxis.z, zAxis.z, 0f,
            -xAxis.dot(eyePos), -yAxis.dot(eyePos), -zAxis.dot(eyePos), 1f
        )
    }

    /** Far plane covers the 512-unit maximum orbit distance plus the volume diagonal. */
    fun projectionMatrix(aspect: Float, near: Float = 0.5f, far: Float = 1024f): FloatArray {
        val safeAspect = if (aspect.isFinite() && aspect > 1e-3f) aspect else 1f
        if (orthographic) {
            val halfHeight = orthoHalfHeight
            val halfWidth = halfHeight * safeAspect
            return ShaderModMath.orthographic(-halfWidth, halfWidth, -halfHeight, halfHeight, near, far)
        }
        val f = 1f / tanHalfFov
        return floatArrayOf(
            f / safeAspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) / (near - far), -1f,
            0f, 0f, 2f * far * near / (near - far), 0f
        )
    }

    fun viewProjection(aspect: Float): FloatArray = multiply(projectionMatrix(aspect), viewMatrix())

    /**
     * Builds the world ray through a normalised device coordinate. (0, 0) is the
     * centre of the viewport, (-1, -1) the bottom-left, matching GL conventions.
     */
    fun screenToRay(ndcX: Float, ndcY: Float, aspect: Float): VoxelRay {
        val safeAspect = if (aspect.isFinite() && aspect > 1e-3f) aspect else 1f
        if (orthographic) {
            // Parallel rays: the origin slides across the view plane, the
            // direction never changes, so a tap still lands on its own pixel.
            val halfHeight = orthoHalfHeight
            val halfWidth = halfHeight * safeAspect
            val origin = eye() + right() * (ndcX * halfWidth) + up() * (ndcY * halfHeight)
            return VoxelRay(origin, forward())
        }
        val direction = (forward() +
            right() * (ndcX * safeAspect * tanHalfFov) +
            up() * (ndcY * tanHalfFov)).normalized()
        return VoxelRay(eye(), direction)
    }

    companion object {
        const val MIN_PITCH_DEG = -89f
        const val MAX_PITCH_DEG = 89f
        const val MIN_DISTANCE = 4f
        const val MAX_DISTANCE = 512f
        const val ISO_YAW_DEG = 45f
        const val ISO_PITCH_DEG = 28f

        fun wrapDegrees(value: Float): Float {
            var wrapped = value % 360f
            if (wrapped < 0f) wrapped += 360f
            return wrapped
        }

        /** Column-major 4x4 product `a * b`. */
        fun multiply(a: FloatArray, b: FloatArray): FloatArray {
            val out = FloatArray(16)
            for (column in 0 until 4) {
                for (row in 0 until 4) {
                    var sum = 0f
                    for (k in 0 until 4) {
                        sum += a[k * 4 + row] * b[column * 4 + k]
                    }
                    out[column * 4 + row] = sum
                }
            }
            return out
        }
    }
}
