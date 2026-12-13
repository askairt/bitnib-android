package com.bitnib.studio.voxel.engine

import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.VoxelRaycastHit
import com.bitnib.studio.voxel.VoxelRay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kotlin face of the C++20 voxel engine. Mirrors [com.bitnib.studio.engine.NativeEngine]:
 * one singleton, one `revision` flow, and every mutating call refreshes it so the
 * viewport can diff meshes and the HUD without polling individual getters.
 */
object VoxelNativeEngine {
    init {
        System.loadLibrary("bitnib_engine")
    }

    const val PALETTE_SIZE = 256
    const val PALETTE_SLOTS = 255
    const val LUT_WIDTH = 256
    /** Row 0 colour, row 1 PBR params, row 2 material type. */
    const val LUT_HEIGHT = 3
    const val LUT_BYTES = LUT_WIDTH * LUT_HEIGHT * 4
    const val VERTEX_FLOATS = 4
    const val CHUNK_SUMMARY_STRIDE = 7

    private val _revision = MutableStateFlow(1L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun syncRevision() {
        _revision.value = nativeGetRevision()
    }

    fun volumeInfo(): VoxelInfo {
        val raw = nativeGetVolumeInfo()
        if (raw.size < 9) return VoxelInfo()
        return VoxelInfo(
            width = raw[0],
            height = raw[1],
            depth = raw[2],
            chunksX = raw[3],
            chunksY = raw[4],
            chunksZ = raw[5],
            chunkCount = raw[6],
            filledVoxels = raw[7],
            allocatedChunks = raw[8]
        )
    }

    /** Resets to [width] x [height] x [depth] and reseeds the starter mascot. */
    fun newVolume(width: Int, height: Int, depth: Int): Boolean {
        val ok = nativeNewVolume(width, height, depth)
        if (ok) syncRevision()
        return ok
    }

    fun clearVolume(): Boolean {
        val ok = nativeClearVolume()
        if (ok) syncRevision()
        return ok
    }

    fun getVoxel(x: Int, y: Int, z: Int): Int = nativeGetVoxel(x, y, z)

    fun activeSlot(): Int = nativeGetActiveSlot()

    fun setActiveSlot(slot: Int) {
        nativeSetActiveSlot(slot)
    }

    fun paletteColors(): IntArray = nativeGetPaletteColors()

    fun materialTypes(): IntArray = nativeGetMaterialTypes()

    fun material(slot: Int): VoxelMaterial {
        val colors = nativeGetPaletteColors()
        val types = nativeGetMaterialTypes()
        val params = nativeGetMaterialParams(slot)
        val colorArgb = if (slot in colors.indices) colors[slot] else 0
        val type = if (slot in types.indices) VoxelMaterialType.fromNativeId(types[slot]) else VoxelMaterialType.MATTE
        return VoxelMaterial(
            slot = slot,
            colorArgb = colorArgb,
            type = type,
            roughness = params.getOrElse(1) { 1f },
            metallic = params.getOrElse(2) { 0f },
            emission = params.getOrElse(3) { 0f },
            opacity = params.getOrElse(4) { 1f },
            ior = params.getOrElse(5) { 1.45f }
        )
    }

    fun setMaterial(material: VoxelMaterial): Boolean {
        val ok = nativeSetMaterial(
            material.slot,
            material.colorArgb,
            material.type.nativeId,
            material.roughness,
            material.metallic,
            material.emission,
            material.opacity,
            material.ior
        )
        if (ok) syncRevision()
        return ok
    }

    /** 256 x 2 RGBA8 LUT: row 0 colour, row 1 (roughness, metallic, emission, opacity). */
    fun paletteLut(): ByteArray = nativeGetPaletteLut()

    /** Forces a full remesh, used after a lost GL context drops every VBO. */
    fun markAllChunksDirty() {
        nativeMarkAllChunksDirty()
    }

    /**
     * Rebuilds every chunk the engine flagged dirty and hands back the resulting
     * buffers. Chunks that became empty are reported with zero counts so the
     * viewport can release their VBOs.
     */
    fun meshDirtyChunks(): List<ChunkMeshData> {
        val summary = nativeMeshDirtyChunks()
        val chunks = ArrayList<ChunkMeshData>(summary.size / CHUNK_SUMMARY_STRIDE)
        var index = 0
        while (index + CHUNK_SUMMARY_STRIDE <= summary.size) {
            val cx = summary[index]
            val cy = summary[index + 1]
            val cz = summary[index + 2]
            val opaqueVertexCount = summary[index + 3]
            val opaqueIndexCount = summary[index + 4]
            val translucentVertexCount = summary[index + 5]
            val translucentIndexCount = summary[index + 6]
            chunks.add(
                ChunkMeshData(
                    cx = cx,
                    cy = cy,
                    cz = cz,
                    opaqueVertices = if (opaqueVertexCount > 0) {
                        nativeGetChunkVertices(cx, cy, cz, false)
                    } else FloatArray(0),
                    opaqueIndices = if (opaqueIndexCount > 0) {
                        nativeGetChunkIndices(cx, cy, cz, false)
                    } else IntArray(0),
                    translucentVertices = if (translucentVertexCount > 0) {
                        nativeGetChunkVertices(cx, cy, cz, true)
                    } else FloatArray(0),
                    translucentIndices = if (translucentIndexCount > 0) {
                        nativeGetChunkIndices(cx, cy, cz, true)
                    } else IntArray(0)
                )
            )
            index += CHUNK_SUMMARY_STRIDE
        }
        return chunks
    }

    fun raycast(
        ray: VoxelRay,
        maxDistance: Float = 512f,
        ySliceEnabled: Boolean = true,
        ySliceLevel: Int = 0
    ): VoxelRaycastHit = raycast(
        ray.origin.x, ray.origin.y, ray.origin.z,
        ray.direction.x, ray.direction.y, ray.direction.z,
        maxDistance, ySliceEnabled, ySliceLevel
    )

    fun raycast(
        originX: Float,
        originY: Float,
        originZ: Float,
        dirX: Float,
        dirY: Float,
        dirZ: Float,
        maxDistance: Float = 512f,
        ySliceEnabled: Boolean = true,
        ySliceLevel: Int = 0
    ): VoxelRaycastHit {
        val raw = nativeRaycast(
            originX, originY, originZ, dirX, dirY, dirZ, maxDistance, ySliceEnabled, ySliceLevel
        )
        if (raw.size < 11) return VoxelRaycastHit(false, false, -1, -1, -1, 0, 0, 0, 0, 0, 0)
        return VoxelRaycastHit(
            hit = raw[0] != 0,
            isGroundPlane = raw[1] != 0,
            voxelX = raw[2],
            voxelY = raw[3],
            voxelZ = raw[4],
            normalX = raw[5],
            normalY = raw[6],
            normalZ = raw[7],
            placeX = raw[8],
            placeY = raw[9],
            placeZ = raw[10]
        )
    }

    fun attach(
        x: Int,
        y: Int,
        z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int = 1,
        brushSphere: Boolean = false
    ): Int {
        val changed = nativeAttach(
            x, y, z, slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel,
            brushSize, brushSphere
        )
        if (changed > 0) syncRevision()
        return changed
    }

    fun carve(
        x: Int,
        y: Int,
        z: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int = 1,
        brushSphere: Boolean = false
    ): Int {
        val changed = nativeCarve(
            x, y, z, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel,
            brushSize, brushSphere
        )
        if (changed > 0) syncRevision()
        return changed
    }

    fun paint(
        x: Int,
        y: Int,
        z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int = 1,
        brushSphere: Boolean = false
    ): Int {
        val changed = nativePaint(
            x, y, z, slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel,
            brushSize, brushSphere
        )
        if (changed > 0) syncRevision()
        return changed
    }

    /**
     * Inclusive two-corner box. `hollow` keeps only the six boundary walls.
     * The whole box is one Undo step.
     */
    fun box(
        x0: Int, y0: Int, z0: Int,
        x1: Int, y1: Int, z1: Int,
        slot: Int,
        hollow: Boolean,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int {
        val changed = nativeBox(
            x0, y0, z0, x1, y1, z1, slot, hollow,
            symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel
        )
        if (changed > 0) syncRevision()
        return changed
    }

    fun line(
        x0: Int, y0: Int, z0: Int,
        x1: Int, y1: Int, z1: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int {
        val changed = nativeLine(
            x0, y0, z0, x1, y1, z1, slot,
            symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel
        )
        if (changed > 0) syncRevision()
        return changed
    }

    /** Extrudes the coplanar matching region one layer along the hit face normal. */
    fun extrudeFace(
        x: Int, y: Int, z: Int,
        normalX: Int, normalY: Int, normalZ: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int {
        val changed = nativeExtrudeFace(
            x, y, z, normalX, normalY, normalZ, slot,
            symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel
        )
        if (changed > 0) syncRevision()
        return changed
    }

    /** 3D 6-connected region replace of the seed's palette slot. */
    fun floodFill(
        x: Int, y: Int, z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int {
        val changed = nativeFloodFill(
            x, y, z, slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel
        )
        if (changed > 0) syncRevision()
        return changed
    }

    /**
     * Stamps a 2D sprite into the volume. [rgbaFrames] is `frameCount` frames of
     * `srcWidth * srcHeight` RGBA values in the sprite engine's 0xAABBGGRR
     * packing, the same one the palette uses.
     */
    fun extrude2D(
        rgbaFrames: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        frameCount: Int,
        axisNativeId: Int,
        modeNativeId: Int,
        depth: Int,
        sliceThickness: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int {
        val changed = nativeExtrude2D(
            rgbaFrames, srcWidth, srcHeight, frameCount, axisNativeId, modeNativeId,
            depth, sliceThickness, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel
        )
        // The import can take palette entries even when no cell changed, so the
        // LUT is re-synced unconditionally.
        syncRevision()
        return changed
    }

    /**
     * Maps RGBA values to palette slots, writing entries for colours the palette
     * cannot already represent. Returns the slot per input colour, 0 for
     * transparent values.
     */
    fun quantizeColors(colors: IntArray): IntArray {
        val slots = nativeQuantizeColors(colors)
        syncRevision()
        return slots
    }

    fun eyedropper(x: Int, y: Int, z: Int): Int = nativeEyedropper(x, y, z)

    fun undo(): Boolean {
        val ok = nativeUndo()
        if (ok) syncRevision()
        return ok
    }

    fun redo(): Boolean {
        val ok = nativeRedo()
        if (ok) syncRevision()
        return ok
    }

    fun canUndo(): Boolean = nativeCanUndo()

    fun canRedo(): Boolean = nativeCanRedo()

    fun undoBytes(): Long = nativeGetUndoBytes()

    private external fun nativeGetRevision(): Long
    private external fun nativeGetVolumeInfo(): IntArray
    private external fun nativeNewVolume(width: Int, height: Int, depth: Int): Boolean
    private external fun nativeClearVolume(): Boolean
    private external fun nativeGetVoxel(x: Int, y: Int, z: Int): Int
    private external fun nativeGetActiveSlot(): Int
    private external fun nativeSetActiveSlot(slot: Int)
    private external fun nativeGetPaletteColors(): IntArray
    private external fun nativeGetMaterialTypes(): IntArray
    private external fun nativeGetMaterialParams(slot: Int): FloatArray
    private external fun nativeSetMaterial(
        slot: Int,
        argb: Int,
        type: Int,
        roughness: Float,
        metallic: Float,
        emission: Float,
        opacity: Float,
        ior: Float
    ): Boolean
    private external fun nativeGetPaletteLut(): ByteArray
    private external fun nativeMarkAllChunksDirty()
    private external fun nativeMeshDirtyChunks(): IntArray
    private external fun nativeGetChunkVertices(cx: Int, cy: Int, cz: Int, translucent: Boolean): FloatArray
    private external fun nativeGetChunkIndices(cx: Int, cy: Int, cz: Int, translucent: Boolean): IntArray
    private external fun nativeRaycast(
        originX: Float,
        originY: Float,
        originZ: Float,
        dirX: Float,
        dirY: Float,
        dirZ: Float,
        maxDistance: Float,
        ySliceEnabled: Boolean,
        ySliceLevel: Int
    ): IntArray
    private external fun nativeAttach(
        x: Int,
        y: Int,
        z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int,
        brushSphere: Boolean
    ): Int
    private external fun nativeCarve(
        x: Int,
        y: Int,
        z: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int,
        brushSphere: Boolean
    ): Int
    private external fun nativePaint(
        x: Int,
        y: Int,
        z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int,
        brushSize: Int,
        brushSphere: Boolean
    ): Int
    private external fun nativeBox(
        x0: Int,
        y0: Int,
        z0: Int,
        x1: Int,
        y1: Int,
        z1: Int,
        slot: Int,
        hollow: Boolean,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int
    private external fun nativeLine(
        x0: Int,
        y0: Int,
        z0: Int,
        x1: Int,
        y1: Int,
        z1: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int
    private external fun nativeExtrudeFace(
        x: Int,
        y: Int,
        z: Int,
        normalX: Int,
        normalY: Int,
        normalZ: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int
    private external fun nativeFloodFill(
        x: Int,
        y: Int,
        z: Int,
        slot: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int
    private external fun nativeExtrude2D(
        rgbaFrames: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        frameCount: Int,
        axis: Int,
        mode: Int,
        depth: Int,
        sliceThickness: Int,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean,
        ySliceLock: Boolean,
        ySliceLevel: Int
    ): Int
    private external fun nativeQuantizeColors(colors: IntArray): IntArray
    private external fun nativeEyedropper(x: Int, y: Int, z: Int): Int
    private external fun nativeUndo(): Boolean
    private external fun nativeRedo(): Boolean
    private external fun nativeCanUndo(): Boolean
    private external fun nativeCanRedo(): Boolean
    private external fun nativeGetUndoBytes(): Long
}
