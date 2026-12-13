package com.bitnib.studio.voxel.render

/** Outcome of a multi-finger release in the viewport. */
enum class VoxelTapAction { NONE, UNDO, REDO }

/**
 * Touch arithmetic for the hybrid Smart Cursor. Kept out of the GL view so the
 * ergonomics rules are unit-testable: reticle clearance, tap classification,
 * pinch zoom and orbit sensitivity.
 */
object VoxelGestures {
    const val TAP_MAX_DURATION_MS = 260L
    const val TAP_MAX_TRAVEL_PX = 18f
    const val FINGER_CLEARANCE_DP = 64f
    const val RETICLE_INSET = 0.94f

    /** 2-finger tap undoes, 3-finger tap redoes, anything else is a gesture. */
    fun classifyTap(pointerCount: Int, durationMs: Long, travelledPx: Float): VoxelTapAction {
        if (durationMs > TAP_MAX_DURATION_MS || travelledPx > TAP_MAX_TRAVEL_PX) return VoxelTapAction.NONE
        return when {
            pointerCount >= 3 -> VoxelTapAction.REDO
            pointerCount == 2 -> VoxelTapAction.UNDO
            else -> VoxelTapAction.NONE
        }
    }

    /**
     * How far above the finger the reticle floats. Capped against short screens
     * so the reticle never leaves the viewport on a phone in landscape.
     */
    fun reticleClearancePx(viewportHeightPx: Int, density: Float): Float {
        val requested = FINGER_CLEARANCE_DP * density.coerceAtLeast(0.1f)
        return requested.coerceAtMost(viewportHeightPx * 0.22f)
    }

    /**
     * Applies the thumb clearance and flips Y, then converts to NDC with the
     * reticle clamped inside the viewport.
     */
    fun reticleNdc(xPx: Float, yPx: Float, viewportWidthPx: Int, viewportHeightPx: Int, clearancePx: Float): FloatArray {
        val width = viewportWidthPx.coerceAtLeast(1)
        val height = viewportHeightPx.coerceAtLeast(1)
        val ndcX = ((xPx / width) * 2f - 1f).coerceIn(-RETICLE_INSET, RETICLE_INSET)
        val ndcY = (1f - ((yPx - clearancePx) / height) * 2f).coerceIn(-RETICLE_INSET, RETICLE_INSET)
        return floatArrayOf(ndcX, ndcY)
    }

    /** Exact screen-to-NDC for direct taps when Smart Cursor is disabled (zero finger offset). */
    fun directTapNdc(xPx: Float, yPx: Float, viewportWidthPx: Int, viewportHeightPx: Int): FloatArray {
        val width = viewportWidthPx.coerceAtLeast(1)
        val height = viewportHeightPx.coerceAtLeast(1)
        val ndcX = ((xPx / width) * 2f - 1f).coerceIn(-1f, 1f)
        val ndcY = (1f - (yPx / height) * 2f).coerceIn(-1f, 1f)
        return floatArrayOf(ndcX, ndcY)
    }

    /** Glides the reticle by a finger delta, staying inside the viewport. */
    fun dragReticleNdc(
        ndcX: Float,
        ndcY: Float,
        deltaXPx: Float,
        deltaYPx: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): FloatArray {
        val width = viewportWidthPx.coerceAtLeast(1)
        val height = viewportHeightPx.coerceAtLeast(1)
        val nextX = (ndcX + deltaXPx / width * 2f).coerceIn(-RETICLE_INSET, RETICLE_INSET)
        val nextY = (ndcY - deltaYPx / height * 2f).coerceIn(-RETICLE_INSET, RETICLE_INSET)
        return floatArrayOf(nextX, nextY)
    }

    /**
     * Degrees per pixel scaled by viewport size, so a full-height drag turns 180 degrees.
     *
     * Yaw is inverted so the model follows the finger sideways. Pitch is **not**
     * inverted: `VoxelCamera.pitchDeg` is the eye's elevation above the target
     * (`orbitDirection().y == sin(pitch)`), so dragging a finger *down* has to
     * raise the eye and look more from above. Negating pitch here put the camera
     * under the model on every downward drag, which is the reversal testers
     * reported. One-finger Direct/Orbit drags and two-finger orbit both route
     * through this function, so the two paths can never disagree.
     */
    fun orbitDeltaDegrees(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int): FloatArray {
        val height = viewportHeightPx.coerceAtLeast(1)
        val degreesPerPixel = 180f / height
        return floatArrayOf(-deltaXPx * degreesPerPixel, deltaYPx * degreesPerPixel)
    }

    fun pinchZoomFactor(previousSpanPx: Float, spanPx: Float): Float {
        if (previousSpanPx <= 1f || spanPx <= 1f) return 1f
        return (spanPx / previousSpanPx).coerceIn(0.2f, 5f)
    }
}
