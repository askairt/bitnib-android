package com.bitnib.studio.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bitnib.studio.BuildConfig
import com.bitnib.studio.canvas.CanvasConfig
import com.bitnib.studio.canvas.CanvasTool
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.engine.SelectionState
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.mcp.McpBridgeService
import com.bitnib.studio.mcp.McpBridgeState
import com.bitnib.studio.mcp.McpLogEntry
import com.bitnib.studio.storage.AutosaveManager
import com.bitnib.studio.storage.BrushLibrary
import com.bitnib.studio.storage.ImageImporter
import com.bitnib.studio.storage.PaletteCodec
import com.bitnib.studio.storage.QuantizeMode
import com.bitnib.studio.storage.SavedBrush
import com.bitnib.studio.storage.SavedPalette
import com.bitnib.studio.storage.SlicedTile
import com.bitnib.studio.storage.StorageExporter
import com.bitnib.studio.update.AppUpdateManager
import com.bitnib.studio.update.UpdateCheckState
import com.bitnib.studio.update.UpdateInfo
import kotlinx.coroutines.CancellationException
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

    /** Landscape floating tool folder: collapsed by default, toggled by the folder button. */
    var showToolTray by mutableStateOf(false)
        private set

    /** Inline Color & Palette Studio shown inside the docked / overlay sidebar. */
    var showColorStudio by mutableStateOf(false)
        private set

    /** User-dragged docked sidebar width in dp; 0 = automatic default per tab. */
    var dockedPanelWidthDp by mutableStateOf(0f)
        private set

    /** Bottom-docked Timeline & Layers panel (Blender-style): visibility + dragged height. */
    var showTimelinePanel by mutableStateOf(false)
        private set

    /** User-dragged timeline panel height in dp; 0 = automatic default. */
    var timelinePanelHeightDp by mutableStateOf(0f)
        private set

    /** Restored Timeline mode: false = compact strip, true = full cel matrix. */
    var timelineExpanded by mutableStateOf(false)
        private set

    /** Floating View/Grid/Symmetry pill bar offset in dp; -1f = default top-center. */
    var modifiersBarOffsetX by mutableStateOf(-1f)
        private set
    var modifiersBarOffsetY by mutableStateOf(-1f)
        private set

    private var layoutPrefs: SharedPreferences? = null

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

    var activeTagIndex by mutableStateOf<Int?>(null)
        private set

    var mcpState by mutableStateOf(McpBridgeService.state.value)
        private set

    var mcpLogs by mutableStateOf<List<McpLogEntry>>(emptyList())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    var hasCopiedCel by mutableStateOf(false)
        private set

    var customPalettes by mutableStateOf<List<SavedPalette>>(emptyList())
        private set

    var savedBrushes by mutableStateOf<List<SavedBrush>>(emptyList())
        private set

    var syncTreeUri by mutableStateOf<Uri?>(null)
        private set

    var pendingImportPngLayer by mutableStateOf<ImportedImageBuffer?>(null)
        private set

    var pendingImportSheet by mutableStateOf<ImportedImageBuffer?>(null)
        private set

    var updateState by mutableStateOf<UpdateCheckState>(UpdateCheckState.Idle)
        private set

    var autoCheckUpdates by mutableStateOf(true)
        private set

    var updatePermissionNeeded by mutableStateOf(false)
        private set

    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    private companion object {
        // Same prefs file StudioColors / Theme use for theme_id and ui_scale.
        const val LAYOUT_PREFS_NAME = "bitnib_prefs"
        const val KEY_DOCKED_PANEL_WIDTH = "docked_panel_width_dp"
        const val KEY_SHOW_TOOL_TRAY = "show_tool_tray"
        const val KEY_TIMELINE_PANEL_HEIGHT = "timeline_panel_height_dp"
        const val KEY_TIMELINE_EXPANDED = "timeline_expanded"
        const val KEY_MODIFIERS_BAR_X = "modifiers_bar_x"
        const val KEY_MODIFIERS_BAR_Y = "modifiers_bar_y"
        const val TIMELINE_EXPANDED_THRESHOLD_DP = 208f
    }

    val hasUpdateAvailable: Boolean
        get() = updateState is UpdateCheckState.Available ||
            updateState is UpdateCheckState.Downloading ||
            updateState is UpdateCheckState.ReadyToInstall

    private var appContext: Context? = null
    private var playJob: Job? = null
    private var autosaveJob: Job? = null
    private var updateManager: AppUpdateManager? = null
    private var updateJob: Job? = null
    private var pendingUpdateInfo: UpdateInfo? = null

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
        appContext = appCtx
        customPalettes = PaletteCodec.loadCustomPalettes(appCtx)
        savedBrushes = BrushLibrary.list(appCtx)
        AutosaveManager.restoreAutosaveIfPresent(appCtx, NativeEngine)
        refreshSpriteState()
        autosaveJob = scope.launch(Dispatchers.IO) {
            NativeEngine.revision.collectLatest {
                delay(1500)
                AutosaveManager.saveAutosave(appCtx, NativeEngine)
            }
        }
    }

    fun attachUpdates(context: Context) {
        if (updateManager != null) return
        val mgr = AppUpdateManager(context.applicationContext, BuildConfig.VERSION_NAME)
        updateManager = mgr
        autoCheckUpdates = mgr.autoCheckEnabled()
        mgr.cleanupDownloadedApks()
    }

    /** Silent startup check: only surfaces the dialog when a newer, non-skipped build exists. */
    fun autoCheckForUpdates() {
        val mgr = updateManager ?: return
        if (updateJob?.isActive == true) return
        if (!mgr.shouldAutoCheck()) return
        updateJob = scope.launch {
            val result = runCatching { mgr.checkForUpdates(manual = false) }
                .getOrElse { e ->
                    if (e is CancellationException) throw e
                    UpdateCheckState.Idle
                }
            updateState = when (result) {
                is UpdateCheckState.Available -> {
                    pendingUpdateInfo = result.info
                    result
                }
                else -> UpdateCheckState.Idle
            }
        }
    }

    fun checkForUpdatesNow() {
        val mgr = updateManager ?: return
        if (updateJob?.isActive == true) return
        updateState = UpdateCheckState.Checking
        showStatus("Checking for updates…")
        updateJob = scope.launch {
            val result = runCatching { mgr.checkForUpdates(manual = true) }
                .getOrElse { e ->
                    if (e is CancellationException) throw e
                    UpdateCheckState.Error(e.message ?: "Update check failed")
                }
            if (result is UpdateCheckState.Available) pendingUpdateInfo = result.info
            updateState = result
            if (result is UpdateCheckState.UpToDate) {
                showStatus("Bitnib $currentVersionName is up to date")
            }
        }
    }

    fun startUpdateDownload() {
        val mgr = updateManager ?: return
        val info = pendingUpdateInfo ?: (updateState as? UpdateCheckState.Available)?.info ?: return
        if (updateJob?.isActive == true) return
        pendingUpdateInfo = info
        updatePermissionNeeded = false
        updateState = UpdateCheckState.Downloading(0f, 0L, info.apkSizeBytes)
        updateJob = scope.launch {
            try {
                val file = mgr.downloadApk(info) { progress, downloaded, total ->
                    scope.launch(Dispatchers.Main) {
                        if (updateState is UpdateCheckState.Downloading) {
                            updateState = UpdateCheckState.Downloading(progress, downloaded, total)
                        }
                    }
                }
                updateState = UpdateCheckState.ReadyToInstall(file, info)
            } catch (e: CancellationException) {
                updateState = UpdateCheckState.Available(info)
                throw e
            } catch (e: Exception) {
                updateState = UpdateCheckState.Error(e.message ?: "Download failed")
            }
        }
    }

    fun cancelUpdateDownload() {
        val info = pendingUpdateInfo
        updateJob?.cancel()
        updateJob = null
        updateState = if (info != null) UpdateCheckState.Available(info) else UpdateCheckState.Idle
    }

    fun retryUpdate() {
        if (pendingUpdateInfo != null) startUpdateDownload() else checkForUpdatesNow()
    }

    fun installUpdate() {
        val mgr = updateManager ?: return
        val ready = updateState as? UpdateCheckState.ReadyToInstall ?: return
        if (!mgr.canInstallPackages()) {
            updatePermissionNeeded = true
            mgr.openInstallPermissionSettings()
            showStatus("Allow Bitnib to install unknown apps, then tap Install APK")
            return
        }
        updatePermissionNeeded = false
        val launched = mgr.installApk(ready.file)
        if (!launched) {
            updateState = UpdateCheckState.Error("No package installer is available on this device.")
        }
    }

    fun skipUpdateVersion() {
        val info = pendingUpdateInfo
        if (info != null) updateManager?.skipVersion(info.tagName)
        updateState = UpdateCheckState.Idle
    }

    fun dismissUpdate() {
        if (updateState is UpdateCheckState.Downloading) {
            cancelUpdateDownload()
            updateState = UpdateCheckState.Idle
            return
        }
        updateState = UpdateCheckState.Idle
    }

    fun updateAutoCheck(enabled: Boolean) {
        autoCheckUpdates = enabled
        updateManager?.setAutoCheckEnabled(enabled)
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

    /** Restores persisted workspace layout (sidebar width, tool tray, timeline height). */
    fun loadLayoutPrefs(context: Context) {
        val prefs = context.applicationContext
            .getSharedPreferences(LAYOUT_PREFS_NAME, Context.MODE_PRIVATE)
        layoutPrefs = prefs
        dockedPanelWidthDp = prefs.getFloat(KEY_DOCKED_PANEL_WIDTH, 0f)
        showToolTray = prefs.getBoolean(KEY_SHOW_TOOL_TRAY, false)
        timelinePanelHeightDp = prefs.getFloat(KEY_TIMELINE_PANEL_HEIGHT, 0f)
        timelineExpanded = prefs.getBoolean(KEY_TIMELINE_EXPANDED, false)
        modifiersBarOffsetX = prefs.getFloat(KEY_MODIFIERS_BAR_X, -1f)
        modifiersBarOffsetY = prefs.getFloat(KEY_MODIFIERS_BAR_Y, -1f)
    }

    private fun saveLayoutPrefs() {
        val prefs = layoutPrefs ?: return
        prefs.edit()
            .putFloat(KEY_DOCKED_PANEL_WIDTH, dockedPanelWidthDp)
            .putBoolean(KEY_SHOW_TOOL_TRAY, showToolTray)
            .putFloat(KEY_TIMELINE_PANEL_HEIGHT, timelinePanelHeightDp)
            .putBoolean(KEY_TIMELINE_EXPANDED, timelineExpanded)
            .putFloat(KEY_MODIFIERS_BAR_X, modifiersBarOffsetX)
            .putFloat(KEY_MODIFIERS_BAR_Y, modifiersBarOffsetY)
            .apply()
    }

    fun toggleToolTray() {
        showToolTray = !showToolTray
        saveLayoutPrefs()
    }

    fun openColorStudio() {
        showColorStudio = true
    }

    fun closeColorStudio() {
        showColorStudio = false
    }

    fun setDockedPanelWidth(widthDp: Float) {
        dockedPanelWidthDp = widthDp
        saveLayoutPrefs()
    }

    fun resetDockedPanelWidth() {
        dockedPanelWidthDp = 0f
        saveLayoutPrefs()
    }

    fun toggleTimelinePanel() {
        showTimelinePanel = !showTimelinePanel
    }

    fun closeTimelinePanel() {
        showTimelinePanel = false
    }

    fun setTimelinePanelHeight(heightDp: Float) {
        timelinePanelHeightDp = heightDp
        timelineExpanded = heightDp >= TIMELINE_EXPANDED_THRESHOLD_DP
        saveLayoutPrefs()
    }

    /** Resets to the automatic height for the current compact/expanded mode. */
    fun resetTimelinePanelHeight() {
        timelinePanelHeightDp = 0f
        saveLayoutPrefs()
    }

    fun setModifiersBarOffset(xDp: Float, yDp: Float) {
        modifiersBarOffsetX = xDp
        modifiersBarOffsetY = yDp
        saveLayoutPrefs()
    }

    fun resetModifiersBarOffset() {
        modifiersBarOffsetX = -1f
        modifiersBarOffsetY = -1f
        saveLayoutPrefs()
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

    fun toggleTilePreview3x3() {
        val next = !canvasConfig.tilePreview3x3
        canvasConfig = canvasConfig.copy(tilePreview3x3 = next)
        statusMessage = if (next) "Seamless 3×3 Preview: On" else "Seamless 3×3 Preview: Off"
    }

    fun cycleTileGridSize() {
        val next = when (canvasConfig.tileGridSize) {
            0 -> 8
            8 -> 16
            16 -> 32
            else -> 0
        }
        canvasConfig = canvasConfig.copy(tileGridSize = next)
        statusMessage = if (next > 0) "Tile Grid: ${next}×${next}" else "Tile Grid: Off"
    }

    fun equipSlicedTile(tile: SlicedTile) {
        NativeEngine.setClipboardArgb(tile.width, tile.height, tile.argbPixels)
        hasClipboard = NativeEngine.hasClipboard()
        selectTool(CanvasTool.STAMP)
        statusMessage = "Equipped Tile #${tile.id} (${tile.width}×${tile.height}) as Stamp"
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

    fun convertColorMode(indexed: Boolean) {
        if (NativeEngine.convertColorMode(if (indexed) 1 else 0)) {
            statusMessage = if (indexed) "Converted to Indexed" else "Converted to RGBA"
        }
    }

    fun replaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean, allLayers: Boolean) {
        val count = NativeEngine.replaceColor(fromArgb, toArgb, allFrames, allLayers)
        statusMessage = if (count > 0) "Replaced $count px" else "No matching pixels"
    }

    fun updatePaletteEntry(index: Int, argbColor: Int) {
        if (NativeEngine.updatePaletteEntry(index, argbColor)) {
            statusMessage = "Updated palette #$index"
        }
    }

    fun importPaletteText(text: String) {
        val colors = PaletteCodec.parsePalette(text)
        if (colors.isEmpty()) {
            statusMessage = "No valid colors found in palette"
            return
        }
        NativeEngine.setPalette(colors)
        statusMessage = "Imported ${colors.size} colors"
    }

    fun exportPaletteGpl(name: String = "Bitnib Palette"): String {
        val colors = spriteInfo.paletteHex.map { parseHexToArgbInt(it) }.toIntArray()
        return PaletteCodec.encodeGpl(name, colors)
    }

    fun extractPaletteFromSprite(maxColors: Int = 256) {
        val count = NativeEngine.extractPaletteFromSprite(maxColors)
        statusMessage = if (count > 0) {
            "Extracted $count colors from sprite"
        } else {
            "No opaque pixels found to extract"
        }
    }

    fun saveCurrentPalettePreset(name: String) {
        val ctx = appContext ?: return
        val colors = spriteInfo.paletteHex.map { parseHexToArgbInt(it) }.toIntArray()
        val clean = name.trim()
        if (clean.isEmpty() || colors.isEmpty()) return
        customPalettes = PaletteCodec.saveCustomPalette(ctx, clean, colors)
        statusMessage = "Saved preset '$clean'"
    }

    fun deleteCustomPalettePreset(name: String) {
        val ctx = appContext ?: return
        customPalettes = PaletteCodec.deleteCustomPalette(ctx, name)
        statusMessage = "Deleted preset '$name'"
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

    fun promoteSelectionToLayer() {
        val idx = NativeEngine.promoteSelectionToLayer()
        if (idx >= 0) {
            statusMessage = "Moved selection to new layer"
        }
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
        activeTagIndex = null
        hasCopiedCel = false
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

    fun addGroupLayer(name: String = "") {
        NativeEngine.addGroupLayer(name)
        statusMessage = "Added layer group"
    }

    fun setLayerParent(layerIndex: Int, parentGroupIndex: Int) {
        if (NativeEngine.setLayerParent(layerIndex, parentGroupIndex)) {
            statusMessage = if (parentGroupIndex >= 0) "Moved into group" else "Ungrouped layer"
        }
    }

    fun toggleLayerCollapsed(layerIndex: Int) {
        val cur = spriteInfo.layers.getOrNull(layerIndex)?.collapsed ?: false
        NativeEngine.setLayerCollapsed(layerIndex, !cur)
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

    fun resizeCanvas(newW: Int, newH: Int, anchorX: Int = 0, anchorY: Int = 0) {
        if (NativeEngine.resizeCanvas(newW, newH, anchorX, anchorY)) {
            statusMessage = "Resized canvas to ${newW}×${newH}"
        }
    }

    fun cropToSelection() {
        if (NativeEngine.cropToSelection()) {
            val info = NativeEngine.getSpriteInfo()
            statusMessage = "Cropped canvas to ${info.width}×${info.height}"
        }
    }

    fun trimCanvas() {
        if (NativeEngine.trimCanvas()) {
            val info = NativeEngine.getSpriteInfo()
            statusMessage = "Trimmed canvas to ${info.width}×${info.height}"
        } else {
            statusMessage = "Canvas already trimmed"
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

    fun moveFrame(index: Int, delta: Int) {
        if (NativeEngine.moveFrame(index, delta)) {
            statusMessage = if (delta < 0) "Moved frame left" else "Moved frame right"
        }
    }

    fun copyCel(frameIndex: Int, layerIndex: Int) {
        if (NativeEngine.copyCel(frameIndex, layerIndex)) {
            hasCopiedCel = NativeEngine.hasCopiedCel()
            statusMessage = "Copied cel L${layerIndex + 1}·F${frameIndex + 1}"
        }
    }

    fun pasteCel(frameIndex: Int, layerIndex: Int) {
        if (NativeEngine.pasteCel(frameIndex, layerIndex)) {
            statusMessage = "Pasted cel to L${layerIndex + 1}·F${frameIndex + 1}"
        }
    }

    fun setFrameDuration(index: Int, durationMs: Int) {
        NativeEngine.setFrameDuration(index, durationMs)
    }

    fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int = 0) {
        NativeEngine.addTag(name, fromFrame, toFrame, direction)
    }

    fun deleteTag(tagIndex: Int) {
        if (NativeEngine.deleteTag(tagIndex)) {
            activeTagIndex = when {
                activeTagIndex == tagIndex -> null
                activeTagIndex != null && activeTagIndex!! > tagIndex -> activeTagIndex!! - 1
                else -> activeTagIndex
            }
        }
    }

    fun selectFrame(index: Int) {
        NativeEngine.setActiveLayerFrame(spriteInfo.activeLayer, index)
    }

    fun selectLayerFrame(layerIndex: Int, frameIndex: Int) {
        NativeEngine.setActiveLayerFrame(layerIndex, frameIndex)
    }

    fun clearCel(frameIndex: Int, layerIndex: Int) {
        if (NativeEngine.clearCel(frameIndex, layerIndex)) {
            statusMessage = "Cleared cel L${layerIndex + 1}·F${frameIndex + 1}"
        }
    }

    fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int) {
        if (NativeEngine.linkCel(srcFrame, dstFrame, layerIndex)) {
            statusMessage = "Linked F${dstFrame + 1} → F${srcFrame + 1}"
        }
    }

    fun unlinkCel(frameIndex: Int, layerIndex: Int) {
        if (NativeEngine.unlinkCel(frameIndex, layerIndex)) {
            statusMessage = "Unlinked cel L${layerIndex + 1}·F${frameIndex + 1}"
        }
    }

    fun renameLayer(layerIndex: Int, name: String) {
        if (NativeEngine.renameLayer(layerIndex, name)) {
            statusMessage = "Renamed layer to ${name.trim()}"
        }
    }

    fun toggleLayerLocked(layerIndex: Int) {
        val curLocked = spriteInfo.layers.getOrNull(layerIndex)?.locked ?: false
        if (NativeEngine.setLayerLocked(layerIndex, !curLocked)) {
            statusMessage = if (!curLocked) "Locked L${layerIndex + 1}" else "Unlocked L${layerIndex + 1}"
        }
    }

    fun selectPlaybackTag(tagIndex: Int?) {
        if (tagIndex == null || activeTagIndex == tagIndex) {
            activeTagIndex = null
            return
        }
        val tag = spriteInfo.tags.getOrNull(tagIndex)
        if (tag == null) {
            activeTagIndex = null
            return
        }
        activeTagIndex = tagIndex
        val jumpFrame = if (tag.direction == 1) tag.toFrame else tag.fromFrame
        NativeEngine.setActiveLayerFrame(spriteInfo.activeLayer, jumpFrame)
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
            var pingDir = 1
            while (isActive && isPlaying) {
                val info = NativeEngine.getSpriteInfo()
                if (info.frameCount <= 1) break
                val dur = info.frames.getOrNull(info.activeFrame)?.durationMs?.toLong() ?: 100L
                delay(dur.coerceAtLeast(30L))
                val tag = activeTagIndex?.let { info.tags.getOrNull(it) }
                val next = if (tag != null) {
                    val f0 = tag.fromFrame.coerceIn(0, info.frameCount - 1)
                    val f1 = tag.toFrame.coerceIn(f0, info.frameCount - 1)
                    if (f0 == f1) {
                        f0
                    } else {
                        when (tag.direction) {
                            1 -> { // Reverse
                                val prev = info.activeFrame - 1
                                if (prev < f0 || info.activeFrame > f1 || info.activeFrame < f0) f1 else prev
                            }
                            2 -> { // Ping-pong
                                var candidate = info.activeFrame + pingDir
                                if (candidate > f1) {
                                    pingDir = -1
                                    candidate = (f1 - 1).coerceAtLeast(f0)
                                } else if (candidate < f0) {
                                    pingDir = 1
                                    candidate = (f0 + 1).coerceAtMost(f1)
                                }
                                candidate
                            }
                            else -> { // Forward
                                val n = info.activeFrame + 1
                                if (n > f1 || info.activeFrame < f0) f0 else n
                            }
                        }
                    }
                } else {
                    (info.activeFrame + 1) % info.frameCount
                }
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

    fun drawText(x: Int, y: Int, text: String, scale: Int, spacing: Int) {
        val pxCount = NativeEngine.drawText(x, y, text, canvasConfig.colorArgb, scale, spacing)
        if (pxCount > 0) {
            statusMessage = "Stamped pixel text ($pxCount px)"
        }
    }

    fun ditherGradient(colorBArgb: Int, direction: Int, pattern: Int) {
        if (NativeEngine.ditherGradient(canvasConfig.colorArgb, colorBArgb, direction, pattern)) {
            statusMessage = "Applied dither gradient"
        }
    }

    fun adjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean) {
        val touched = NativeEngine.adjustHsb(hueShiftDeg, satDelta, valDelta, allFrames, allLayers)
        statusMessage = if (touched > 0) "Adjusted $touched pixels" else "No pixels changed"
    }

    fun refreshSavedBrushes(context: Context) {
        savedBrushes = BrushLibrary.list(context)
    }

    fun saveCurrentAsBrush(context: Context, name: String) {
        if (selection.active) {
            NativeEngine.copySelection()
        }
        val clip = NativeEngine.getClipboardArgb()
        if (clip == null) {
            statusMessage = "Select or copy pixels first"
            return
        }
        val saved = BrushLibrary.saveBrush(context, name, clip.width, clip.height, clip.argbPixels)
        if (saved != null) {
            savedBrushes = BrushLibrary.list(context)
            statusMessage = "Saved brush '${saved.name}' (${saved.width}×${saved.height})"
        }
    }

    fun equipSavedBrush(context: Context, brush: SavedBrush) {
        val img = BrushLibrary.loadBrushPixels(context, brush)
        if (img != null) {
            NativeEngine.setClipboardArgb(img.width, img.height, img.argbPixels)
            hasClipboard = NativeEngine.hasClipboard()
            selectTool(CanvasTool.STAMP)
            statusMessage = "Brush '${brush.name}' equipped (Stamp)"
        }
    }

    fun deleteSavedBrush(context: Context, id: String) {
        BrushLibrary.deleteBrush(context, id)
        savedBrushes = BrushLibrary.list(context)
    }

    fun queueImportPngLayer(img: ImportedImageBuffer?) {
        pendingImportPngLayer = img
    }

    fun queueImportSheet(img: ImportedImageBuffer?) {
        pendingImportSheet = img
    }

    fun importPngAsLayer(
        img: ImportedImageBuffer,
        layerName: String,
        fitToCanvas: Boolean,
        quantize: QuantizeMode
    ) {
        val curW = spriteInfo.width.coerceAtLeast(1)
        val curH = spriteInfo.height.coerceAtLeast(1)
        val frame = spriteInfo.activeFrame
        val (dstW, dstH, scaled) = if (fitToCanvas && (img.width != curW || img.height != curH)) {
            Triple(curW, curH, ImageImporter.scaleNearest(img.argbPixels, img.width, img.height, curW, curH))
        } else {
            Triple(img.width, img.height, img.argbPixels)
        }
        val palette = spriteInfo.paletteHex.map { parseHexToArgbInt(it) }.toIntArray()
        val finalPixels = ImageImporter.quantizePixels(scaled, dstW, dstH, palette, quantize)

        NativeEngine.beginTransaction()
        try {
            val newLayerIdx = NativeEngine.addLayer(layerName)
            NativeEngine.setActiveLayerFrame(newLayerIdx, frame)
            NativeEngine.blitRgba(0, 0, dstW, dstH, finalPixels)
        } finally {
            NativeEngine.endTransaction()
        }
        pendingImportPngLayer = null
        statusMessage = "Imported '$layerName' (${quantize.label})"
    }

    fun importSpriteSheet(
        img: ImportedImageBuffer,
        frameW: Int,
        frameH: Int,
        durationMs: Int,
        skipEmpty: Boolean,
        quantize: QuantizeMode
    ) {
        val rawFrames = ImageImporter.sliceSpriteSheetFrames(
            src = img.argbPixels,
            srcW = img.width,
            srcH = img.height,
            frameW = frameW,
            frameH = frameH,
            maxFrames = 64,
            skipEmpty = skipEmpty
        )
        if (rawFrames.isEmpty()) {
            statusMessage = "No frames found for ${frameW}×${frameH}"
            return
        }
        val activePalette = spriteInfo.paletteHex.map { parseHexToArgbInt(it) }.toIntArray()
        val frames = rawFrames.map { ImageImporter.quantizePixels(it, frameW, frameH, activePalette, quantize) }

        stopPlayback()
        activeTagIndex = null
        hasCopiedCel = false
        NativeEngine.newSprite(frameW, frameH, 0)
        if (quantize != QuantizeMode.NONE && activePalette.isNotEmpty()) {
            NativeEngine.setPalette(activePalette)
        }
        NativeEngine.setFrameDuration(0, durationMs)
        NativeEngine.blitRgba(0, 0, frameW, frameH, frames[0])
        for (i in 1 until frames.size) {
            val fIdx = NativeEngine.addFrame(durationMs, false)
            NativeEngine.setActiveLayerFrame(0, fIdx)
            NativeEngine.blitRgba(0, 0, frameW, frameH, frames[i])
        }
        NativeEngine.setActiveLayerFrame(0, 0)
        pendingImportSheet = null
        statusMessage = "Imported ${frames.size} frames (${frameW}×${frameH})"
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
