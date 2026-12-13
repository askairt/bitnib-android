package com.bitnib.studio.voxel.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.BrushShape
import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.SpriteExtrudeAxis
import com.bitnib.studio.voxel.SpriteExtrudeMode
import com.bitnib.studio.voxel.SpriteImportPlan
import com.bitnib.studio.voxel.VoxelBox
import com.bitnib.studio.voxel.VoxelCell
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.VoxelGeometry
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.VoxelMath
import com.bitnib.studio.voxel.VoxelRaycastHit
import com.bitnib.studio.voxel.VoxelToolKind
import com.bitnib.studio.voxel.engine.VoxelGlbExport
import com.bitnib.studio.voxel.engine.VoxelLiveSession
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.engine.VoxelObjExport
import com.bitnib.studio.voxel.render.VoxelCamera
import com.bitnib.studio.voxel.render.VoxelGestures
import com.bitnib.studio.voxel.render.ShadowQuality
import com.bitnib.studio.voxel.render.ShaderModConfig
import com.bitnib.studio.voxel.render.ShaderModMath
import com.bitnib.studio.voxel.render.ShaderPreset

/** What the 2D→3D bridge should build from the active sprite. */
data class SpriteImportRequest(
    val mode: SpriteExtrudeMode = SpriteExtrudeMode.EXTRUDE,
    val axis: SpriteExtrudeAxis = SpriteExtrudeAxis.UPRIGHT_Z,
    val depth: Int = 4,
    val sliceThickness: Int = 1
)

/**
 * Holds 3D authoring state: the active tool and palette slot, the Smart Cursor
 * ray hit, the live tool preview, camera framing, symmetry, and the quick shader
 * toggles the viewport reads each frame.
 */
class VoxelViewModel(
    private val spriteSource: SpriteCommandTarget = NativeEngine
) {
    var revision by mutableLongStateOf(VoxelNativeEngine.revision.value)
        private set
    var info by mutableStateOf(VoxelInfo())
        private set
    var cursorMode by mutableStateOf(VoxelCursorMode.SMART_CURSOR)
        private set
    var tool by mutableStateOf(VoxelToolKind.ATTACH)
        private set
    var activeSlot by mutableIntStateOf(1)
        private set
    var paletteColors by mutableStateOf(IntArray(VoxelNativeEngine.PALETTE_SIZE))
        private set
    var paletteTypes by mutableStateOf(IntArray(VoxelNativeEngine.PALETTE_SIZE))
        private set
    var hit by mutableStateOf<VoxelRaycastHit?>(null)
        private set
    var axisLock by mutableStateOf(AxisLock.NONE)
        private set
    var ySliceEnabled by mutableStateOf(false)
        private set
    var ySliceLevel by mutableIntStateOf(0)
        private set
    var symmetryX by mutableStateOf(false)
        private set
    var symmetryY by mutableStateOf(false)
        private set
    var symmetryZ by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /**
     * Phase 3 ShaderMod state. The GL thread reads it every frame, and every
     * setter writes through [requestRender] so a toggle is visible immediately.
     * Seeded from [VoxelLiveSession] so an MCP `voxel_set_shader` call made before
     * the 3D view opened still applies.
     */
    var shaderMod by mutableStateOf(VoxelLiveSession.shaderConfig)
        private set

    /** Per-vertex voxel AO, mirrored from [shaderMod] for the HUD quick pill. */
    val aoEnabled: Boolean get() = shaderMod.aoEnabled

    /** Flat-albedo path, mirrored from [shaderMod] for the HUD quick pill. */
    val unlitFast: Boolean get() = shaderMod.unlit

    val shadowsEnabled: Boolean get() = shaderMod.shadowsEnabled
    var cameraPreset by mutableStateOf<CameraPreset?>(CameraPreset.ISO)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    // ---- Phase 2 tool parameters -------------------------------------------

    var brushSize by mutableIntStateOf(1)
        private set
    var brushShape by mutableStateOf(BrushShape.CUBE)
        private set
    var boxHollow by mutableStateOf(false)
        private set

    /** First Box/Line corner, waiting for the second tap to commit. */
    var anchor by mutableStateOf<VoxelCell?>(null)
        private set

    var showMaterialSheet by mutableStateOf(false)
        private set
    var showExtrude2DDialog by mutableStateOf(false)
        private set
    var showShaderSheet by mutableStateOf(false)
        private set
    var showRenderSheet by mutableStateOf(false)
        private set
    var showIoSheet by mutableStateOf(false)
        private set

    /** Live camera angles for the interactive camera cube. */
    var cameraYawDeg by mutableFloatStateOf(0f)
        private set
    var cameraPitchDeg by mutableFloatStateOf(0f)
        private set

    val camera = VoxelCamera()

    /** Ghost voxels for the current tool, mirrors included. Read by the GL thread. */
    @Volatile
    var reticleCells: List<VoxelCell> = emptyList()
        private set

    /** Ghost cells for the anchored Line tool. Read by the GL thread. */
    @Volatile
    var previewLineCells: List<VoxelCell> = emptyList()
        private set

    /** Ghost bounds for the anchored Box tool. Read by the GL thread. */
    @Volatile
    var previewBox: VoxelBox? = null
        private set

    /** Set by the viewport so edits can ask for a redraw without polling. */
    var onRenderRequest: (() -> Unit)? = null

    private var axisAnchor: VoxelCell? = null

    /** Slice the ray falls back to when it misses geometry: ground by default. */
    val effectiveSliceLevel: Int get() = if (ySliceEnabled) ySliceLevel else 0

    val activeBrushShape: Boolean get() = brushShape == BrushShape.SPHERE

    init {
        refreshFromEngine()
        activeSlot = VoxelNativeEngine.activeSlot().coerceAtLeast(1)
        camera.applyPreset(CameraPreset.ISO, info)
        camera.orthographic = shaderMod.orthographic
        syncCameraState()
        // The MCP bridge has no ViewModel reference, so the live viewport
        // publishes its shader sink here while 3D is mounted.
        VoxelLiveSession.shaderConfig = shaderMod
        VoxelLiveSession.shaderApplier = { config -> applyShaderMod(config) }
    }

    fun refreshFromEngine() {
        info = VoxelNativeEngine.volumeInfo()
        canUndo = VoxelNativeEngine.canUndo()
        canRedo = VoxelNativeEngine.canRedo()
        revision = VoxelNativeEngine.revision.value
        val colors = VoxelNativeEngine.paletteColors()
        if (!colors.contentEquals(paletteColors)) paletteColors = colors
        val types = VoxelNativeEngine.materialTypes()
        if (!types.contentEquals(paletteTypes)) paletteTypes = types
        recomputeReticle()
    }

    // ---- Smart Cursor ------------------------------------------------------

    fun updateHit(raw: VoxelRaycastHit?) {
        val next = if (raw == null || !raw.hit) {
            null
        } else {
            // Ground-plane hits are the only target on an empty volume, so they
            // are snapped into the footprint before anything else looks at them.
            VoxelMath.applyAxisLock(VoxelMath.snapPlaneHit(raw, info), axisLock, axisAnchor)
        }
        if (next != hit) {
            hit = next
            recomputeReticle()
        }
    }

    fun selectCursorMode(mode: VoxelCursorMode) {
        if (cursorMode == mode) return
        cursorMode = mode
        statusMessage = when (mode) {
            VoxelCursorMode.SMART_CURSOR -> "Smart Cursor \u00B7 1F glide, 2F orbit, 3F pan"
            VoxelCursorMode.ORBIT -> "Orbit \u00B7 1F orbit, 2F pan + pinch zoom"
            VoxelCursorMode.PAN -> "Pan \u00B7 1F pan, 2F orbit + pinch zoom"
        }
        requestRender()
    }

    fun toggleCursorMode() {
        selectCursorMode(cursorMode.next())
    }

    /** Smart -> Orbit -> Pan quick cycle used by the thumb-grid nav chip. */
    fun cycleCursorMode() = toggleCursorMode()

    fun toggleAxisLock(axis: AxisLock) {
        axisLock = if (axisLock == axis) AxisLock.NONE else axis
        axisAnchor = if (axisLock == AxisLock.NONE) null else hit?.let { VoxelCell(it.voxelX, it.voxelY, it.voxelZ) }
        hit?.let { updateHit(it) }
        recomputeReticle()
        requestRender()
    }

    fun enableYSlice(enabled: Boolean) {
        ySliceEnabled = enabled
        if (enabled && ySliceLevel == 0) ySliceLevel = hit?.voxelY?.coerceAtLeast(0) ?: 0
        recomputeReticle()
        requestRender()
    }

    fun updateYSliceLevel(level: Int) {
        ySliceLevel = level.coerceIn(0, (info.height - 1).coerceAtLeast(0))
        recomputeReticle()
        requestRender()
    }

    fun toggleYSlice() = enableYSlice(!ySliceEnabled)

    fun toggleSymmetry(axis: AxisLock) {
        when (axis) {
            AxisLock.X -> symmetryX = !symmetryX
            AxisLock.Y -> symmetryY = !symmetryY
            AxisLock.Z -> symmetryZ = !symmetryZ
            AxisLock.NONE -> Unit
        }
        recomputeReticle()
        requestRender()
    }

    /** Symmetry planes the viewport draws as translucent mirrors, one per axis. */
    fun symmetryPlanes(): List<AxisLock> = buildList {
        if (symmetryX) add(AxisLock.X)
        if (symmetryY) add(AxisLock.Y)
        if (symmetryZ) add(AxisLock.Z)
    }

    fun selectTool(next: VoxelToolKind) {
        if (tool == next) return
        tool = next
        anchor = null
        recomputeReticle()
        requestRender()
    }

    // ---- Phase 2 tool parameters -------------------------------------------

    fun updateBrushSize(size: Int) {
        val clamped = VoxelGeometry.clampBrushSize(size)
        if (brushSize == clamped) return
        brushSize = clamped
        recomputeReticle()
        requestRender()
    }

    fun nudgeBrushSize(delta: Int) = updateBrushSize(brushSize + delta)

    /** Steps 1 -> 5 and wraps, for the brush chip that doubles as the readout. */
    fun cycleBrushSize() {
        updateBrushSize(if (brushSize >= VoxelGeometry.MAX_BRUSH_SIZE) 1 else brushSize + 1)
    }

    fun cycleBrushShape() {
        brushShape = if (brushShape == BrushShape.CUBE) BrushShape.SPHERE else BrushShape.CUBE
        recomputeReticle()
        requestRender()
    }

    fun toggleBoxHollow() {
        boxHollow = !boxHollow
        recomputeReticle()
        requestRender()
    }

    fun clearAnchor() {
        if (anchor == null) return
        anchor = null
        recomputeReticle()
        requestRender()
    }

    // ---- Palette -----------------------------------------------------------

    fun selectSlot(slot: Int) {
        if (slot < 1 || slot >= VoxelNativeEngine.PALETTE_SIZE) return
        activeSlot = slot
        VoxelNativeEngine.setActiveSlot(slot)
        requestRender()
    }

    fun slotColor(slot: Int): Int = paletteColors.getOrElse(slot) { 0 }

    fun slotType(slot: Int): VoxelMaterialType =
        VoxelMaterialType.fromNativeId(paletteTypes.getOrElse(slot) { 0 })

    fun isTranslucentSlot(slot: Int): Boolean = slotType(slot).isTranslucent

    fun activeMaterial(): VoxelMaterial = VoxelNativeEngine.material(activeSlot)

    /**
     * Writes the edited material for the active slot. Colour and PBR scalars are
     * LUT lookups, so dragging a slider costs one small texture upload; only a
     * change of material family (opaque <-> translucent) re-meshes, because the
     * family decides which render pass a face belongs to.
     */
    fun applyActiveMaterial(material: VoxelMaterial): Boolean {
        if (material.slot != activeSlot) return false
        val ok = VoxelNativeEngine.setMaterial(material)
        if (ok) {
            refreshFromEngine()
            requestRender()
        }
        return ok
    }

    fun updateActiveMaterial(
        colorArgb: Int = -1,
        type: VoxelMaterialType? = null,
        roughness: Float? = null,
        metallic: Float? = null,
        emission: Float? = null,
        opacity: Float? = null,
        ior: Float? = null
    ) {
        val current = activeMaterial()
        applyActiveMaterial(
            current.copy(
                colorArgb = if (colorArgb >= 0) colorArgb else current.colorArgb,
                type = type ?: current.type,
                roughness = roughness ?: current.roughness,
                metallic = metallic ?: current.metallic,
                emission = emission ?: current.emission,
                opacity = opacity ?: current.opacity,
                ior = ior ?: current.ior
            )
        )
    }

    fun openMaterialSheet() {
        showMaterialSheet = true
    }

    fun closeMaterialSheet() {
        showMaterialSheet = false
    }

    // ---- Edits -------------------------------------------------------------

    fun performPrimary(): Boolean = when (tool) {
        VoxelToolKind.ATTACH -> attachAtCursor()
        VoxelToolKind.CARVE -> carveAtCursor()
        VoxelToolKind.PAINT -> paintAtCursor()
        VoxelToolKind.EYEDROPPER -> performEyedropper()
        VoxelToolKind.BOX -> boxAtCursor()
        VoxelToolKind.LINE -> lineAtCursor()
        VoxelToolKind.EXTRUDE_FACE -> extrudeFaceAtCursor()
        VoxelToolKind.FLOOD_FILL -> floodFillAtCursor()
    }

    fun performCarve(): Boolean = carveAtCursor()

    fun attachAtCursor(): Boolean {
        val cell = VoxelMath.attachTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.attach(
                cell.x, cell.y, cell.z, activeSlot,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel,
                brushSize, activeBrushShape
            )
        )
    }

    fun carveAtCursor(): Boolean {
        val cell = VoxelMath.surfaceTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.carve(
                cell.x, cell.y, cell.z,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel,
                brushSize, activeBrushShape
            )
        )
    }

    fun paintAtCursor(): Boolean {
        val cell = VoxelMath.surfaceTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.paint(
                cell.x, cell.y, cell.z, activeSlot,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel,
                brushSize, activeBrushShape
            )
        )
    }

    /**
     * Box and Line share the two-tap anchor workflow, which reads the same in
     * Smart Cursor (glide the reticle between taps) and Direct mode (tap, orbit,
     * tap): the first tap drops corner A, the second commits the run.
     */
    fun boxAtCursor(): Boolean {
        val target = VoxelMath.attachTarget(hit, info) ?: return reportNoTarget()
        val start = anchor
        if (start == null) {
            anchor = target
            statusMessage = "Corner A ${target.x}, ${target.y}, ${target.z} — tap again to place"
            recomputeReticle()
            requestRender()
            return true
        }
        val changed = VoxelNativeEngine.box(
            start.x, start.y, start.z, target.x, target.y, target.z, activeSlot, boxHollow,
            symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
        )
        anchor = null
        val placed = applyEdit(changed)
        if (!placed) statusMessage = "Box is empty or already filled"
        return placed
    }

    fun lineAtCursor(): Boolean {
        val target = VoxelMath.attachTarget(hit, info) ?: return reportNoTarget()
        val start = anchor
        if (start == null) {
            anchor = target
            statusMessage = "Line start ${target.x}, ${target.y}, ${target.z} — tap again to draw"
            recomputeReticle()
            requestRender()
            return true
        }
        val changed = VoxelNativeEngine.line(
            start.x, start.y, start.z, target.x, target.y, target.z, activeSlot,
            symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
        )
        anchor = null
        val drawn = applyEdit(changed)
        if (!drawn) statusMessage = "Line is already filled"
        return drawn
    }

    fun extrudeFaceAtCursor(): Boolean {
        val current = hit ?: return reportNoTarget()
        if (current.isGroundPlane) {
            statusMessage = "Extrude needs a voxel face, not the ground grid"
            return false
        }
        val cell = VoxelMath.surfaceTarget(current, info) ?: return reportNoTarget()
        val changed = VoxelNativeEngine.extrudeFace(
            cell.x, cell.y, cell.z, current.normalX, current.normalY, current.normalZ, activeSlot,
            symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
        )
        val grown = applyEdit(changed)
        if (!grown) statusMessage = "Nothing to extrude under the cursor"
        return grown
    }

    fun floodFillAtCursor(): Boolean {
        val current = hit ?: return reportNoTarget()
        val cell = VoxelMath.surfaceTarget(current, info)
        if (cell == null || VoxelNativeEngine.getVoxel(cell.x, cell.y, cell.z) == 0) {
            statusMessage = "Flood fill needs a voxel to flood from"
            return false
        }
        val changed = VoxelNativeEngine.floodFill(
            cell.x, cell.y, cell.z, activeSlot,
            symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
        )
        val filled = applyEdit(changed)
        if (!filled) statusMessage = "Everything connected is already #$activeSlot"
        return filled
    }

    fun performEyedropper(): Boolean {
        val cell = VoxelMath.surfaceTarget(hit, info)
        if (cell == null) {
            statusMessage = "Nothing under the cursor to pick"
            return false
        }
        val slot = VoxelNativeEngine.eyedropper(cell.x, cell.y, cell.z)
        if (slot <= 0) {
            statusMessage = "Nothing under the cursor to pick"
            return false
        }
        selectSlot(slot)
        return true
    }

    private fun applyEdit(changed: Int): Boolean {
        if (changed <= 0) return false
        refreshFromEngine()
        requestRender()
        return true
    }

    private fun reportNoTarget(): Boolean {
        statusMessage = "No voxel target under the cursor"
        return false
    }

    fun undo(): Boolean {
        val ok = VoxelNativeEngine.undo()
        if (ok) {
            anchor = null
            refreshFromEngine()
            requestRender()
        }
        return ok
    }

    fun redo(): Boolean {
        val ok = VoxelNativeEngine.redo()
        if (ok) {
            anchor = null
            refreshFromEngine()
            requestRender()
        }
        return ok
    }

    fun newVolume(width: Int, height: Int, depth: Int) {
        VoxelNativeEngine.newVolume(width, height, depth)
        axisAnchor = null
        anchor = null
        selectTool(VoxelToolKind.ATTACH)
        refreshFromEngine()
        camera.applyPreset(cameraPreset ?: CameraPreset.ISO, info)
        syncCameraState()
        requestRender()
    }

    fun resetVolume() = newVolume(
        VoxelMath.DEFAULT_VOLUME_DIM,
        VoxelMath.DEFAULT_VOLUME_DIM,
        VoxelMath.DEFAULT_VOLUME_DIM
    )

    fun clearVolume() {
        VoxelNativeEngine.clearVolume()
        anchor = null
        refreshFromEngine()
        requestRender()
    }

    // ---- 2D -> 3D sprite bridge -------------------------------------------

    fun spriteInfo(): SpriteInfo? = runCatching { spriteSource.getSpriteInfo() }.getOrNull()

    fun openExtrude2DDialog() {
        showExtrude2DDialog = true
    }

    fun closeExtrude2DDialog() {
        showExtrude2DDialog = false
    }

    /**
     * Builds the voxel plan for an import without writing anything: the dialog
     * shows the real cell count and palette cost before the user commits.
     * Quantization is performed here so the reported slots are the ones the
     * engine will actually use on commit.
     */
    fun buildSpriteImportPlan(request: SpriteImportRequest): SpriteImportPlan? {
        val sprite = spriteInfo() ?: return null
        val frames = spriteFrames(sprite, request.mode) ?: return null
        val unique = VoxelGeometry.uniqueSpriteColors(
            frames.flatMap { it.toList() }.toIntArray()
        )
        if (unique.isEmpty()) return SpriteImportPlan(emptyList(), emptyList(), 0)
        val slots = VoxelNativeEngine.quantizeColors(unique.toIntArray())
        val slotMap = unique.mapIndexedNotNull { index, color ->
            val slot = slots.getOrElse(index) { 0 }
            if (slot > 0) color to slot else null
        }.toMap()
        return VoxelGeometry.planSpriteImport(
            frames = frames,
            srcWidth = sprite.width,
            srcHeight = sprite.height,
            info = info,
            axis = request.axis,
            mode = request.mode,
            depth = request.depth,
            sliceThickness = request.sliceThickness,
            slots = slotMap
        )
    }

    /** Commits the import as a single Undo step. */
    fun importSprite(request: SpriteImportRequest): Boolean {
        val sprite = spriteInfo()
        if (sprite == null) {
            statusMessage = "No 2D sprite to read"
            return false
        }
        val frames = spriteFrames(sprite, request.mode)
        if (frames == null || frames.isEmpty()) {
            statusMessage = "2D sprite has no readable frames"
            return false
        }
        val framePixels = sprite.width * sprite.height
        if (frames.any { it.size < framePixels }) {
            statusMessage = "2D sprite read returned the wrong size"
            return false
        }
        val flat = IntArray(framePixels * frames.size)
        frames.forEachIndexed { index, pixels ->
            pixels.copyInto(flat, index * framePixels, 0, framePixels)
        }
        val changed = VoxelNativeEngine.extrude2D(
            flat,
            sprite.width,
            sprite.height,
            frames.size,
            request.axis.nativeId,
            if (request.mode == SpriteExtrudeMode.LAYER_STACK) 1 else 0,
            request.depth,
            request.sliceThickness,
            symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
        )
        refreshFromEngine()
        requestRender()
        statusMessage = when {
            changed > 0 -> "Imported $changed voxels from the 2D sprite"
            else -> "Nothing opaque to import, or it is already placed"
        }
        return changed > 0
    }

    private fun spriteFrames(sprite: SpriteInfo, mode: SpriteExtrudeMode): List<IntArray>? {
        val count = if (mode == SpriteExtrudeMode.LAYER_STACK) {
            sprite.frameCount.coerceAtLeast(1)
        } else {
            1
        }
        val frames = ArrayList<IntArray>(count)
        for (index in 0 until count) {
            val frame = if (mode == SpriteExtrudeMode.LAYER_STACK) index else sprite.activeFrame
            val pixels = runCatching { spriteSource.getCompositeRgba(frame, 0) }.getOrNull()
                ?: return null
            frames.add(pixels)
        }
        return frames
    }

    // ---- Camera ------------------------------------------------------------

    fun applyCameraPreset(preset: CameraPreset) {
        camera.applyPreset(preset, info)
        cameraPreset = preset
        syncCameraState()
        requestRender()
    }

    fun orbitCamera(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int) {
        val degrees = VoxelGestures.orbitDeltaDegrees(deltaXPx, deltaYPx, viewportHeightPx)
        orbitCameraByDegrees(degrees[0], degrees[1])
    }

    /**
     * Orbit with degrees the gesture layer already scaled, so a two-finger
     * orbit and a one-finger orbit share exactly one sensitivity convention.
     */
    fun orbitCameraByDegrees(deltaYawDeg: Float, deltaPitchDeg: Float) {
        camera.orbit(deltaYawDeg, deltaPitchDeg)
        cameraPreset = null
        syncCameraState()
        requestRender()
    }

    /** Camera cube drags: free yaw/pitch without touching zoom or framing. */
    fun orientCamera(yawDeg: Float, pitchDeg: Float) {
        camera.orientToward(yawDeg, pitchDeg)
        cameraPreset = null
        syncCameraState()
        requestRender()
    }

    fun fitCamera() = applyCameraPreset(CameraPreset.FIT)

    fun panCamera(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int) {
        camera.pan(deltaXPx, deltaYPx, viewportHeightPx)
        requestRender()
    }

    fun zoomCamera(factor: Float) {
        camera.zoomBy(factor)
        requestRender()
    }

    // ---- View toggles ------------------------------------------------------

    /** Single write path for the render config, so the camera never desyncs. */
    private fun applyShaderMod(next: ShaderModConfig) {
        shaderMod = next
        VoxelLiveSession.shaderConfig = next
        camera.orthographic = next.orthographic
        requestRender()
    }

    /** Entry point for out-of-band shader changes (MCP `voxel_set_shader`). */
    fun applyShaderConfig(next: ShaderModConfig) {
        applyShaderMod(next)
        statusMessage = "${next.preset.label}: ${next.preset.mood}"
    }

    fun setShaderPreset(preset: ShaderPreset) {
        applyShaderMod(shaderMod.withPreset(preset))
        statusMessage = "${preset.label}: ${preset.mood}"
    }

    fun setShadowQuality(quality: ShadowQuality) = applyShaderMod(shaderMod.withShadowQuality(quality))

    fun toggleShadows() = setShadowQuality(shaderMod.shadows.next())

    fun toggleAo() = applyShaderMod(shaderMod.withAo(!shaderMod.aoEnabled))

    fun toggleBloom() = applyShaderMod(shaderMod.withBloom(!shaderMod.bloom))

    fun toggleWaterGlassFx() = applyShaderMod(shaderMod.withWaterGlassFx(!shaderMod.waterGlassFx))

    fun toggleSkyAndFog() = applyShaderMod(shaderMod.withSkyAndFog(!shaderMod.skyAndFog))

    fun toggleGrid() = applyShaderMod(shaderMod.withGrid(!shaderMod.gridEnabled))

    fun toggleProjection() = setOrthographic(!shaderMod.orthographic)

    fun setOrthographic(enabled: Boolean) = applyShaderMod(shaderMod.withOrthographic(enabled))

    fun setSunElevation(degrees: Float) = applyShaderMod(shaderMod.withSunElevation(degrees))

    fun setSunAzimuth(degrees: Float) = applyShaderMod(shaderMod.withSunAzimuth(degrees))

    fun setExposure(ev: Float) = applyShaderMod(shaderMod.withExposure(ev))

    /** Flat-albedo fast path, also reachable through the `Fast` preset. */
    fun toggleUnlitFast() = applyShaderMod(shaderMod.withUnlit(!shaderMod.unlit))

    /** Sky/fog colours for the sheet's sun readout. */
    fun sunDirection(): FloatArray {
        val light = shaderMod.lightDirection()
        return floatArrayOf(light.x, light.y, light.z)
    }

    fun isNightLighting(): Boolean = ShaderModMath.isNight(shaderMod.sunElevationDeg)

    fun openShaderSheet() {
        showShaderSheet = true
    }

    fun closeShaderSheet() {
        showShaderSheet = false
    }

    fun openRenderSheet() {
        showRenderSheet = true
    }

    fun closeRenderSheet() {
        showRenderSheet = false
    }

    fun openIoSheet() {
        showIoSheet = true
    }

    fun closeIoSheet() {
        showIoSheet = false
    }

    // ---- Model files (.vox / .glb / .obj) ----------------------------------

    /**
     * Replaces the whole document with a MagicaVoxel file. The native loader
     * resets the volume, palette and Undo history, so the camera is re-fitted
     * around the imported bounds.
     */
    fun importVox(bytes: ByteArray): Boolean {
        val ok = VoxelNativeEngine.loadVox(bytes)
        if (!ok) {
            statusMessage = "Could not read that .vox file"
            return false
        }
        anchor = null
        axisAnchor = null
        refreshFromEngine()
        camera.applyPreset(cameraPreset ?: CameraPreset.ISO, info)
        syncCameraState()
        requestRender()
        statusMessage =
            "Imported .vox ${info.width}\u00D7${info.height}\u00D7${info.depth} \u00B7 ${info.filledVoxels} voxels"
        return true
    }

    fun exportVoxBytes(): ByteArray = VoxelNativeEngine.exportVox()

    fun exportGlbResult(): VoxelGlbExport = VoxelNativeEngine.exportGlb()

    fun exportObjTexts(): VoxelObjExport = VoxelNativeEngine.exportObj()

    /** Export results and other out-of-band notices land in the HUD status pill. */
    fun setStatus(message: String) {
        statusMessage = message
    }

    fun clearStatus() {
        statusMessage = null
    }

    fun requestRender() {
        onRenderRequest?.invoke()
    }

    // ---- Preview -----------------------------------------------------------

    private fun recomputeReticle() {
        val current = hit
        if (current == null) {
            clearPreviews()
            return
        }
        val brush = activeBrushShape
        when (tool) {
            VoxelToolKind.BOX -> {
                previewLineCells = emptyList()
                val target = VoxelMath.attachTarget(current, info)
                val start = anchor
                if (target == null) {
                    previewBox = null
                    reticleCells = emptyList()
                    return
                }
                reticleCells = previewFootprint(target, brush)
                previewBox = start?.let { VoxelGeometry.boxBounds(it, target) }
            }

            VoxelToolKind.LINE -> {
                previewBox = null
                val target = VoxelMath.attachTarget(current, info)
                val start = anchor
                if (target == null) {
                    previewLineCells = emptyList()
                    reticleCells = emptyList()
                    return
                }
                reticleCells = previewFootprint(target, brush)
                previewLineCells = start?.let {
                    VoxelGeometry.lineCells(
                        it, target, VoxelGeometry.MAX_LINE_PREVIEW_CELLS
                    )
                }.orEmpty()
            }

            VoxelToolKind.EXTRUDE_FACE, VoxelToolKind.FLOOD_FILL -> {
                previewBox = null
                previewLineCells = emptyList()
                val cell = VoxelMath.surfaceTarget(current, info)
                reticleCells = if (cell == null) {
                    emptyList()
                } else {
                    previewFootprint(cell, brush)
                }
            }

            VoxelToolKind.EYEDROPPER -> {
                previewBox = null
                previewLineCells = emptyList()
                val cell = VoxelMath.surfaceTarget(current, info)
                reticleCells = cell?.let { listOf(it) }.orEmpty()
            }

            VoxelToolKind.ATTACH -> {
                previewBox = null
                previewLineCells = emptyList()
                val cell = VoxelMath.attachTarget(current, info)
                reticleCells = if (cell == null) emptyList() else previewFootprint(cell, brush)
            }

            VoxelToolKind.CARVE, VoxelToolKind.PAINT -> {
                previewBox = null
                previewLineCells = emptyList()
                val cell = VoxelMath.surfaceTarget(current, info)
                reticleCells = if (cell == null) emptyList() else previewFootprint(cell, brush)
            }
        }
    }

    private fun clearPreviews() {
        reticleCells = emptyList()
        previewLineCells = emptyList()
        previewBox = null
    }

    /** Brush footprint around [cell] with every mirror plane folded in. */
    private fun previewFootprint(cell: VoxelCell, sphere: Boolean): List<VoxelCell> {
        val footprint = VoxelGeometry.brushCells(cell, brushSize, sphere, info)
        if (!symmetryX && !symmetryY && !symmetryZ) return footprint
        val mirrored = LinkedHashSet<VoxelCell>(footprint.size * 4)
        for (stamp in footprint) {
            for (mirror in VoxelMath.symmetryTargets(stamp, info, symmetryX, symmetryY, symmetryZ)) {
                mirrored.add(mirror)
                if (mirrored.size >= MAX_BRUSH_PREVIEW_CELLS) return mirrored.toList()
            }
        }
        return mirrored.toList()
    }

    private fun syncCameraState() {
        cameraYawDeg = camera.yawDeg
        cameraPitchDeg = camera.pitchDeg
    }

    private companion object {
        /** Ghost budget: a 5-wide sphere with all three mirrors is 1000 cells. */
        const val MAX_BRUSH_PREVIEW_CELLS = 1024
    }
}
