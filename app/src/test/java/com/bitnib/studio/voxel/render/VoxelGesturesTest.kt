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
    fun pinchZoomIgnoresDegenerateSpans() {
        assertEquals(1f, VoxelGestures.pinchZoomFactor(0f, 300f), 1e-5f)
        assertEquals(1f, VoxelGestures.pinchZoomFactor(1f, 300f), 1e-5f)
        assertEquals(2f, VoxelGestures.pinchZoomFactor(100f, 200f), 1e-5f)
        assertEquals(5f, VoxelGestures.pinchZoomFactor(10f, 5000f), 1e-5f)
        assertEquals(0.2f, VoxelGestures.pinchZoomFactor(5000f, 10f), 1e-5f)
    }
}
