package com.pixelforge.studio.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixelforge.studio.canvas.CanvasConfig
import com.pixelforge.studio.canvas.CanvasTool
import com.pixelforge.studio.engine.NativeEngine
import com.pixelforge.studio.engine.SpriteInfo
import com.pixelforge.studio.mcp.McpBridgeService
import com.pixelforge.studio.mcp.McpBridgeState
import com.pixelforge.studio.mcp.McpLogEntry
import com.pixelforge.studio.storage.StorageExporter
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

    init {
        scope.launch {
            NativeEngine.revision.collectLatest {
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

    fun refreshSpriteState() {
        spriteInfo = NativeEngine.getSpriteInfo()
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

    fun toggleOnionSkin() {
        canvasConfig = canvasConfig.copy(onionSkin = !canvasConfig.onionSkin)
    }

    fun toggleGrid() {
        canvasConfig = canvasConfig.copy(showGrid = !canvasConfig.showGrid)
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

    fun addFrame(copyActive: Boolean) {
        NativeEngine.addFrame(100, copyActive)
    }

    fun deleteFrame(index: Int) {
        NativeEngine.deleteFrame(index)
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
                    context.contentResolver, parentUri, "application/octet-stream", "pixelforge_active.aseprite"
                )
                if (aseUri != null) {
                    StorageExporter.writeUriBytes(context, aseUri, aseBytes)
                }

                val sheet = StorageExporter.buildSpriteSheet(NativeEngine)
                val pngUri = DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "image/png", "pixelforge_sheet.png"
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
