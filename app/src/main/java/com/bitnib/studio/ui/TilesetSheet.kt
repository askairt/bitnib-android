package com.bitnib.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.storage.SlicedTile
import com.bitnib.studio.storage.TilesetExporter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TilesetSheet(
    vm: StudioViewModel,
    onExportTilesetPng: (tileSize: Int, skipEmpty: Boolean) -> Unit,
    onExportTiledJson: (tileSize: Int, skipEmpty: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var tileSize by remember { mutableIntStateOf(16) }
    var skipEmpty by remember { mutableStateOf(true) }

    val info = vm.spriteInfo
    val sliced = remember(vm.revision, info.activeFrame, tileSize, skipEmpty) {
        val abgr = NativeEngine.getCompositeRgba(info.activeFrame, onionMode = 0)
        TilesetExporter.slicePixels(
            abgrPixels = abgr,
            spriteW = info.width,
            spriteH = info.height,
            tileW = tileSize,
            tileH = tileSize,
            skipEmpty = skipEmpty
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.GridView, contentDescription = null, tint = StudioColors.AccentMcp)
                Spacer(Modifier.width(8.dp))
                Text("Tileset Slicer & Tilemap", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Tile:", fontSize = 12.sp, color = StudioColors.TextMuted)
                listOf(8, 16, 32).forEach { sz ->
                    QuickTogglePill("${sz}×${sz}", tileSize == sz) { tileSize = sz }
                }
                Spacer(Modifier.weight(1f))
                QuickTogglePill("Skip Empty", skipEmpty) { skipEmpty = !skipEmpty }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "Grid: ${sliced.mapCols}×${sliced.mapRows} · ${sliced.uniqueTiles.size} unique tiles (tap a tile to equip as Stamp)",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextMuted
            )

            Spacer(Modifier.height(10.dp))
            if (sliced.uniqueTiles.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.Bg)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                ) {
                    Text(
                        "No non-empty ${tileSize}×${tileSize} tiles found on active frame.",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 62.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                ) {
                    items(sliced.uniqueTiles, key = { it.id }) { tile ->
                        TilePreviewCard(tile = tile) {
                            vm.equipSlicedTile(tile)
                            onDismiss()
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onExportTilesetPng(tileSize, skipEmpty) },
                    enabled = sliced.uniqueTiles.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Tileset PNG", fontSize = 12.sp)
                }
                Button(
                    onClick = { onExportTiledJson(tileSize, skipEmpty) },
                    enabled = sliced.uniqueTiles.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentMcp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Tiled .tmj", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun TilePreviewCard(tile: SlicedTile, onClick: () -> Unit) {
    val bmp = remember(tile.id, tile.width, tile.height, tile.argbPixels) {
        Bitmap.createBitmap(tile.width, tile.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(tile.argbPixels, 0, tile.width, 0, 0, tile.width, tile.height)
        }
    }
    DisposableEffect(bmp) {
        onDispose { bmp.recycle() }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(6.dp)
    ) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Tile #${tile.id}",
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.None,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(StudioColors.Bg)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "#${tile.id}",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = StudioColors.TextPrimary
        )
    }
}
