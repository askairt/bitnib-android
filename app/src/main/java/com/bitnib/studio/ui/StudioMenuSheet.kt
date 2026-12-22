package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun StudioMenuSheet(
    onNewSprite: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenAseprite: () -> Unit,
    onSaveAseprite: () -> Unit,
    onImportPngLayer: () -> Unit,
    onImportSpriteSheet: () -> Unit,
    onPickSyncFolder: () -> Unit,
    onExportPng: () -> Unit,
    onExportWebp: () -> Unit,
    onExportGif: () -> Unit,
    onExportSpriteSheet: () -> Unit,
    onOpenResize: () -> Unit,
    onTrimCanvas: () -> Unit,
    onOpenPixelText: () -> Unit,
    onOpenDitherGradient: () -> Unit,
    onOpenAdjustHsb: () -> Unit,
    onApplyOutline: () -> Unit,
    onRotSprite45: () -> Unit,
    onOpenBrushLibrary: () -> Unit,
    onOpenTileset: () -> Unit,
    onPickReferenceImage: () -> Unit,
    onOpenThemes: () -> Unit,
    onOpenManual: () -> Unit,
    currentVersion: String = "",
    updateAvailable: Boolean = false,
    autoCheckUpdates: Boolean = true,
    onCheckForUpdates: () -> Unit = {},
    onToggleAutoCheck: (Boolean) -> Unit = {},
    onDismiss: () -> Unit
) {
    fun runAndClose(action: () -> Unit) {
        onDismiss()
        action()
    }

    // Left-anchored drawer sheet: slides out from the left sidebar area (280dp) over a scrim.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ImmersiveDialogEffect()
        Box(modifier = Modifier.fillMaxSize()) {
            // Tap-scrim to dismiss.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onDismiss() }
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(StudioTokens.MenuSheetWidth)
                    .background(StudioColors.Panel)
                    .border(StudioTokens.FlatOutline, StudioColors.Border)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                // App header: brand chip + version (real BuildConfig version via vm.currentVersionName).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(StudioTokens.CardShape)
                            .background(StudioColors.AccentPrimary)
                    ) {
                        Icon(
                            Icons.Default.Brush,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Column {
                        Text(
                            "Bitnib Studio",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            color = StudioColors.TextPrimary
                        )
                        Text(
                            if (currentVersion.isBlank()) "Pixel Art Studio" else "v$currentVersion",
                            fontSize = 10.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                MenuSectionHeader("FILE")
                MenuRow("New Canvas", Icons.Default.Add) { runAndClose(onNewSprite) }
                MenuRow("Projects", Icons.Default.FolderOpen) { runAndClose(onOpenProjects) }
                MenuRow("Import Image", Icons.Default.Image) { runAndClose(onImportPngLayer) }
                MenuRow("Import Sheet", Icons.Default.GridView) { runAndClose(onImportSpriteSheet) }
                MenuRow("Open .aseprite", Icons.Default.FileOpen) { runAndClose(onOpenAseprite) }
                MenuRow("Save .aseprite", Icons.Default.Save) { runAndClose(onSaveAseprite) }
                MenuRow("Sync Folder", Icons.Default.Sync) { runAndClose(onPickSyncFolder) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        "Export",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioColors.TextMuted,
                        modifier = Modifier.width(50.dp)
                    )
                    ExportChip("PNG", Modifier.weight(1f)) { runAndClose(onExportPng) }
                    ExportChip("WebP", Modifier.weight(1f)) { runAndClose(onExportWebp) }
                    ExportChip("GIF", Modifier.weight(1f)) { runAndClose(onExportGif) }
                    ExportChip("Sheet", Modifier.weight(1f)) { runAndClose(onExportSpriteSheet) }
                }

                Spacer(Modifier.height(6.dp))
                MenuSectionHeader("CANVAS")
                MenuRow("Resize & Crop", Icons.Default.AspectRatio) { runAndClose(onOpenResize) }
                MenuRow("Trim Borders", Icons.Default.ContentCut) { runAndClose(onTrimCanvas) }
                MenuRow("Pixel Text", Icons.Default.TextFields) { runAndClose(onOpenPixelText) }
                MenuRow("Dither Gradient", Icons.Default.Gradient) { runAndClose(onOpenDitherGradient) }
                MenuRow("Hue / Sat / Bright", Icons.Default.Tune) { runAndClose(onOpenAdjustHsb) }
                MenuRow("1px Outline", Icons.Default.BorderOuter) { runAndClose(onApplyOutline) }
                MenuRow("RotSprite 45°", Icons.AutoMirrored.Filled.RotateRight) { runAndClose(onRotSprite45) }
                MenuRow("Tileset Mode", Icons.Default.GridView) { runAndClose(onOpenTileset) }
                MenuRow("Reference Trace", Icons.Default.Image) { runAndClose(onPickReferenceImage) }

                Spacer(Modifier.height(6.dp))
                MenuSectionHeader("APP")
                MenuRow("Brush Library", Icons.Default.Brush) { runAndClose(onOpenBrushLibrary) }
                MenuRow("Themes & Customization", Icons.Default.Palette) { runAndClose(onOpenThemes) }
                MenuRow("Manual & Documentation", Icons.AutoMirrored.Filled.MenuBook) { runAndClose(onOpenManual) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                ) {
                    MenuRow(
                        label = "Check for Updates",
                        icon = Icons.Default.SystemUpdate,
                        badge = updateAvailable,
                        modifier = Modifier.weight(1f)
                    ) { runAndClose(onCheckForUpdates) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text("Auto", fontSize = 9.5.sp, color = StudioColors.TextMuted)
                        Switch(checked = autoCheckUpdates, onCheckedChange = onToggleAutoCheck)
                    }
                }

                Text(
                    "Autosave: Enabled · Local Storage",
                    fontSize = 10.sp,
                    color = StudioColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
                // Gesture-bar clearance so the last row is never blocked.
                Spacer(Modifier.height(56.dp))
            }
        }
    }
}

@Composable
private fun MenuSectionHeader(title: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            color = StudioColors.TextMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(StudioTokens.FlatOutline)
                .background(StudioColors.Border)
        )
    }
}

@Composable
private fun MenuRow(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(StudioTokens.CardShape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Icon(icon, contentDescription = null, tint = StudioColors.TextMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (badge) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(StudioColors.AccentPrimary)
            )
        }
    }
}

@Composable
private fun ExportChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(StudioTokens.CornerRadius))
            .background(StudioColors.PanelElevated)
            .border(StudioTokens.FlatOutline, StudioColors.Border, RoundedCornerShape(StudioTokens.CornerRadius))
            .clickable { onClick() }
            .padding(vertical = 7.dp)
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.AccentMcp, maxLines = 1)
    }
}
