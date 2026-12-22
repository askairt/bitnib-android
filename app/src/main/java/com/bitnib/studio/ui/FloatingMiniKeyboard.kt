package com.bitnib.studio.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Logical key presses understood by the in-app keyboard's pure-Kotlin text-edit helper. */
internal sealed interface MiniKeyPress {
    data class Char(val value: String) : MiniKeyPress
    object Shift : MiniKeyPress
    object Backspace : MiniKeyPress
    object ClearWord : MiniKeyPress
    object Space : MiniKeyPress
    object Newline : MiniKeyPress
    object Paste : MiniKeyPress
}

internal data class KeyEdit(val text: String, val shift: Boolean)

/**
 * Pure-Kotlin text-edit reducer for the floating in-app keyboard. Shift is one-shot for character
 * keys; long-press backspace maps to [MiniKeyPress.ClearWord] and Paste appends [clipboardText].
 */
internal fun applyKey(
    text: String,
    press: MiniKeyPress,
    shift: Boolean = false,
    clipboardText: String? = null
): KeyEdit = when (press) {
    MiniKeyPress.Shift -> KeyEdit(text, !shift)
    MiniKeyPress.Backspace -> {
        val newText = if (text.isEmpty()) {
            text
        } else {
            val lastIdx = text.length - 1
            val dropCount = if (
                lastIdx > 0 &&
                Character.isLowSurrogate(text[lastIdx]) &&
                Character.isHighSurrogate(text[lastIdx - 1])
            ) {
                2
            } else {
                1
            }
            text.dropLast(dropCount)
        }
        KeyEdit(newText, shift)
    }
    MiniKeyPress.ClearWord -> {
        var end = text.length
        while (end > 0 && text[end - 1].isWhitespace()) end--
        while (end > 0 && !text[end - 1].isWhitespace()) end--
        KeyEdit(text.substring(0, end), shift)
    }
    MiniKeyPress.Space -> KeyEdit(text + " ", shift)
    MiniKeyPress.Newline -> KeyEdit(text + "\n", shift)
    MiniKeyPress.Paste -> KeyEdit(text + (clipboardText ?: ""), shift)
    is MiniKeyPress.Char -> {
        val out = if (shift) press.value.uppercase() else press.value
        KeyEdit(text + out, false)
    }
}

private val MiniKeyboardMacros = listOf(
    "16×16",
    "32×32",
    "add outline",
    "export PNG",
    "make 4 frames"
)

private val MiniKeyboardDigitRow = listOf(
    "1", "2", "3", "4", "5", "6", "7", "8", "9", "0",
    ".", ",", "!", "?", "-", "_", "/", ":", ";", "'", "\"", "(", ")", "#", "@", "*", "+", "=", "<", ">"
)

/**
 * Floating compact in-app keyboard for the AI composer. Leaving focus off the system IME keeps the
 * canvas visible in landscape and in the portrait AI overlay. Drag the leading grip to reposition
 * inside the host panel; double-tap the grip to re-dock to the bottom-center.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FloatingMiniKeyboard(
    shift: Boolean,
    containerSize: IntSize,
    onKey: (MiniKeyPress, String?) -> Unit,
    onMacro: (String) -> Unit,
    canSend: Boolean,
    isRunning: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    var kbSize by remember { mutableStateOf(IntSize.Zero) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val latestOffset by rememberUpdatedState(offset)

    val readClipboard: () -> String? = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0)?.coerceToText(context)?.toString()
        } else {
            null
        }
    }

    val maxShiftX = ((containerSize.width - kbSize.width) / 2f).coerceAtLeast(0f)
    val maxShiftY = (containerSize.height - kbSize.height).coerceAtLeast(0).toFloat()

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .onSizeChanged { kbSize = it }
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .offset {
                IntOffset(
                    offset.x.coerceIn(-maxShiftX, maxShiftX).roundToInt(),
                    offset.y.coerceIn(-maxShiftY, 0f).roundToInt()
                )
            }
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(10.dp))
            .padding(5.dp)
    ) {
        // Drag grip header (drag to move inside host bounds; double-tap re-docks bottom-center).
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .pointerInput(containerSize, kbSize) {
                    var startOffset = Offset.Zero
                    var accum = Offset.Zero
                    detectDragGestures(
                        onDragStart = {
                            startOffset = latestOffset
                            accum = Offset.Zero
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            accum += dragAmount
                            val raw = startOffset + accum
                            val maxX = (containerSize.width - kbSize.width).coerceAtLeast(0) / 2f
                            val maxY = (containerSize.height - kbSize.height).coerceAtLeast(0).toFloat()
                            offset = Offset(
                                raw.x.coerceIn(-maxX, maxX),
                                raw.y.coerceIn(-maxY, 0f)
                            )
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { offset = Offset.Zero })
                }
                .semantics { contentDescription = "Drag keyboard" }
        ) {
            Icon(
                Icons.Default.DragIndicator,
                contentDescription = null,
                tint = StudioColors.TextMuted.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }

        // Pixel-art macro chips.
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            MiniKeyboardMacros.forEach { macro ->
                MiniKeyCell(
                    label = macro,
                    widthDp = null,
                    heightDp = 20,
                    onClick = { onMacro(macro) },
                    modifier = Modifier
                )
            }
        }

        // Digits / punctuation row (horizontally scrollable so nothing clips).
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            MiniKeyboardDigitRow.forEach { ch ->
                MiniKeyCell(
                    label = ch,
                    widthDp = 24,
                    heightDp = 26,
                    onClick = { onKey(MiniKeyPress.Char(ch), null) }
                )
            }
        }

        // QWERTY row 1
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").forEach { ch ->
                MiniKeyCell(
                    label = if (shift) ch.uppercase() else ch,
                    modifier = Modifier.weight(1f),
                    heightDp = 26,
                    onClick = { onKey(MiniKeyPress.Char(ch), null) }
                )
            }
        }
        // QWERTY row 2
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.width(6.dp))
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").forEach { ch ->
                MiniKeyCell(
                    label = if (shift) ch.uppercase() else ch,
                    modifier = Modifier.weight(1f),
                    heightDp = 26,
                    onClick = { onKey(MiniKeyPress.Char(ch), null) }
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        // QWERTY row 3: Shift + ZXCVBNM + Backspace (long-press clears word)
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            MiniKeyCell(
                label = "⇧",
                modifier = Modifier.weight(1.4f),
                heightDp = 26,
                active = shift,
                onClick = { onKey(MiniKeyPress.Shift, null) }
            )
            listOf("z", "x", "c", "v", "b", "n", "m").forEach { ch ->
                MiniKeyCell(
                    label = if (shift) ch.uppercase() else ch,
                    modifier = Modifier.weight(1f),
                    heightDp = 26,
                    onClick = { onKey(MiniKeyPress.Char(ch), null) }
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1.6f)
                    .height(26.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(StudioColors.PanelElevated)
                    .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(5.dp))
                    .combinedClickable(
                        onClick = { onKey(MiniKeyPress.Backspace, null) },
                        onLongClick = { onKey(MiniKeyPress.ClearWord, null) }
                    )
            ) {
                Text(
                    "⌫",
                    fontSize = 12.sp,
                    color = StudioColors.TextPrimary,
                    maxLines = 1
                )
            }
        }

        // Bottom row: Paste, Space, Newline, Send/Stop.
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            MiniKeyCell(
                label = "Paste",
                modifier = Modifier.weight(1.2f),
                heightDp = 28,
                onClick = { onKey(MiniKeyPress.Paste, readClipboard()) }
            )
            MiniKeyCell(
                label = "space",
                modifier = Modifier.weight(2.6f),
                heightDp = 28,
                onClick = { onKey(MiniKeyPress.Space, null) }
            )
            MiniKeyCell(
                label = "⏎",
                modifier = Modifier.weight(1f),
                heightDp = 28,
                onClick = { onKey(MiniKeyPress.Newline, null) }
            )
            val sendBg = when {
                isRunning -> StudioColors.StatusErr
                canSend -> StudioColors.AccentPrimary
                else -> StudioColors.PanelElevated
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1.6f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(sendBg)
                    .border(
                        StudioTokens.FlatOutline,
                        if (canSend || isRunning) sendBg else StudioColors.Border,
                        RoundedCornerShape(5.dp)
                    )
                    .combinedClickable(
                        onClick = {
                            if (isRunning) onStop() else if (canSend) onSend()
                        }
                    )
            ) {
                Text(
                    if (isRunning) "Stop" else "Send",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canSend || isRunning) Color.White else StudioColors.TextMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniKeyCell(
    label: String,
    modifier: Modifier = Modifier,
    widthDp: Int? = null,
    heightDp: Int = 26,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val base = if (widthDp != null) modifier.width(widthDp.dp) else modifier
    Box(
        contentAlignment = Alignment.Center,
        modifier = base
            .height(heightDp.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.24f) else StudioColors.PanelElevated)
            .border(
                StudioTokens.FlatOutline,
                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                RoundedCornerShape(5.dp)
            )
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            label,
            fontFamily = if (label.length == 1) FontFamily.Monospace else FontFamily.Default,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary,
            maxLines = 1
        )
    }
}
