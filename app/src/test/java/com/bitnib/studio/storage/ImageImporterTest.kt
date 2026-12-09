package com.bitnib.studio.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageImporterTest {

    @Test
    fun quantizeNearestAndAlphaPreservation() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val palette = intArrayOf(black, white)
        val input = intArrayOf(
            0xFF202020.toInt(), // near black
            0xFFE0E0E0.toInt(), // near white
            0x40FF0000.toInt(), // semi-transparent (<128 -> cleared)
            0xFFF0F0F0.toInt()  // near white
        )

        val noneOut = ImageImporter.quantizePixels(input, 2, 2, palette, QuantizeMode.NONE)
        assertArrayEquals(input, noneOut)

        val nearestOut = ImageImporter.quantizePixels(input, 2, 2, palette, QuantizeMode.NEAREST)
        assertEquals(black, nearestOut[0])
        assertEquals(white, nearestOut[1])
        assertEquals(0, nearestOut[2])
        assertEquals(white, nearestOut[3])
    }

    @Test
    fun quantizeBayerDitherProducesMixedToneOnMidGray() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val palette = intArrayOf(black, white)
        val gray = 0xFF808080.toInt()
        val input = IntArray(16) { gray }

        val dithered = ImageImporter.quantizePixels(input, 4, 4, palette, QuantizeMode.BAYER_4X4)
        val blacks = dithered.count { it == black }
        val whites = dithered.count { it == white }
        assertTrue("Expected both black and white pixels from Bayer 4x4 on mid-gray, got $blacks/$whites", blacks > 0 && whites > 0)
    }

    @Test
    fun scaleNearestPreservesHardEdges() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val src = intArrayOf(red, blue, blue, red)
        val scaled = ImageImporter.scaleNearest(src, 2, 2, 4, 4)
        assertEquals(16, scaled.size)
        assertEquals(red, scaled[0])
        assertEquals(red, scaled[1])
        assertEquals(blue, scaled[2])
        assertEquals(blue, scaled[3])
        assertEquals(red, scaled[15])
    }

    @Test
    fun sliceSpriteSheetFramesRespectsSkipEmpty() {
        val red = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        // 4x2 sheet sliced into 2x2 frames => 2 frames; make frame 1 all transparent
        val src = IntArray(4 * 2)
        src[0] = red
        src[4] = green

        val nonEmpty = ImageImporter.sliceSpriteSheetFrames(src, 4, 2, 2, 2, skipEmpty = true)
        assertEquals(1, nonEmpty.size)
        assertEquals(red, nonEmpty[0][0])
        assertEquals(green, nonEmpty[0][2])

        val all = ImageImporter.sliceSpriteSheetFrames(src, 4, 2, 2, 2, skipEmpty = false)
        assertEquals(2, all.size)
    }
}
