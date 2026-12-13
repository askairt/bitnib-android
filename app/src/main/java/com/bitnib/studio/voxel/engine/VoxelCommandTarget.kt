package com.bitnib.studio.voxel.engine

import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.render.ShaderModConfig
import kotlinx.coroutines.flow.StateFlow

/** One voxel write for the batch MCP tools; slot 0 carves. */
data class VoxelCellEdit(val x: Int, val y: Int, val z: Int, val slot: Int = 0)

data class VoxelGlbExport(
    val bytes: ByteArray,
    val triangleCount: Int,
    val materialCount: Int,
    val vertexCount: Int
) {
    // ByteArray makes the generated equals/hashCode reference-based; the counts
    // are what callers compare, so override for readable test assertions.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoxelGlbExport) return false
        return triangleCount == other.triangleCount &&
            materialCount == other.materialCount &&
            vertexCount == other.vertexCount &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + triangleCount
        result = 31 * result + materialCount
        result = 31 * result + vertexCount
        return result
    }
}

data class VoxelObjExport(val obj: String, val mtl: String)

/**
 * Command surface the voxel MCP tools drive, mirroring [com.bitnib.studio.engine.SpriteCommandTarget]:
 * the shipping implementation is [VoxelNativeEngine], and JVM unit tests supply a fake.
 *
 * `voxel_new`, `voxel_set_voxels`, `voxel_carve`, `voxel_box`, `voxel_line`,
 * `voxel_fill` and `voxel_set_material` all funnel through here so the protocol
 * layer stays free of JNI.
 */
interface VoxelCommandTarget {
    val revision: StateFlow<Long>

    fun volumeInfo(): VoxelInfo

    /** Dimensions, non-empty voxel count, revision, shader preset and used slots. */
    fun infoJson(): String

    /** `preset` is `"empty"` or `"mascot"`. */
    fun createVolume(width: Int, height: Int, depth: Int, preset: String): Boolean

    /** Palette slots with at least one voxel, ascending. */
    fun usedSlots(): IntArray

    fun getVoxel(x: Int, y: Int, z: Int): Int

    /** Batch set as a single Undo step; slot 0 clears. Returns changed cells. */
    fun setCells(cells: List<VoxelCellEdit>): Int

    /** Batch clear as a single Undo step. */
    fun carveCells(cells: List<VoxelCellEdit>): Int

    fun boxRegion(
        x0: Int, y0: Int, z0: Int,
        x1: Int, y1: Int, z1: Int,
        slot: Int,
        filled: Boolean
    ): Int

    fun lineRun(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, slot: Int): Int

    /** 3D 6-connected region replace seeded at (x, y, z). */
    fun floodFillRegion(x: Int, y: Int, z: Int, slot: Int): Int

    fun material(slot: Int): VoxelMaterial

    fun setMaterial(slot: Int, material: VoxelMaterial): Boolean

    fun shaderConfig(): ShaderModConfig

    /** Applies [config] to the live viewport when one is attached. Returns the result. */
    fun applyShader(config: ShaderModConfig): ShaderModConfig

    fun extrude2D(
        frames: List<IntArray>,
        srcWidth: Int,
        srcHeight: Int,
        layerStack: Boolean,
        depth: Int,
        upright: Boolean
    ): Int

    fun exportVox(): ByteArray

    fun exportGlb(): VoxelGlbExport

    fun exportObj(): VoxelObjExport

    /**
     * Offscreen GL render. Returns top-down ARGB pixels, or null when no viewport
     * is attached or the render times out.
     */
    fun renderPng(width: Int, height: Int, transparent: Boolean, yawDeg: Float, pitchDeg: Float): IntArray?

    /** 360 degree turntable encoded as an animated GIF, or null without a viewport. */
    fun renderTurntableGif(frames: Int, fps: Int, size: Int): ByteArray?
}

/** Renders one offscreen frame through the live viewport. */
fun interface VoxelSnapshotRenderer {
    fun render(
        width: Int,
        height: Int,
        transparent: Boolean,
        yawDeg: Float?,
        pitchDeg: Float?,
        onPixels: (IntArray?) -> Unit
    )
}

/** Renders a turntable, one frame at a time, through the live viewport. */
fun interface VoxelTurntableRenderer {
    fun render(
        size: Int,
        frameCount: Int,
        transparent: Boolean,
        onFrame: (index: Int, pixels: IntArray) -> Unit,
        onDone: (success: Boolean) -> Unit
    )
}

/**
 * Bridge between the process-wide MCP surface and the Compose-owned viewport.
 *
 * [VoxelViewModel] owns the live [ShaderModConfig]; [VoxelWorkspace] registers the
 * offscreen render hooks while the 3D GL surface exists. The MCP bridge can then
 * set a shader preset or grab a render without holding a ViewModel reference.
 */
object VoxelLiveSession {
    @Volatile
    var shaderConfig: ShaderModConfig = ShaderModConfig()

    @Volatile
    var shaderApplier: ((ShaderModConfig) -> Unit)? = null

    @Volatile
    var snapshotRenderer: VoxelSnapshotRenderer? = null

    @Volatile
    var turntableRenderer: VoxelTurntableRenderer? = null
}
