package com.bitnib.studio.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bitnib.studio.canvas.CanvasConfig
import com.bitnib.studio.canvas.CanvasTool
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.engine.SelectionState
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.mcp.McpBridgeService
import com.bitnib.studio.mcp.McpBridgeState
import com.bitnib.studio.mcp.McpLogEntry
import com.bitnib.studio.storage.AutosaveManager
import com.bitnib.studio.storage.StorageExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class StudioViewModel {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var spriteInfo by mutableStateOf(NativeEngine.getSpriteInfo())
        private set

    var revision by mutableLongStateOf(NativeEngine.revision.value)
        private set

    var selection by mutableStateOf(NativeEngine.getSelection())
        private set

    var hasClipboard by mutableStateOf(NativeEngine.hasClipboard())
        private set

    var showFloatingPreview by mutableStateOf(false)
        private set

    var showTopFrameStrip by mutableStateOf(true)
        private set

    var referenceBitmap by mutableStateOf<Bitmap?>(null)
        private set

    var drawButtonsOnLeft by mutableStateOf(true)
        private set

    var canUndo by mutableStateOf(false)
        private set

    var canRedo by mutableStateOf(false)
        private set

    var canvasConfig by mutableStateOf(CanvasConfig())
        private set

    var hoverX by mutableIntStateOf(16)
        private set

    var hoverY by mutableIntStateOf(16)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    var mcpState by mutableStateOf(McpBridgeService.state.value)
        private set

    var mcpLogs by mutableStateOf<List<McpLogEntry>>(emptyList())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    var syncTreeUri by mutableStateOf<Uri?>(null)
        private set

    private var playJob: Job? = null
    private var autosaveJob: Job? = null

    init {
        scope.launch {
            NativeEngine.revision.collectLatest { rev ->
                revision = rev
                refreshSpriteState()
            }
        }
        scope.launch {
            McpBridgeService.state.collectLatest { st ->
                mcpState = st
            }
        }
        scope.launch {
            McpBridgeService.protocol.logs.collectLatest { entries ->
                mcpLogs = entries
            }
        }
    }

    fun attachAutosave(context: Context) {
        if (autosaveJob != null) return
        val appCtx = context.applicationContext
        AutosaveManager.restoreAutosaveIfPresent(appCtx, NativeEngine)
        refreshSpriteState()
        autosaveJob = scope.launch(Dispatchers.IO) {
            NativeEngine.revision.collectLatest {
                delay(1500)
                AutosaveManager.saveAutosave(appCtx, NativeEngine)
            }
        }
    }

    fun refreshSpriteState() {
        spriteInfo = NativeEngine.getSpriteInfo()
        hoverX = hoverX.coerceIn(0, (spriteInfo.width - 1).coerceAtLeast(0))
        hoverY = hoverY.coerceIn(0, (spriteInfo.height - 1).coerceAtLeast(0))
        selection = NativeEngine.getSelection()
        hasClipboard = NativeEngine.hasClipboard()
        canUndo = NativeEngine.canUndo()
        canRedo = NativeEngine.canRedo()
    }

    fun selectTool(tool: CanvasTool) {
        canvasConfig = canvasConfig.copy(tool = tool)
    }

    fun selectColor(argb: Int) {
        canvasConfig = canvasConfig.copy(colorArgb = argb)
    }

    fun setBrushSize(size: Int) {
        canvasConfig = canvasConfig.copy(brushSize = size.coerceIn(1, 8))
    }

    fun togglePixelPerfect() {
        canvasConfig = canvasConfig.copy(pixelPerfect = !canvasConfig.pixelPerfect)
    }

    fun toggleSymmetryH() {
        canvasConfig = canvasConfig.copy(symmetryH = !canvasConfig.symmetryH)
    }

    fun toggleSymmetryV() {
        canvasConfig = canvasConfig.copy(symmetryV = !canvasConfig.symmetryV)
    }

    fun toggleTiled() {
        canvasConfig = canvasConfig.copy(tiled = !canvasConfig.tiled)
    }

    fun toggleVirtualCursor() {
        canvasConfig = canvasConfig.copy(virtualCursor = !canvasConfig.virtualCursor)
    }

    fun cycleOnionMode() {
        val next = (canvasConfig.onionMode + 1) % 3
        canvasConfig = canvasConfig.copy(onionMode = next)
        statusMessage = when (next) {
            1 -> "Ghost Guide: Previous frame"
            2 -> "Onion Skin: Prev + Next"
            else -> "Ghost Guide: Off"
        }
    }

    fun toggleTopFrameStrip() {
        showTopFrameStrip = !showTopFrameStrip
    }

    fun syncThemeBg(bgArgb: Int) {
        if (canvasConfig.bgArgb != bgArgb) {
            canvasConfig = canvasConfig.copy(bgArgb = bgArgb)
        }
    }

    fun setReferenceImage(bmp: Bitmap?) {
        referenceBitmap = bmp
        if (bmp != null) {
            canvasConfig = canvasConfig.copy(refVisible = true)
            statusMessage = "Loaded trace reference (${bmp.width}×${bmp.height})"
        } else {
            statusMessage = "Cleared trace reference"
        }
    }

    fun setRefOpacity(opacity: Float) {
        canvasConfig = canvasConfig.copy(refOpacity = opacity.coerceIn(0.05f, 0.9f))
    }

    fun toggleRefVisible() {
        canvasConfig = canvasConfig.copy(refVisible = !canvasConfig.refVisible)
    }

    fun toggleGrid() {
        canvasConfig = canvasConfig.copy(showGrid = !canvasConfig.showGrid)
    }

    fun toggleFloatingPreview() {
        showFloatingPreview = !showFloatingPreview
    }

    fun toggleDrawButtonsSide() {
        drawButtonsOnLeft = !drawButtonsOnLeft
        statusMessage = if (drawButtonsOnLeft) {
            "Draw buttons: Left · Arrows: Right"
        } else {
            "Draw buttons: Right · Arrows: Left"
        }
    }

    fun applyPalettePreset(colorsArgb: IntArray) {
        NativeEngine.setPalette(colorsArgb)
        if (colorsArgb.isNotEmpty()) {
            selectColor(colorsArgb[0])
        }
    }

    fun appendRampToPalette(rampArgb: IntArray) {
        val existing = spriteInfo.paletteHex.map { parseHexToArgbInt(it) }
        val merged = (existing + rampArgb.toList()).distinct().toIntArray()
        NativeEngine.setPalette(merged)
        statusMessage = "Added ${rampArgb.size}-step shading ramp"
    }

    fun flipSelection(horizontal: Boolean) {
        NativeEngine.flipSelection(horizontal)
    }

    fun moveSelection(dx: Int, dy: Int) {
        NativeEngine.moveSelection(dx, dy)
    }

    fun copySelection(switchToStamp: Boolean = false) {
        if (NativeEngine.copySelection()) {
            hasClipboard = NativeEngine.hasClipboard()
            if (switchToStamp) {
                selectTool(CanvasTool.STAMP)
                statusMessage = "Copied selection as Stamp Brush"
            } else {
                statusMessage = "Copied selection"
            }
        }
    }

    fun pasteAtCursor() {
        val sx = if (selection.active) selection.x else hoverX
        val sy = if (selection.active) selection.y else hoverY
        if (NativeEngine.pasteClipboard(sx, sy)) {
            statusMessage = "Pasted at ($sx,$sy)"
        }
    }

    fun deleteSelection() {
        NativeEngine.deleteSelection()
    }

    fun clearSelection() {
        NativeEngine.clearSelection()
    }

    fun updateHover(x: Int, y: Int) {
        hoverX = x
        hoverY = y
    }

    fun undo() {
        NativeEngine.undo()
    }

    fun redo() {
        NativeEngine.redo()
    }

    fun newSprite(width: Int, height: Int, indexed: Boolean) {
        stopPlayback()
        NativeEngine.newSprite(width, height, if (indexed) 1 else 0)
        statusMessage = "New ${width}x${height} sprite"
    }

    fun applyOutline(eightWay: Boolean = false) {
        NativeEngine.applyOutline(canvasConfig.colorArgb, eightWay)
        statusMessage = "Outline applied"
    }

    fun rotSprite45() {
        NativeEngine.rotSpriteCel(45f)
        statusMessage = "Rotated cel 45° (RotSprite)"
    }

    fun addLayer() {
        NativeEngine.addLayer("")
    }

    fun removeLayer(index: Int) {
        NativeEngine.removeLayer(index)
    }

    fun selectLayer(index: Int) {
        NativeEngine.setActiveLayerFrame(index, spriteInfo.activeFrame)
    }

    fun toggleLayerVisibility(index: Int) {
        val cur = spriteInfo.layers.getOrNull(index)?.visible ?: true
        NativeEngine.setLayerVisibility(index, !cur)
    }

    fun setLayerOpacity(index: Int, opacity: Int) {
        NativeEngine.setLayerOpacity(index, opacity)
    }

    fun setLayerBlendMode(index: Int, blendMode: Int) {
        NativeEngine.setLayerBlendMode(index, blendMode)
    }

    fun moveLayer(index: Int, delta: Int) {
        NativeEngine.moveLayer(index, delta)
    }

    fun duplicateLayer(index: Int) {
        NativeEngine.duplicateLayer(index)
    }

    fun mergeLayerDown(index: Int) {
        if (NativeEngine.mergeLayerDown(index)) {
            statusMessage = "Merged layer down"
        }
    }

    fun resizeCanvas(newW: Int, newH: Int) {
        if (NativeEngine.resizeCanvas(newW, newH)) {
            statusMessage = "Resized canvas to ${newW}×${newH}"
        }
    }

    fun upscale2xEpx() {
        if (NativeEngine.upscale2xEpx()) {
            val info = NativeEngine.getSpriteInfo()
            statusMessage = "2× EPX Upscaled to ${info.width}×${info.height}"
        } else {
            statusMessage = "Canvas too large for 2× upscale (max 2048)"
        }
    }

    fun addFrame(copyActive: Boolean) {
        NativeEngine.addFrame(100, copyActive)
    }

    fun deleteFrame(index: Int) {
        NativeEngine.deleteFrame(index)
    }

    fun setFrameDuration(index: Int, durationMs: Int) {
        NativeEngine.setFrameDuration(index, durationMs)
    }

    fun addTag(name: String, fromFrame: Int, toFrame: Int) {
        NativeEngine.addTag(name, fromFrame, toFrame, 0)
    }

    fun deleteTag(tagIndex: Int) {
        NativeEngine.deleteTag(tagIndex)
    }

    fun selectFrame(index: Int) {
        NativeEngine.setActiveLayerFrame(spriteInfo.activeLayer, index)
    }

    fun togglePlayback() {
        if (isPlaying) {
            stopPlayback()
            return
        }
        if (spriteInfo.frameCount <= 1) {
            statusMessage = "Add more frames to animate"
            return
        }
        isPlaying = true
        playJob = scope.launch {
            while (isActive && isPlaying) {
                val info = NativeEngine.getSpriteInfo()
                if (info.frameCount <= 1) break
                val next = (info.activeFrame + 1) % info.frameCount
                val dur = info.frames.getOrNull(info.activeFrame)?.durationMs?.toLong() ?: 100L
                delay(dur.coerceAtLeast(30L))
                NativeEngine.setActiveLayerFrame(info.activeLayer, next)
            }
        }
    }

    fun stopPlayback() {
        isPlaying = false
        playJob?.cancel()
        playJob = null
    }

    fun clearStatus() {
        statusMessage = null
    }

    fun showStatus(msg: String) {
        statusMessage = msg
    }

    fun setSyncFolder(context: Context, treeUri: Uri) {
        syncTreeUri = treeUri
        syncToFolder(context, treeUri)
    }

    fun syncToFolder(context: Context, treeUri: Uri? = syncTreeUri) {
        if (treeUri == null) return
        scope.launch(Dispatchers.IO) {
            try {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val info = NativeEngine.getSpriteInfo()

                val aseBytes = NativeEngine.saveAseprite()
                val aseUri = DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "application/octet-stream", "bitnib_active.aseprite"
                )
                if (aseUri != null) {
                    StorageExporter.writeUriBytes(context, aseUri, aseBytes)
                }

                val sheet = StorageExporter.buildSpriteSheet(NativeEngine)
                val pngUri = DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "image/png", "bitnib_sheet.png"
                )
                if (pngUri != null) {
                    StorageExporter.writeUriBytes(context, pngUri, sheet.pngBytes)
                }

                statusMessage = "Synced ${info.width}x${info.height} to shared folder"
            } catch (e: Exception) {
                statusMessage = "Folder sync failed: ${e.message}"
            }
        }
    }
}

fun parseHexToArgbInt(hex: String): Int {
    val clean = hex.trim().removePrefix("#")
    return when (clean.length) {
        6 -> (0xFF shl 24) or clean.toLong(16).toInt()
        8 -> {
            val rgba = clean.toLong(16)
            val r = ((rgba shr 24) and 0xFF).toInt()
            val g = ((rgba shr 16) and 0xFF).toInt()
            val b = ((rgba shr 8) and 0xFF).toInt()
            val a = (rgba and 0xFF).toInt()
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        else -> 0xFFFFFFFF.toInt()
    }
}
