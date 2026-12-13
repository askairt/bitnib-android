package com.bitnib.studio.voxel.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.VoxelCell
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.VoxelMath
import com.bitnib.studio.voxel.VoxelRaycastHit
import com.bitnib.studio.voxel.VoxelToolKind
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.render.VoxelCamera
import com.bitnib.studio.voxel.render.VoxelGestures

/**
 * Holds 3D authoring state: the active tool and palette slot, the Smart Cursor
 * ray hit, camera framing, symmetry, and the quick shader toggles the viewport
 * reads each frame.
 */
class VoxelViewModel {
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
    var aoEnabled by mutableStateOf(true)
        private set
    /** Placeholder for the Phase 3 shadow map; the toggle is already wired. */
    var shadowsEnabled by mutableStateOf(false)
        private set
    var unlitFast by mutableStateOf(false)
        private set
    var cameraPreset by mutableStateOf(CameraPreset.ISO)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    val camera = VoxelCamera()

    /** Ghost voxels for the current tool, mirrors included. Read by the GL thread. */
    @Volatile
    var reticleCells: List<VoxelCell> = emptyList()
        private set

    /** Set by the viewport so edits can ask for a redraw without polling. */
    var onRenderRequest: (() -> Unit)? = null

    private var axisAnchor: VoxelCell? = null

    /** Slice the ray falls back to when it misses geometry: ground by default. */
    val effectiveSliceLevel: Int get() = if (ySliceEnabled) ySliceLevel else 0

    init {
        refreshFromEngine()
        activeSlot = VoxelNativeEngine.activeSlot().coerceAtLeast(1)
        camera.applyPreset(CameraPreset.ISO, info)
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
            VoxelMath.applyAxisLock(raw, axisLock, axisAnchor)
        }
        if (next != hit) {
            hit = next
            recomputeReticle()
        }
    }

    fun selectCursorMode(mode: VoxelCursorMode) {
        if (cursorMode == mode) return
        cursorMode = mode
        requestRender()
    }

    fun toggleCursorMode() {
        selectCursorMode(
            if (cursorMode == VoxelCursorMode.SMART_CURSOR) VoxelCursorMode.ORBIT
            else VoxelCursorMode.SMART_CURSOR
        )
    }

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

    fun selectTool(next: VoxelToolKind) {
        if (tool == next) return
        tool = next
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

    // ---- Edits -------------------------------------------------------------

    fun performPrimary(): Boolean = when (tool) {
        VoxelToolKind.ATTACH -> attachAtCursor()
        VoxelToolKind.CARVE -> carveAtCursor()
        VoxelToolKind.PAINT -> paintAtCursor()
        VoxelToolKind.EYEDROPPER -> performEyedropper()
    }

    fun performCarve(): Boolean = carveAtCursor()

    fun attachAtCursor(): Boolean {
        val cell = VoxelMath.attachTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.attach(
                cell.x, cell.y, cell.z, activeSlot,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
            )
        )
    }

    fun carveAtCursor(): Boolean {
        val cell = VoxelMath.surfaceTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.carve(
                cell.x, cell.y, cell.z,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
            )
        )
    }

    fun paintAtCursor(): Boolean {
        val cell = VoxelMath.surfaceTarget(hit, info) ?: return reportNoTarget()
        return applyEdit(
            VoxelNativeEngine.paint(
                cell.x, cell.y, cell.z, activeSlot,
                symmetryX, symmetryY, symmetryZ, ySliceEnabled, effectiveSliceLevel
            )
        )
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
            refreshFromEngine()
            requestRender()
        }
        return ok
    }

    fun redo(): Boolean {
        val ok = VoxelNativeEngine.redo()
        if (ok) {
            refreshFromEngine()
            requestRender()
        }
        return ok
    }

    fun newVolume(width: Int, height: Int, depth: Int) {
        VoxelNativeEngine.newVolume(width, height, depth)
        axisAnchor = null
        selectTool(VoxelToolKind.ATTACH)
        refreshFromEngine()
        camera.applyPreset(cameraPreset, info)
        requestRender()
    }

    fun resetVolume() = newVolume(
        VoxelMath.DEFAULT_VOLUME_DIM,
        VoxelMath.DEFAULT_VOLUME_DIM,
        VoxelMath.DEFAULT_VOLUME_DIM
    )

    fun clearVolume() {
        VoxelNativeEngine.clearVolume()
        refreshFromEngine()
        requestRender()
    }

    // ---- Camera ------------------------------------------------------------

    fun applyCameraPreset(preset: CameraPreset) {
        camera.applyPreset(preset, info)
        cameraPreset = preset
        requestRender()
    }

    fun orbitCamera(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int) {
        val degrees = VoxelGestures.orbitDeltaDegrees(deltaXPx, deltaYPx, viewportHeightPx)
        camera.orbit(degrees[0], degrees[1])
        requestRender()
    }

    fun panCamera(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int) {
        camera.pan(deltaXPx, deltaYPx, viewportHeightPx)
        requestRender()
    }

    fun zoomCamera(factor: Float) {
        camera.zoomBy(factor)
        requestRender()
    }

    // ---- View toggles ------------------------------------------------------

    fun toggleAo() {
        aoEnabled = !aoEnabled
        requestRender()
    }

    fun toggleUnlitFast() {
        unlitFast = !unlitFast
        requestRender()
    }

    fun toggleShadows() {
        shadowsEnabled = !shadowsEnabled
        requestRender()
    }

    fun clearStatus() {
        statusMessage = null
    }

    fun requestRender() {
        onRenderRequest?.invoke()
    }

    private fun recomputeReticle() {
        val current = hit
        if (current == null) {
            reticleCells = emptyList()
            return
        }
        val primary = when (tool) {
            VoxelToolKind.CARVE, VoxelToolKind.EYEDROPPER ->
                VoxelMath.surfaceTarget(current, info)
            else -> VoxelMath.attachTarget(current, info)
        }
        if (primary == null) {
            reticleCells = emptyList()
            return
        }
        reticleCells = if (tool == VoxelToolKind.EYEDROPPER) {
            listOf(primary)
        } else {
            VoxelMath.symmetryTargets(primary, info, symmetryX, symmetryY, symmetryZ)
        }
    }
}
