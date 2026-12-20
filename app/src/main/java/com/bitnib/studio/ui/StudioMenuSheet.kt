package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            SectionLabel("FILE & PROJECT")
            GridRows(
                listOf(
                    MenuTileSpec("New Sprite", Icons.Default.Add) { runAndClose(onNewSprite) },
                    MenuTileSpec("Projects & Auto", Icons.Default.FolderOpen) { runAndClose(onOpenProjects) },
                    MenuTileSpec("Open .aseprite", Icons.Default.FileOpen) { runAndClose(onOpenAseprite) },
                    MenuTileSpec("Save .aseprite", Icons.Default.Save) { runAndClose(onSaveAseprite) },
                    MenuTileSpec("Import PNG Layer", Icons.Default.Image) { runAndClose(onImportPngLayer) },
                    MenuTileSpec("Import Sheet", Icons.Default.GridView) { runAndClose(onImportSpriteSheet) },
                    MenuTileSpec("Sync Folder", Icons.Default.Sync) { runAndClose(onPickSyncFolder) }
                )
            )

            SectionLabel("EXPORT (1× – 8×)")
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ExportChip("PNG", Modifier.weight(1f)) { runAndClose(onExportPng) }
                ExportChip("WebP", Modifier.weight(1f)) { runAndClose(onExportWebp) }
                ExportChip("GIF", Modifier.weight(1f)) { runAndClose(onExportGif) }
                ExportChip("Sheet", Modifier.weight(1f)) { runAndClose(onExportSpriteSheet) }
            }

            SectionLabel("CANVAS & EFFECTS")
            GridRows(
                listOf(
                    MenuTileSpec("Resize / 2× EPX", Icons.Default.AspectRatio) { runAndClose(onOpenResize) },
                    MenuTileSpec("Trim Borders", Icons.Default.ContentCut) { runAndClose(onTrimCanvas) },
                    MenuTileSpec("Pixel Text", Icons.Default.TextFields) { runAndClose(onOpenPixelText) },
                    MenuTileSpec("Dither Gradient", Icons.Default.Gradient) { runAndClose(onOpenDitherGradient) },
                    MenuTileSpec("Hue / Sat / Bright", Icons.Default.Tune) { runAndClose(onOpenAdjustHsb) },
                    MenuTileSpec("1px Outline", Icons.Default.BorderOuter) { runAndClose(onApplyOutline) },
                    MenuTileSpec("RotSprite 45°", Icons.AutoMirrored.Filled.RotateRight) { runAndClose(onRotSprite45) },
                    MenuTileSpec("Brush Library", Icons.Default.Brush) { runAndClose(onOpenBrushLibrary) },
                    MenuTileSpec("Tileset & Map", Icons.Default.GridView) { runAndClose(onOpenTileset) },
                    MenuTileSpec("Reference Trace", Icons.Default.Image) { runAndClose(onPickReferenceImage) }
                )
            )

            SectionLabel("APP & HELP")
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                MenuTile(
                    label = "Theme & UI Scale",
                    icon = Icons.Default.Palette,
                    accent = StudioColors.AccentPrimary,
                    modifier = Modifier.weight(1f)
                ) { runAndClose(onOpenThemes) }
                MenuTile(
                    label = "User Manual",
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    accent = StudioColors.AccentMcp,
                    modifier = Modifier.weight(1f)
                ) { runAndClose(onOpenManual) }
            }

            SectionLabel("UPDATES")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                MenuTile(
                    label = if (currentVersion.isBlank()) "Check for Updates" else "Check for Updates (v$currentVersion)",
                    icon = Icons.Default.SystemUpdate,
                    accent = if (updateAvailable) StudioColors.AccentPrimary else StudioColors.AccentMcp,
                    badge = updateAvailable,
                    modifier = Modifier.weight(1f)
                ) { runAndClose(onCheckForUpdates) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(checked = autoCheckUpdates, onCheckedChange = onToggleAutoCheck)
                    Text(
                        "Auto-check",
                        fontSize = 9.sp,
                        color = StudioColors.TextMuted
                    )
                }
            }

            // Gesture-bar clearance so the last row is never blocked.
            Spacer(Modifier.height(72.dp))
        }
    }
}

private data class MenuTileSpec(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
private fun SectionLabel(title: String) {
    Text(
        title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = StudioColors.TextMuted
    )
}

@Composable
private fun GridRows(items: List<MenuTileSpec>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(2).forEach { pair ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                pair.forEach { spec ->
                    MenuTile(
                        label = spec.label,
                        icon = spec.icon,
                        modifier = Modifier.weight(1f),
                        onClick = spec.onClick
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MenuTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = StudioColors.TextPrimary,
    badge: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = StudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (badge) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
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
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp)
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.AccentMcp)
    }
}
