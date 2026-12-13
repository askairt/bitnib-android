package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.VoxelCursorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---- Phase 3 navigation table ------------------------------------------

    @Test
    fun orbitModeIsOneFingerOrbitTwoFingerPan() {
        assertEquals(VoxelDragNav.ORBIT, VoxelGestures.dragNav(VoxelCursorMode.ORBIT, 1))
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.ORBIT, 2))
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.ORBIT, 3))
    }

    @Test
    fun smartCursorKeepsGlideAndGainsThreeFingerPan() {
        assertEquals(VoxelDragNav.GLIDE_RETICLE, VoxelGestures.dragNav(VoxelCursorMode.SMART_CURSOR, 1))
        assertEquals(VoxelDragNav.ORBIT, VoxelGestures.dragNav(VoxelCursorMode.SMART_CURSOR, 2))
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.SMART_CURSOR, 3))
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.SMART_CURSOR, 4))
    }

    @Test
    fun panModePansWithOneFingerAndOrbitsWithTwo() {
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.PAN, 1))
        assertEquals(VoxelDragNav.ORBIT, VoxelGestures.dragNav(VoxelCursorMode.PAN, 2))
        assertEquals(VoxelDragNav.PAN, VoxelGestures.dragNav(VoxelCursorMode.PAN, 3))
    }

    @Test
    fun everyModeHasAOneFingerNavigationGesture() {
        for (mode in VoxelCursorMode.entries) {
            val nav = VoxelGestures.dragNav(mode, 1)
            assertTrue("$mode has no one-finger drag", nav == VoxelDragNav.ORBIT ||
                nav == VoxelDragNav.PAN || nav == VoxelDragNav.GLIDE_RETICLE)
        }
    }

    @Test
    fun pinchZoomRidesAlongWithAnyTwoFingerDrag() {
        for (mode in VoxelCursorMode.entries) {
            assertTrue("$mode must zoom on a pinch", VoxelGestures.pinchZoomApplies(mode, 2))
            assertFalse(VoxelGestures.pinchZoomApplies(mode, 1))
            assertFalse(VoxelGestures.pinchZoomApplies(mode, 3))
        }
    }

    @Test
    fun twoFingerDragBothPansOrOrbitsAndZooms() {
        // The two-finger branch consumes the centroid delta and the span ratio
        // independently, which is what makes a combined pan+zoom possible.
        for (mode in VoxelCursorMode.entries) {
            val nav = VoxelGestures.dragNav(mode, 2)
            assertTrue(nav == VoxelDragNav.PAN || nav == VoxelDragNav.ORBIT)
            assertTrue(VoxelGestures.pinchZoomApplies(mode, 2))
        }
    }

    @Test
    fun onlyDirectModesTapAtTheExactFinger() {
        assertFalse(VoxelGestures.tapAppliesDirectly(VoxelCursorMode.SMART_CURSOR))
        assertTrue(VoxelGestures.tapAppliesDirectly(VoxelCursorMode.ORBIT))
        assertTrue(VoxelGestures.tapAppliesDirectly(VoxelCursorMode.PAN))
        assertTrue(VoxelCursorMode.ORBIT.isDirect)
        assertTrue(VoxelCursorMode.PAN.isDirect)
        assertFalse(VoxelCursorMode.SMART_CURSOR.isDirect)
    }

    @Test
    fun cursorModesCycleSmartOrbitPan() {
        assertEquals(3, VoxelCursorMode.entries.size)
        assertEquals(VoxelCursorMode.ORBIT, VoxelCursorMode.SMART_CURSOR.next())
        assertEquals(VoxelCursorMode.PAN, VoxelCursorMode.ORBIT.next())
        assertEquals(VoxelCursorMode.SMART_CURSOR, VoxelCursorMode.PAN.next())
        assertEquals("Smart", VoxelCursorMode.SMART_CURSOR.label)
        assertEquals("Orbit", VoxelCursorMode.ORBIT.label)
        assertEquals("Pan", VoxelCursorMode.PAN.label)
        assertTrue(VoxelCursorMode.PAN.hint.contains("1F pan"))
    }

    @Test
    fun twoFingerOrbitSharesTheOneFingerPitchDirection() {
        // Both the Smart Cursor two-finger orbit and the Pan mode two-finger
        // orbit consume orbitDeltaDegrees, so the pitch fix cannot regress in
        // one path while holding in the other.
        for (mode in listOf(VoxelCursorMode.SMART_CURSOR, VoxelCursorMode.PAN)) {
            assertEquals(VoxelDragNav.ORBIT, VoxelGestures.dragNav(mode, 2))
            val camera = VoxelCamera()
            camera.pitchDeg = 25f
            val degrees = VoxelGestures.orbitDeltaDegrees(0f, 240f, 2400)
            camera.orbit(degrees[0], degrees[1])
            assertTrue("$mode two-finger orbit must look from above", camera.orbitDirection().y > 0f)
        }
    }
}
