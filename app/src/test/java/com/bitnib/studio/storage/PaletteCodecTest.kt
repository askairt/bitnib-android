package com.bitnib.studio.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteCodecTest {

    @Test
    fun parseAndEncodeGplRoundTrip() {
        val sample = """
            GIMP Palette
            Name: TestPal
            Columns: 4
            # comment line
            255   0 128	Pink
             16  32  48	Dark
        """.trimIndent()
        val parsed = PaletteCodec.parsePalette(sample)
        assertArrayEquals(intArrayOf(0xFFFF0080.toInt(), 0xFF102030.toInt()), parsed)

        val encoded = PaletteCodec.encodeGpl("TestPal", parsed)
        assertTrue(encoded.startsWith("GIMP Palette\nName: TestPal\n"))
        val reparsed = PaletteCodec.parsePalette(encoded)
        assertArrayEquals(parsed, reparsed)
    }

    @Test
    fun parseJascPalWorks() {
        val pal = """
            JASC-PAL
            0100
            3
            0 0 0
            255 107 74
            56 189 248
        """.trimIndent()
        val parsed = PaletteCodec.parsePalette(pal)
        assertEquals(3, parsed.size)
        assertEquals(0xFF000000.toInt(), parsed[0])
        assertEquals(0xFFFF6B4A.toInt(), parsed[1])
        assertEquals(0xFF38BDF8.toInt(), parsed[2])
    }

    @Test
    fun parseHexSupports6And8DigitLospec() {
        val hex = """
            # comment to skip
            000000
            #ff6b4a
            38bdf880
        """.trimIndent()
        val parsed = PaletteCodec.parsePalette(hex)
        assertEquals(3, parsed.size)
        assertEquals(0xFF000000.toInt(), parsed[0])
        assertEquals(0xFFFF6B4A.toInt(), parsed[1])
        assertEquals(0x8038BDF8.toInt(), parsed[2])
        assertEquals("000000\nff6b4a\n38bdf8", PaletteCodec.encodeHex(parsed))
    }

    @Test
    fun customPaletteJsonRoundTrip() {
        val list = listOf(
            SavedPalette("Hero", intArrayOf(0xFF000000.toInt(), 0xFFFF6B4A.toInt())),
            SavedPalette("Slime", intArrayOf(0xFF38BDF8.toInt(), 0x80112233.toInt()))
        )
        val json = PaletteCodec.encodeCustomPalettesJson(list)
        val decoded = PaletteCodec.decodeCustomPalettesJson(json)
        assertEquals(2, decoded.size)
        assertEquals("Hero", decoded[0].name)
        assertArrayEquals(list[0].colorsArgb, decoded[0].colorsArgb)
        assertEquals("Slime", decoded[1].name)
        assertArrayEquals(list[1].colorsArgb, decoded[1].colorsArgb)
    }
}
