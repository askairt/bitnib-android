package com.bitnib.studio.ui

import android.view.KeyEvent
import com.bitnib.studio.canvas.CanvasTool

sealed interface StudioShortcutAction {
    data class SelectTool(val tool: CanvasTool) : StudioShortcutAction
    data object Undo : StudioShortcutAction
    data object Redo : StudioShortcutAction
    data object TogglePlayback : StudioShortcutAction
    data object PrevFrame : StudioShortcutAction
    data object NextFrame : StudioShortcutAction
    data class BrushSizeDelta(val delta: Int) : StudioShortcutAction
    data object ToggleVirtualCursor : StudioShortcutAction
    data object ToggleSymH : StudioShortcutAction
    data object ToggleSymV : StudioShortcutAction
    data object ToggleTilePreview3x3 : StudioShortcutAction
    data object ClearSelection : StudioShortcutAction
}

object KeyboardShortcuts {
    fun resolve(keyCode: Int, ctrl: Boolean, shift: Boolean): StudioShortcutAction? {
        if (ctrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_Z -> if (shift) StudioShortcutAction.Redo else StudioShortcutAction.Undo
                KeyEvent.KEYCODE_Y -> StudioShortcutAction.Redo
                else -> null
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_B -> StudioShortcutAction.SelectTool(CanvasTool.PENCIL)
            KeyEvent.KEYCODE_E -> StudioShortcutAction.SelectTool(CanvasTool.ERASER)
            KeyEvent.KEYCODE_I -> StudioShortcutAction.SelectTool(CanvasTool.EYEDROPPER)
            KeyEvent.KEYCODE_G -> StudioShortcutAction.SelectTool(CanvasTool.BUCKET)
            KeyEvent.KEYCODE_L -> StudioShortcutAction.SelectTool(CanvasTool.LINE)
            KeyEvent.KEYCODE_U -> StudioShortcutAction.SelectTool(CanvasTool.RECT)
            KeyEvent.KEYCODE_O -> StudioShortcutAction.SelectTool(CanvasTool.ELLIPSE)
            KeyEvent.KEYCODE_M -> StudioShortcutAction.SelectTool(CanvasTool.SELECT)
            KeyEvent.KEYCODE_W -> StudioShortcutAction.SelectTool(CanvasTool.WAND)
            KeyEvent.KEYCODE_Q -> StudioShortcutAction.SelectTool(CanvasTool.LASSO)
            KeyEvent.KEYCODE_S -> StudioShortcutAction.SelectTool(CanvasTool.STAMP)
            KeyEvent.KEYCODE_SPACE -> StudioShortcutAction.TogglePlayback
            KeyEvent.KEYCODE_COMMA -> StudioShortcutAction.PrevFrame
            KeyEvent.KEYCODE_PERIOD -> StudioShortcutAction.NextFrame
            KeyEvent.KEYCODE_LEFT_BRACKET -> StudioShortcutAction.BrushSizeDelta(-1)
            KeyEvent.KEYCODE_RIGHT_BRACKET -> StudioShortcutAction.BrushSizeDelta(1)
            KeyEvent.KEYCODE_X -> StudioShortcutAction.ToggleVirtualCursor
            KeyEvent.KEYCODE_H -> StudioShortcutAction.ToggleSymH
            KeyEvent.KEYCODE_V -> StudioShortcutAction.ToggleSymV
            KeyEvent.KEYCODE_T -> StudioShortcutAction.ToggleTilePreview3x3
            KeyEvent.KEYCODE_ESCAPE -> StudioShortcutAction.ClearSelection
            else -> null
        }
    }
}
