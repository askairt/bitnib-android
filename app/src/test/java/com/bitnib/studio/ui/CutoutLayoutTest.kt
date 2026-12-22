package com.bitnib.studio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoutLayoutTest {

    private val barWidth = 1080
    private val barBand = 132 // ~44dp @ 3x

    @Test
    fun noCutoutGivesFullWidth() {
        val gap = computeTopCutoutGap(barWidth, emptyList(), 0, barBand)
        assertEquals(barWidth, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
        assertFalse(gap.hasCenterCutout)
        assertEquals(0, gap.leftInsetPx)
        assertEquals(0, gap.rightInsetPx)
    }

    @Test
    fun centeredPunchHoleSplitsLeftAndRightAroundCameraRect() {
        val camera = CutoutRect(left = 510, top = 0, right = 570, bottom = 66)
        val gap = computeTopCutoutGap(barWidth, listOf(camera), 0, barBand)
        assertTrue(gap.hasCenterCutout)
        assertEquals(510, gap.leftSafeWidthPx)
        assertEquals(570, gap.rightSafeStartPx)
        assertEquals(0, gap.leftInsetPx)
        assertEquals(0, gap.rightInsetPx)
        // Neither safe region overlaps the camera rect.
        assertTrue(gap.leftSafeWidthPx <= camera.left)
        assertTrue(gap.rightSafeStartPx >= camera.right)
    }

    @Test
    fun leftEdgeCutoutShiftsLeftInsetOnly() {
        // Landscape 90°: camera punch-hole hugs the left edge, vertically centered (inside bar band here).
        val camera = CutoutRect(left = 0, top = 20, right = 84, bottom = 92)
        val gap = computeTopCutoutGap(barWidth, listOf(camera), 0, barBand)
        assertFalse(gap.hasCenterCutout)
        assertEquals(84, gap.leftInsetPx)
        assertEquals(0, gap.rightInsetPx)
        assertEquals(barWidth, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
    }

    @Test
    fun rightEdgeCutoutShiftsRightInsetOnly() {
        // Landscape 270°: camera punch-hole hugs the right edge.
        val camera = CutoutRect(left = 996, top = 20, right = 1080, bottom = 92)
        val gap = computeTopCutoutGap(barWidth, listOf(camera), 0, barBand)
        assertFalse(gap.hasCenterCutout)
        assertEquals(0, gap.leftInsetPx)
        assertEquals(84, gap.rightInsetPx)
        assertEquals(barWidth, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
    }

    @Test
    fun sideCutoutOutsideTheBarBandIsIgnored() {
        // Landscape on a centered punch-hole: the camera sits mid-left, far below the top bar.
        val camera = CutoutRect(left = 0, top = 700, right = 84, bottom = 780)
        val gap = computeTopCutoutGap(barWidth, listOf(camera), barTopPx = 0, barBottomPx = barBand)
        assertFalse(gap.hasCenterCutout)
        assertEquals(0, gap.leftInsetPx)
        assertEquals(0, gap.rightInsetPx)
        assertEquals(barWidth, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
    }

    @Test
    fun multipleCenterCutoutsUseOutermostBounds() {
        val rects = listOf(
            CutoutRect(left = 500, top = 0, right = 540, bottom = 60),
            CutoutRect(left = 560, top = 0, right = 620, bottom = 60)
        )
        val gap = computeTopCutoutGap(barWidth, rects, 0, barBand)
        assertTrue(gap.hasCenterCutout)
        assertEquals(500, gap.leftSafeWidthPx)
        assertEquals(620, gap.rightSafeStartPx)
    }

    @Test
    fun cutoutTouchingOnlyTheFarEdgeDoesNotSplit() {
        // A rect fully outside the horizontal bar bounds is ignored.
        val outside = CutoutRect(left = 1200, top = 0, right = 1300, bottom = 60)
        val gap = computeTopCutoutGap(barWidth, listOf(outside), 0, barBand)
        assertFalse(gap.hasCenterCutout)
        assertEquals(barWidth, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
    }

    @Test
    fun zeroWidthBarIsSafe() {
        val gap = computeTopCutoutGap(0, listOf(CutoutRect(0, 0, 10, 10)), 0, barBand)
        assertEquals(0, gap.leftSafeWidthPx)
        assertEquals(0, gap.rightSafeStartPx)
        assertFalse(gap.hasCenterCutout)
    }

    @Test
    fun narrowPhoneWithPunchHoleKeepsBothSidesPositive() {
        val width = 720
        val camera = CutoutRect(left = 340, top = 0, right = 380, bottom = 44)
        val gap = computeTopCutoutGap(width, listOf(camera), 0, barBand)
        assertTrue(gap.hasCenterCutout)
        assertEquals(340, gap.leftSafeWidthPx)
        assertEquals(380, gap.rightSafeStartPx)
        assertTrue(gap.leftSafeWidthPx > 0)
        assertTrue(gap.rightSafeStartPx < width)
    }
}
