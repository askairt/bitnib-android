package com.bitnib.studio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingMiniKeyboardTest {

    @Test
    fun charKey_appendsLowerCase_andShiftIsOneShot() {
        val typed = applyKey("", MiniKeyPress.Char("a"), shift = false)
        assertEquals("a", typed.text)
        assertFalse(typed.shift)

        val shifted = applyKey("", MiniKeyPress.Char("a"), shift = true)
        assertEquals("A", shifted.text)
        assertFalse("one-shot shift resets after a character", shifted.shift)

        val next = applyKey(shifted.text, MiniKeyPress.Char("b"), shifted.shift)
        assertEquals("Ab", next.text)
    }

    @Test
    fun shiftKey_toggles() {
        assertTrue(applyKey("x", MiniKeyPress.Shift, shift = false).shift)
        assertEquals("x", applyKey("x", MiniKeyPress.Shift, shift = false).text)
        assertFalse(applyKey("x", MiniKeyPress.Shift, shift = true).shift)
    }

    @Test
    fun symbolsAndDigits_appendVerbatim() {
        val text = listOf("1", "#", "×", "+").fold("") { acc, ch ->
            applyKey(acc, MiniKeyPress.Char(ch), shift = true).text
        }
        assertEquals("1#×+", text)
    }

    @Test
    fun backspace_removesLastChar_andIgnoresEmpty() {
        assertEquals("hell", applyKey("hello", MiniKeyPress.Backspace).text)
        assertEquals("", applyKey("", MiniKeyPress.Backspace).text)
    }

    @Test
    fun backspace_removesSurrogatePairAtomically() {
        val emoji = "\uD83D\uDE00" // 😀
        assertEquals("ok", applyKey("ok$emoji", MiniKeyPress.Backspace).text)
    }

    @Test
    fun clearWord_removesTrailingWordAndWhitespace() {
        assertEquals("draw a ", applyKey("draw a pixel", MiniKeyPress.ClearWord).text)
        assertEquals("draw ", applyKey("draw a   ", MiniKeyPress.ClearWord).text)
        assertEquals("", applyKey("single", MiniKeyPress.ClearWord).text)
    }

    @Test
    fun paste_appendsClipboard_andNullIsNoOp() {
        assertEquals("make a 32×32", applyKey("make a ", MiniKeyPress.Paste, clipboardText = "32×32").text)
        assertEquals("same", applyKey("same", MiniKeyPress.Paste, clipboardText = null).text)
    }

    @Test
    fun spaceAndNewline_appendWhitespace() {
        assertEquals("a b", applyKey("a", MiniKeyPress.Space).text + "b")
        assertEquals("line1\n", applyKey("line1", MiniKeyPress.Newline).text)
    }
}
