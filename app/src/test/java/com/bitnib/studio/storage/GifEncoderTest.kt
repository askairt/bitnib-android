package com.bitnib.studio.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GifEncoderTest {

    @Test
    fun encodesMultiFrameAnimatedGif89aWithNetscapeLoop() {
        val f0 = IntArray(4 * 4) { idx ->
            if (idx % 2 == 0) 0xFF4A6BFF.toInt() else 0x00000000
        }
        val f1 = IntArray(4 * 4) { idx ->
            if (idx % 2 == 1) 0xFFF8BD38.toInt() else 0x00000000
        }

        val bytes = GifEncoder.encode(
            width = 4,
            height = 4,
            frames = listOf(
                GifEncoder.FramePixels(f0, 120),
                GifEncoder.FramePixels(f1, 150)
            ),
            scale = 2
        )

        assertTrue(bytes.size > 800)
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        // Logical screen width=8 (LE), height=8 (LE)
        assertEquals(8, bytes[6].toInt() and 0xFF)
        assertEquals(0, bytes[7].toInt() and 0xFF)
        assertEquals(8, bytes[8].toInt() and 0xFF)
        assertEquals(0, bytes[9].toInt() and 0xFF)
        // Contains NETSCAPE2.0 looping extension
        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("NETSCAPE2.0"))
        // Ends with GIF trailer 0x3B
        assertEquals(0x3B.toByte(), bytes.last())
    }
}
