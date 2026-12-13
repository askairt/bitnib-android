package com.bitnib.studio.voxel.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelGesturesTest {

    @Test
    fun twoFingerTapUndoesAndThreeFingerTapRedoes() {
        assertEquals(VoxelTapAction.UNDO, VoxelGestures.classifyTap(2, 120L, 4f))
        assertEquals(VoxelTapAction.REDO, VoxelGestures.classifyTap(3, 150L, 2f))
        assertEquals(VoxelTapAction.NONE, VoxelGestures.classifyTap(1, 120L, 2f))
    }

    @Test
    fun slowOrTravelledGesturesAreNotTaps() {
        assertEquals(VoxelTapAction.NONE, VoxelGestures.classifyTap(2, 900L, 2f))
        assertEquals(VoxelTapAction.NONE, VoxelGestures.classifyTap(2, 120L, 60f))
        assertEquals(VoxelTapAction.NONE, VoxelGestures.classifyTap(3, 400L, 40f))
    }

    @Test
    fun clearanceKeepsTheReticleAboveTheThumb() {
        val tall = VoxelGestures.reticleClearancePx(2400, 2.75f)
        assertEquals(64f * 2.75f, tall, 1e-3f)
    }

    @Test
    fun clearanceIsCappedOnShortScreens() {
        val short = VoxelGestures.reticleClearancePx(400, 2.75f)
        assertEquals(400f * 0.22f, short, 1e-3f)
    }

    @Test
    fun reticleMapsToNdcWithYFlipped() {
        val centre = VoxelGestures.reticleNdc(540f, 1200f, 1080, 2400, 0f)
        assertEquals(0f, centre[0], 1e-4f)
        assertEquals(0f, centre[1], 1e-4f)

        val lifted = VoxelGestures.reticleNdc(540f, 1200f, 1080, 2400, 200f)
        assertTrue(lifted[1] > centre[1])
    }

    @Test
    fun reticleStaysInsideTheViewport() {
        val ndc = VoxelGestures.reticleNdc(-500f, 99999f, 1000, 1000, 0f)
        assertEquals(-VoxelGestures.RETICLE_INSET, ndc[0], 1e-5f)
        assertEquals(-VoxelGestures.RETICLE_INSET, ndc[1], 1e-5f)
    }

    @Test
    fun draggingTheReticleTracksTheFingerDirection() {
        val dragged = VoxelGestures.dragReticleNdc(0f, 0f, 100f, -50f, 1000, 1000)
        assertEquals(0.2f, dragged[0], 1e-4f)
        assertEquals(0.1f, dragged[1], 1e-4f)
    }

    @Test
    fun draggingCannotPushTheReticleOffScreen() {
        val dragged = VoxelGestures.dragReticleNdc(0.9f, -0.9f, 5000f, 5000f, 1000, 1000)
        assertEquals(VoxelGestures.RETICLE_INSET, dragged[0], 1e-5f)
        assertEquals(-VoxelGestures.RETICLE_INSET, dragged[1], 1e-5f)
    }

    @Test
    fun orbitSensitivityIsNormalisedByViewportHeight() {
        val degrees = VoxelGestures.orbitDeltaDegrees(100f, 0f, 1000)
        assertEquals(-18f, degrees[0], 1e-4f)
        assertEquals(0f, degrees[1], 1e-4f)
        val half = VoxelGestures.orbitDeltaDegrees(100f, 0f, 2000)
        assertEquals(-9f, half[0], 1e-4f)
    }

    @Test
    fun draggingDownRaisesTheOrbitPitch() {
        // Drag down (positive dy) must raise the eye, not drop it below the model.
        val down = VoxelGestures.orbitDeltaDegrees(0f, 100f, 1000)
        assertTrue("downward drag must increase pitch, got ${down[1]}", down[1] > 0f)

        val up = VoxelGestures.orbitDeltaDegrees(0f, -100f, 1000)
        assertTrue("upward drag must decrease pitch, got ${up[1]}", up[1] < 0f)

        // Equal and opposite, so the gesture is reversible.
        assertEquals(-down[1], up[1], 1e-4f)
    }

    @Test
    fun gesturePitchMatchesTheCameraElevationConvention() {
        val camera = VoxelCamera()
        camera.pitchDeg = 20f

        // Replays exactly what the viewport does for a one-finger orbit drag and
        // for a two-finger orbit drag: both consume orbitDeltaDegrees directly.
        val dragDownDelta = VoxelGestures.orbitDeltaDegrees(0f, 120f, 2400)
        camera.orbit(dragDownDelta[0], dragDownDelta[1])
        assertTrue("dragging down must end looking from above", camera.orbitDirection().y > 0f)
        assertTrue(camera.pitchDeg > 20f)

        val dragUpDelta = VoxelGestures.orbitDeltaDegrees(0f, -120f, 2400)
        camera.orbit(dragUpDelta[0], dragUpDelta[1])
        assertEquals(20f, camera.pitchDeg, 1e-3f)
    }

    @Test
    fun pinchZoomIgnoresDegenerateSpans() {
        assertEquals(1f, VoxelGestures.pinchZoomFactor(0f, 300f), 1e-5f)
        assertEquals(1f, VoxelGestures.pinchZoomFactor(1f, 300f), 1e-5f)
        assertEquals(2f, VoxelGestures.pinchZoomFactor(100f, 200f), 1e-5f)
        assertEquals(5f, VoxelGestures.pinchZoomFactor(10f, 5000f), 1e-5f)
        assertEquals(0.2f, VoxelGestures.pinchZoomFactor(5000f, 10f), 1e-5f)
    }

    @Test
    fun directTapNdcHasZeroFingerOffset() {
        val center = VoxelGestures.directTapNdc(360f, 800f, 720, 1600)
        assertEquals(0f, center[0], 1e-5f)
        assertEquals(0f, center[1], 1e-5f)

        val topLeft = VoxelGestures.directTapNdc(0f, 0f, 720, 1600)
        assertEquals(-1f, topLeft[0], 1e-5f)
        assertEquals(1f, topLeft[1], 1e-5f)

        val bottomRight = VoxelGestures.directTapNdc(720f, 1600f, 720, 1600)
        assertEquals(1f, bottomRight[0], 1e-5f)
        assertEquals(-1f, bottomRight[1], 1e-5f)
    }
}
