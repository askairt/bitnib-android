package com.pixelforge.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object StudioColors {
    val Bg = Color(0xFF0E1014)
    val Panel = Color(0xFF171A21)
    val PanelElevated = Color(0xFF1E222B)
    val Border = Color(0xFF262B36)
    val TextPrimary = Color(0xFFF4F6FA)
    val TextMuted = Color(0xFF8F99AB)
    val AccentPrimary = Color(0xFFFF6B4A)
    val AccentMcp = Color(0xFF38BDF8)
    val StatusOk = Color(0xFF34D399)
    val StatusErr = Color(0xFFF87171)
}

private val StudioColorScheme = darkColorScheme(
    primary = StudioColors.AccentPrimary,
    secondary = StudioColors.AccentMcp,
    background = StudioColors.Bg,
    surface = StudioColors.Panel,
    surfaceVariant = StudioColors.PanelElevated,
    onPrimary = Color.White,
    onSecondary = Color(0xFF07131A),
    onBackground = StudioColors.TextPrimary,
    onSurface = StudioColors.TextPrimary,
    outline = StudioColors.Border
)

@Composable
fun PixelForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioColorScheme,
        content = content
    )
}
