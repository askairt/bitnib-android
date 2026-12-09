package com.bitnib.studio

import android.view.KeyEvent
import com.bitnib.studio.canvas.CanvasTool
import com.bitnib.studio.ui.KeyboardShortcuts
import com.bitnib.studio.ui.StudioShortcutAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardShortcutsTest {

    @Test
    fun mapsAsepriteToolKeysWithoutModifiers() {
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.PENCIL), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_B, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.ERASER), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_E, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.EYEDROPPER), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_I, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.BUCKET), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_G, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.LINE), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_L, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.RECT), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_U, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.ELLIPSE), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_O, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.SELECT), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_M, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.WAND), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_W, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.LASSO), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_Q, false, false))
        assertEquals(StudioShortcutAction.SelectTool(CanvasTool.STAMP), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_S, false, false))
    }

    @Test
    fun mapsUndoRedoAndPlaybackControls() {
        assertEquals(StudioShortcutAction.Undo, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_Z, ctrl = true, shift = false))
        assertEquals(StudioShortcutAction.Redo, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_Z, ctrl = true, shift = true))
        assertEquals(StudioShortcutAction.Redo, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_Y, ctrl = true, shift = false))
        assertEquals(StudioShortcutAction.TogglePlayback, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_SPACE, false, false))
        assertEquals(StudioShortcutAction.PrevFrame, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_COMMA, false, false))
        assertEquals(StudioShortcutAction.NextFrame, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_PERIOD, false, false))
    }

    @Test
    fun mapsBrushCanvasAndSelectionToggles() {
        assertEquals(StudioShortcutAction.BrushSizeDelta(-1), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_LEFT_BRACKET, false, false))
        assertEquals(StudioShortcutAction.BrushSizeDelta(1), KeyboardShortcuts.resolve(KeyEvent.KEYCODE_RIGHT_BRACKET, false, false))
        assertEquals(StudioShortcutAction.ToggleVirtualCursor, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_X, false, false))
        assertEquals(StudioShortcutAction.ToggleSymH, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_H, false, false))
        assertEquals(StudioShortcutAction.ToggleSymV, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_V, false, false))
        assertEquals(StudioShortcutAction.ToggleTilePreview3x3, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_T, false, false))
        assertEquals(StudioShortcutAction.ClearSelection, KeyboardShortcuts.resolve(KeyEvent.KEYCODE_ESCAPE, false, false))
    }

    @Test
    fun ignoresUnmappedOrUnexpectedCtrlCombos() {
        assertNull(KeyboardShortcuts.resolve(KeyEvent.KEYCODE_B, ctrl = true, shift = false))
        assertNull(KeyboardShortcuts.resolve(KeyEvent.KEYCODE_K, ctrl = false, shift = false))
    }
}
