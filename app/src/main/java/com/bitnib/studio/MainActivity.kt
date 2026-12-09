package com.bitnib.studio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.mcp.McpBridgeService
import com.bitnib.studio.mcp.McpBridgeState
import com.bitnib.studio.storage.StorageExporter
import com.bitnib.studio.storage.TilesetExporter
import com.bitnib.studio.ui.BitnibTheme
import com.bitnib.studio.ui.KeyboardShortcuts
import com.bitnib.studio.ui.SplashOverlay
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.ui.StudioScreen
import com.bitnib.studio.ui.StudioShortcutAction
import com.bitnib.studio.ui.StudioViewModel

class MainActivity : ComponentActivity() {

    private lateinit var vm: StudioViewModel
    private var pendingMcpPort = McpBridgeState.DEFAULT_PORT
    private var pendingMcpToken = ""

    private val openAsepriteLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val bytes = StorageExporter.readUriBytes(this, uri)
            if (bytes != null && NativeEngine.loadAseprite(bytes)) {
                vm.refreshSpriteState()
                vm.showStatus("Loaded .aseprite file")
            } else {
                vm.showStatus("Failed to parse .aseprite file")
            }
        }
    }

    private val saveAsepriteLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            StorageExporter.writeUriBytes(this, uri, NativeEngine.saveAseprite())
            vm.showStatus("Saved .aseprite")
        }
    }

    private var pendingExportScale: Int = 1

    private val exportPngLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val scale = pendingExportScale.coerceIn(1, 8)
            val info = NativeEngine.getSpriteInfo()
            val px = NativeEngine.getCompositeRgba(info.activeFrame, onionMode = 0)
            val png = StorageExporter.encodePngBytes(px, info.width, info.height, scale = scale)
            StorageExporter.writeUriBytes(this, uri, png)
            vm.showStatus("Exported PNG (${info.width * scale}×${info.height * scale})")
        }
    }

    private val exportWebpLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/webp")
    ) { uri ->
        if (uri != null) {
            val scale = pendingExportScale.coerceIn(1, 8)
            val info = NativeEngine.getSpriteInfo()
            val px = NativeEngine.getCompositeRgba(info.activeFrame, onionMode = 0)
            val webp = StorageExporter.encodeWebpBytes(px, info.width, info.height, scale = scale)
            StorageExporter.writeUriBytes(this, uri, webp)
            vm.showStatus("Exported WebP (${info.width * scale}×${info.height * scale})")
        }
    }

    private val exportGifLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/gif")
    ) { uri ->
        if (uri != null) {
            val scale = pendingExportScale.coerceIn(1, 8)
            val gif = StorageExporter.encodeAnimatedGif(NativeEngine, scale = scale)
            StorageExporter.writeUriBytes(this, uri, gif)
            vm.showStatus("Exported GIF ${scale}× (${gif.size} bytes)")
        }
    }

    private val exportSheetPngLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val scale = pendingExportScale.coerceIn(1, 8)
            val sheet = StorageExporter.buildSpriteSheet(NativeEngine, scale = scale)
            StorageExporter.writeUriBytes(this, uri, sheet.pngBytes)
            pendingSheetJson = sheet.jsonMetadata
            exportSheetJsonLauncher.launch("spritesheet.json")
        }
    }

    private var pendingSheetJson: String? = null
    private val exportSheetJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingSheetJson
        pendingSheetJson = null
        if (uri != null && json != null) {
            StorageExporter.writeUriBytes(this, uri, json.toByteArray(Charsets.UTF_8))
            vm.showStatus("Exported Sprite Sheet + JSON")
        }
    }

    private val pickSyncFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            contentResolver.takePersistableUriPermission(uri, flags)
            vm.setSyncFolder(this, uri)
        }
    }

    private val pickReferenceLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }.getOrNull()?.let { decoded ->
                val raw = if (decoded.config != Bitmap.Config.ARGB_8888) {
                    decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
                } else {
                    decoded
                }
                val maxDim = maxOf(raw.width, raw.height)
                val scaled = if (maxDim > 1024) {
                    val ratio = 1024f / maxDim
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * ratio).toInt().coerceAtLeast(1),
                        (raw.height * ratio).toInt().coerceAtLeast(1),
                        true
                    ).also { raw.recycle() }
                } else {
                    raw
                }
                vm.setReferenceImage(scaled)
            } ?: vm.showStatus("Failed to load reference image")
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        McpBridgeService.start(this, pendingMcpPort, pendingMcpToken)
    }

    private val importPaletteLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val bytes = StorageExporter.readUriBytes(this, uri)
            if (bytes != null) {
                vm.importPaletteText(bytes.toString(Charsets.UTF_8))
            } else {
                vm.showStatus("Failed to read palette file")
            }
        }
    }

    private val exportPaletteLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val gpl = vm.exportPaletteGpl("Bitnib Palette")
            StorageExporter.writeUriBytes(this, uri, gpl.toByteArray(Charsets.UTF_8))
            vm.showStatus("Exported .gpl palette")
        }
    }

    private var pendingTilesetSize: Int = 16
    private var pendingTilesetSkipEmpty: Boolean = true

    private val exportTilesetPngLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val info = NativeEngine.getSpriteInfo()
            val abgr = NativeEngine.getCompositeRgba(info.activeFrame, onionMode = 0)
            val res = TilesetExporter.slicePixels(
                abgr, info.width, info.height, pendingTilesetSize, pendingTilesetSize, pendingTilesetSkipEmpty
            )
            StorageExporter.writeUriBytes(this, uri, TilesetExporter.encodeTilesetPng(res))
            vm.showStatus("Exported Tileset (${res.uniqueTiles.size} tiles)")
        }
    }

    private val exportTiledJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val info = NativeEngine.getSpriteInfo()
            val abgr = NativeEngine.getCompositeRgba(info.activeFrame, onionMode = 0)
            val res = TilesetExporter.slicePixels(
                abgr, info.width, info.height, pendingTilesetSize, pendingTilesetSize, pendingTilesetSkipEmpty
            )
            val json = TilesetExporter.buildTiledJson(res, "tileset_${pendingTilesetSize}px.png")
            StorageExporter.writeUriBytes(this, uri, json.toByteArray(Charsets.UTF_8))
            vm.showStatus("Exported Tiled .tmj (${res.mapCols}×${res.mapRows})")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StudioColors.loadSaved(this)
        enableImmersiveMode()
        vm = StudioViewModel()
        vm.attachAutosave(this)

        setContent {
            var showSplash by remember { mutableStateOf(true) }
            BitnibTheme {
                StudioScreen(
                    vm = vm,
                    onOpenAseprite = { openAsepriteLauncher.launch(arrayOf("*/*")) },
                    onSaveAseprite = { saveAsepriteLauncher.launch("sprite.aseprite") },
                    onExportPng = { scale ->
                        pendingExportScale = scale
                        exportPngLauncher.launch("sprite_${scale}x.png")
                    },
                    onExportWebp = { scale ->
                        pendingExportScale = scale
                        exportWebpLauncher.launch("sprite_${scale}x.webp")
                    },
                    onExportGif = { scale ->
                        pendingExportScale = scale
                        exportGifLauncher.launch("animation_${scale}x.gif")
                    },
                    onExportSpriteSheet = { scale ->
                        pendingExportScale = scale
                        exportSheetPngLauncher.launch("spritesheet_${scale}x.png")
                    },
                    onPickSyncFolder = { pickSyncFolderLauncher.launch(null) },
                    onPickReferenceImage = { pickReferenceLauncher.launch("image/*") },
                    onImportPalette = { importPaletteLauncher.launch(arrayOf("*/*")) },
                    onExportPaletteGpl = { exportPaletteLauncher.launch("bitnib-palette.gpl") },
                    onExportTilesetPng = { sz, skip ->
                        pendingTilesetSize = sz
                        pendingTilesetSkipEmpty = skip
                        exportTilesetPngLauncher.launch("tileset_${sz}px.png")
                    },
                    onExportTiledJson = { sz, skip ->
                        pendingTilesetSize = sz
                        pendingTilesetSkipEmpty = skip
                        exportTiledJsonLauncher.launch("tilemap_${sz}px.tmj")
                    },
                    onStartMcp = { port, token -> startMcpBridge(port, token) },
                    onStopMcp = { McpBridgeService.stop(this) }
                )
                if (showSplash) {
                    SplashOverlay(onFinished = { showSplash = false })
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!::vm.isInitialized) return super.onKeyDown(keyCode, event)
        val action = KeyboardShortcuts.resolve(keyCode, event.isCtrlPressed, event.isShiftPressed)
            ?: return super.onKeyDown(keyCode, event)
        when (action) {
            is StudioShortcutAction.SelectTool -> {
                vm.selectTool(action.tool)
                val label = action.tool.name.lowercase().replaceFirstChar { it.uppercase() }
                vm.showStatus("Tool: $label")
            }
            StudioShortcutAction.Undo -> vm.undo()
            StudioShortcutAction.Redo -> vm.redo()
            StudioShortcutAction.TogglePlayback -> vm.togglePlayback()
            StudioShortcutAction.PrevFrame -> {
                val info = vm.spriteInfo
                if (info.frameCount > 1) {
                    val prev = (info.activeFrame - 1 + info.frameCount) % info.frameCount
                    vm.selectFrame(prev)
                }
            }
            StudioShortcutAction.NextFrame -> {
                val info = vm.spriteInfo
                if (info.frameCount > 1) {
                    val next = (info.activeFrame + 1) % info.frameCount
                    vm.selectFrame(next)
                }
            }
            is StudioShortcutAction.BrushSizeDelta -> {
                val nextSize = (vm.canvasConfig.brushSize + action.delta).coerceIn(1, 8)
                vm.setBrushSize(nextSize)
                vm.showStatus("Brush: ${nextSize}px")
            }
            StudioShortcutAction.ToggleVirtualCursor -> {
                vm.toggleVirtualCursor()
                vm.showStatus(
                    if (vm.canvasConfig.virtualCursor) "Smart Cursor Mode" else "Direct Touch Mode"
                )
            }
            StudioShortcutAction.ToggleSymH -> {
                vm.toggleSymmetryH()
                vm.showStatus(
                    if (vm.canvasConfig.symmetryH) "Symmetry H: On" else "Symmetry H: Off"
                )
            }
            StudioShortcutAction.ToggleSymV -> {
                vm.toggleSymmetryV()
                vm.showStatus(
                    if (vm.canvasConfig.symmetryV) "Symmetry V: On" else "Symmetry V: Off"
                )
            }
            StudioShortcutAction.ToggleTilePreview3x3 -> vm.toggleTilePreview3x3()
            StudioShortcutAction.ClearSelection -> vm.clearSelection()
        }
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
    }

    private fun startMcpBridge(port: Int, token: String) {
        pendingMcpPort = port
        pendingMcpToken = token
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        McpBridgeService.start(this, port, token)
    }
}
