package com.bitnib.studio.voxel.engine

import com.bitnib.studio.storage.GifEncoder
import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.VoxelRaycastHit
import com.bitnib.studio.voxel.VoxelRay
import com.bitnib.studio.voxel.io.VoxelMeshDataSource
import com.bitnib.studio.voxel.io.VoxelMeshExporter
import com.bitnib.studio.voxel.render.ShaderModConfig
import com.bitnib.studio.voxel.render.ShaderModMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Kotlin face of the C++20 voxel engine. Mirrors [com.bitnib.studio.engine.NativeEngine]:
 * one singleton, one `revision` flow, and every mutating call refreshes it so the
 * viewport can diff meshes and the HUD without polling individual getters.
 *
 * Also the shipping [VoxelCommandTarget] and [VoxelMeshDataSource], so the MCP
 * bridge and the .glb/.obj exporters talk to one native volume.
 */
object VoxelNativeEngine : VoxelCommandTarget, VoxelMeshDataSource {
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

    /** Offscreen GL renders are async; callers wait no longer than this. */
    private const val RENDER_TIMEOUT_SECONDS = 20L
    private const val TURNTABLE_TIMEOUT_SECONDS = 120L

    private val _revision = MutableStateFlow(1L)
    override val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun syncRevision() {
        _revision.value = nativeGetRevision()
    }

    override fun volumeInfo(): VoxelInfo {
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

    override fun infoJson(): String {
        val info = volumeInfo()
        val used = usedSlots()
        val shader = VoxelLiveSession.shaderConfig
        val slots = JSONArray()
        used.forEach { slots.put(it) }
        return JSONObject()
            .put("width", info.width)
            .put("height", info.height)
            .put("depth", info.depth)
            .put("chunksX", info.chunksX)
            .put("chunksY", info.chunksY)
            .put("chunksZ", info.chunksZ)
            .put("chunkCount", info.chunkCount)
            .put("filledVoxels", info.filledVoxels)
            .put("allocatedChunks", info.allocatedChunks)
            .put("revision", revision.value)
            .put("shaderPreset", shader.preset.wireName)
            .put("shadows", shader.shadows.name.lowercase())
            .put("projection", if (shader.orthographic) "ortho" else "persp")
            .put("usedSlotCount", used.size)
            .put("usedSlots", slots)
            .toString()
    }

    /** Resets to [width] x [height] x [depth] and reseeds the starter mascot. */
    fun newVolume(width: Int, height: Int, depth: Int): Boolean {
        val ok = nativeNewVolume(width, height, depth)
        if (ok) syncRevision()
        return ok
    }

    /**
     * MCP `voxel_new`. `preset` is `"empty"` (cleared volume) or `"mascot"`
     * (the seeded starter object), so a fresh tool call always has a defined scene.
     */
    override fun createVolume(width: Int, height: Int, depth: Int, preset: String): Boolean {
        val ok = nativeNewVolume(width, height, depth)
        if (!ok) return false
        if (preset.equals("empty", ignoreCase = true)) nativeClearVolume()
        syncRevision()
        return true
    }

    fun clearVolume(): Boolean {
        val ok = nativeClearVolume()
        if (ok) syncRevision()
        return ok
    }

    override fun getVoxel(x: Int, y: Int, z: Int): Int = nativeGetVoxel(x, y, z)

    fun activeSlot(): Int = nativeGetActiveSlot()

    fun setActiveSlot(slot: Int) {
        nativeSetActiveSlot(slot)
    }

    fun paletteColors(): IntArray = nativeGetPaletteColors()

    fun materialTypes(): IntArray = nativeGetMaterialTypes()

    override fun material(slot: Int): VoxelMaterial {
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

    fun setMaterial(material: VoxelMaterial): Boolean = setMaterial(material.slot, material)

    override fun setMaterial(slot: Int, material: VoxelMaterial): Boolean {
        val ok = nativeSetMaterial(
            slot,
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
    fun meshDirtyChunks(): List<ChunkMeshData> = decodeChunkSummary(nativeMeshDirtyChunks())

    /**
     * Rebuilds every chunk (greedy mesher + AO) and returns the full volume
     * geometry. Used by the `.glb`/`.obj` exporters, which need the whole model
     * rather than the incremental dirty set the viewport consumes.
     */
    override fun chunkMeshes(): List<ChunkMeshData> =
        decodeChunkSummary(nativeBuildAllChunkMeshes())

    private fun decodeChunkSummary(summary: IntArray): List<ChunkMeshData> {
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

    /**
     * Palette slots that hold at least one voxel, ascending. The MCP info payload
     * and the mesh exporters both need this without scanning 255 x volume cells.
     */
    override fun usedSlots(): IntArray = nativeUsedSlots()

    // ---- Batch edits (one Undo step each) ----------------------------------

    override fun setCells(cells: List<VoxelCellEdit>): Int {
        if (cells.isEmpty()) return 0
        val xs = IntArray(cells.size)
        val ys = IntArray(cells.size)
        val zs = IntArray(cells.size)
        val slots = IntArray(cells.size)
        cells.forEachIndexed { i, cell ->
            xs[i] = cell.x
            ys[i] = cell.y
            zs[i] = cell.z
            slots[i] = cell.slot
        }
        val changed = nativeSetVoxels(xs, ys, zs, slots)
        if (changed > 0) syncRevision()
        return changed
    }

    override fun carveCells(cells: List<VoxelCellEdit>): Int {
        if (cells.isEmpty()) return 0
        val xs = IntArray(cells.size)
        val ys = IntArray(cells.size)
        val zs = IntArray(cells.size)
        cells.forEachIndexed { i, cell ->
            xs[i] = cell.x
            ys[i] = cell.y
            zs[i] = cell.z
        }
        val changed = nativeCarveVoxels(xs, ys, zs)
        if (changed > 0) syncRevision()
        return changed
    }

    override fun boxRegion(
        x0: Int, y0: Int, z0: Int,
        x1: Int, y1: Int, z1: Int,
        slot: Int,
        filled: Boolean
    ): Int = box(
        x0, y0, z0, x1, y1, z1, slot, hollow = !filled,
        symmetryX = false, symmetryY = false, symmetryZ = false,
        ySliceLock = false, ySliceLevel = 0
    )

    override fun lineRun(
        x0: Int, y0: Int, z0: Int,
        x1: Int, y1: Int, z1: Int,
        slot: Int
    ): Int = line(
        x0, y0, z0, x1, y1, z1, slot,
        symmetryX = false, symmetryY = false, symmetryZ = false,
        ySliceLock = false, ySliceLevel = 0
    )

    override fun floodFillRegion(x: Int, y: Int, z: Int, slot: Int): Int = floodFill(
        x, y, z, slot,
        symmetryX = false, symmetryY = false, symmetryZ = false,
        ySliceLock = false, ySliceLevel = 0
    )

    // ---- Shader parity -----------------------------------------------------

    override fun shaderConfig(): ShaderModConfig = VoxelLiveSession.shaderConfig

    override fun applyShader(config: ShaderModConfig): ShaderModConfig {
        VoxelLiveSession.shaderConfig = config
        // The viewport owns the live config; without one the value is still kept
        // so the next 3D session opens with the MCP-selected look.
        VoxelLiveSession.shaderApplier?.invoke(config)
        return config
    }

    // ---- 2D -> 3D bridge for MCP -------------------------------------------

    override fun extrude2D(
        frames: List<IntArray>,
        srcWidth: Int,
        srcHeight: Int,
        layerStack: Boolean,
        depth: Int,
        upright: Boolean
    ): Int {
        if (frames.isEmpty() || srcWidth <= 0 || srcHeight <= 0) return 0
        val framePixels = srcWidth * srcHeight
        val flat = IntArray(framePixels * frames.size)
        frames.forEachIndexed { index, pixels ->
            pixels.copyInto(flat, index * framePixels, 0, minOf(framePixels, pixels.size))
        }
        return extrude2D(
            flat,
            srcWidth,
            srcHeight,
            frames.size,
            if (upright) 2 else 1,
            if (layerStack) 1 else 0,
            depth,
            1,
            symmetryX = false, symmetryY = false, symmetryZ = false,
            ySliceLock = false, ySliceLevel = 0
        )
    }

    // ---- File codecs -------------------------------------------------------

    override fun exportVox(): ByteArray = nativeSaveVox()

    /** Replaces the document with a MagicaVoxel file; history starts clean. */
    fun loadVox(bytes: ByteArray): Boolean {
        val ok = nativeLoadVox(bytes)
        if (ok) syncRevision()
        return ok
    }

    override fun exportGlb(): VoxelGlbExport = VoxelMeshExporter.exportGlb(this)

    override fun exportObj(): VoxelObjExport = VoxelMeshExporter.exportObj(this)

    // ---- Offscreen renders driven from the MCP bridge ----------------------

    override fun renderPng(
        width: Int,
        height: Int,
        transparent: Boolean,
        yawDeg: Float,
        pitchDeg: Float
    ): IntArray? {
        val hook = VoxelLiveSession.snapshotRenderer ?: return null
        val latch = CountDownLatch(1)
        val result = AtomicReference<IntArray?>(null)
        hook.render(width, height, transparent, yawDeg, pitchDeg) { pixels ->
            result.set(pixels)
            latch.countDown()
        }
        return if (latch.await(RENDER_TIMEOUT_SECONDS, TimeUnit.SECONDS)) result.get() else null
    }

    override fun renderTurntableGif(frames: Int, fps: Int, size: Int): ByteArray? {
        val hook = VoxelLiveSession.turntableRenderer ?: return null
        val count = frames.coerceIn(2, 120)
        val collected = arrayOfNulls<IntArray>(count)
        val latch = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        hook.render(
            size,
            count,
            false,
            { index, pixels -> if (index in 0 until count) collected[index] = pixels },
            { success ->
                finished.set(success)
                latch.countDown()
            }
        )
        if (!latch.await(TURNTABLE_TIMEOUT_SECONDS, TimeUnit.SECONDS) || !finished.get()) return null
        val framesList = ArrayList<IntArray>(count)
        for (frame in collected) framesList.add(frame ?: return null)
        return runCatching {
            GifEncoder.encodeStreaming(
                width = size,
                height = size,
                frameCount = count,
                scale = 1,
                durationAt = { ShaderModMath.frameDurationMs(fps) },
                pixelsAt = { index -> framesList[index] }
            )
        }.getOrNull()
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
    private external fun nativeSaveVox(): ByteArray
    private external fun nativeLoadVox(bytes: ByteArray): Boolean
    private external fun nativeUsedSlots(): IntArray
    private external fun nativeBuildAllChunkMeshes(): IntArray
    private external fun nativeSetVoxels(
        xs: IntArray,
        ys: IntArray,
        zs: IntArray,
        slots: IntArray
    ): Int
    private external fun nativeCarveVoxels(xs: IntArray, ys: IntArray, zs: IntArray): Int
}
