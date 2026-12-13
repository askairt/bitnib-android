package com.bitnib.studio.voxel

import kotlin.math.abs
import kotlin.math.max

/**
 * Inclusive axis-aligned cell box produced by the two anchored Box corners.
 */
data class VoxelBox(val min: VoxelCell, val max: VoxelCell) {
    val sizeX: Int get() = max.x - min.x + 1
    val sizeY: Int get() = max.y - min.y + 1
    val sizeZ: Int get() = max.z - min.z + 1
    val cellCount: Int get() = sizeX * sizeY * sizeZ

    /** Walls of the box: every cell touching a boundary face. */
    val shellCount: Int
        get() {
            val inner = (sizeX - 2).coerceAtLeast(0) *
                (sizeY - 2).coerceAtLeast(0) *
                (sizeZ - 2).coerceAtLeast(0)
            return cellCount - inner
        }

    fun cells(limit: Int = Int.MAX_VALUE): List<VoxelCell> {
        val out = ArrayList<VoxelCell>(minOf(cellCount, max(limit, 0)))
        for (z in min.z..max.z) {
            for (y in min.y..max.y) {
                for (x in min.x..max.x) {
                    if (out.size >= limit) return out
                    out.add(VoxelCell(x, y, z))
                }
            }
        }
        return out
    }

    fun shellCells(limit: Int = Int.MAX_VALUE): List<VoxelCell> {
        val out = ArrayList<VoxelCell>(minOf(shellCount, max(limit, 0)))
        for (z in min.z..max.z) {
            for (y in min.y..max.y) {
                for (x in min.x..max.x) {
                    val onWall = x == min.x || x == max.x ||
                        y == min.y || y == max.y ||
                        z == min.z || z == max.z
                    if (!onWall) continue
                    if (out.size >= limit) return out
                    out.add(VoxelCell(x, y, z))
                }
            }
        }
        return out
    }
}

/** One voxel a 2D sprite import would write. */
data class SpriteVoxel(val cell: VoxelCell, val color: Int, val slot: Int)

data class SpriteImportPlan(
    val voxels: List<SpriteVoxel>,
    val uniqueColors: List<Int>,
    val outOfBounds: Int
) {
    val isEmpty: Boolean get() = voxels.isEmpty()
}

/**
 * Pure shape arithmetic for the Phase 2 tools.
 *
 * The C++ engine owns the real writes, but the viewport has to draw the ghost
 * before anything is committed and the 2D→3D dialog has to preview an import
 * before it runs. Both need the same shapes, and both are worth testing without
 * a device, so the rules live here and `voxel_tools.cpp` mirrors them cell for
 * cell. Rounding and ordering are deliberately integer-only in both languages so
 * a preview can never disagree with the geometry that lands in the volume.
 */
object VoxelGeometry {
    const val MIN_BRUSH_SIZE = 1
    const val MAX_BRUSH_SIZE = 5
    const val MIN_SPRITE_DEPTH = 1
    const val MAX_SPRITE_DEPTH = 16
    const val MIN_SLICE_THICKNESS = 1
    const val MAX_SLICE_THICKNESS = 4

    /** Ghost budgets: past these the preview degrades instead of hitching the UI. */
    const val MAX_LINE_PREVIEW_CELLS = 512
    const val MAX_BOX_PREVIEW_CELLS = 1_500

    fun clampBrushSize(size: Int): Int = size.coerceIn(MIN_BRUSH_SIZE, MAX_BRUSH_SIZE)

    fun clampSpriteDepth(depth: Int): Int = depth.coerceIn(MIN_SPRITE_DEPTH, MAX_SPRITE_DEPTH)

    fun clampSliceThickness(thickness: Int): Int =
        thickness.coerceIn(MIN_SLICE_THICKNESS, MAX_SLICE_THICKNESS)

    /** Footprint offsets around the target cell, mirroring `bv::brushOffsets`. */
    fun brushOffsets(size: Int, sphere: Boolean): List<VoxelCell> {
        val clamped = clampBrushSize(size)
        val low = -(clamped / 2)
        val high = low + clamped - 1
        val radiusSq = (clamped * 0.5f) * (clamped * 0.5f)
        val out = ArrayList<VoxelCell>(clamped * clamped * clamped)
        for (y in low..high) {
            for (z in low..high) {
                for (x in low..high) {
                    if (sphere && (x * x + y * y + z * z) > radiusSq) continue
                    out.add(VoxelCell(x, y, z))
                }
            }
        }
        return out
    }

    /** Cubes the brush would touch, clipped to the volume. */
    fun brushCells(center: VoxelCell, size: Int, sphere: Boolean, info: VoxelInfo): List<VoxelCell> =
        brushOffsets(size, sphere)
            .map { VoxelCell(center.x + it.x, center.y + it.y, center.z + it.z) }
            .filter { VoxelMath.isInside(it, info) }

    fun boxBounds(a: VoxelCell, b: VoxelCell): VoxelBox = VoxelBox(
        min = VoxelCell(minOf(a.x, b.x), minOf(a.y, b.y), minOf(a.z, b.z)),
        max = VoxelCell(maxOf(a.x, b.x), maxOf(a.y, b.y), maxOf(a.z, b.z))
    )

    /** Cells a Box commit writes, clipped to [info]; hollow keeps the walls only. */
    fun boxCells(anchor: VoxelCell, target: VoxelCell, hollow: Boolean, info: VoxelInfo): List<VoxelCell> {
        val box = boxBounds(anchor, target)
        val raw = if (hollow) box.shellCells() else box.cells()
        return raw.filter { VoxelMath.isInside(it, info) }
    }

    /**
     * Integer Bresenham between two cells, driven by the longest axis. Mirrors
     * `bv::lineVoxel`, including the accumulator order, so the ghost line and the
     * committed line are the same cells.
     */
    fun lineCells(from: VoxelCell, to: VoxelCell, limit: Int = Int.MAX_VALUE): List<VoxelCell> {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dz = to.z - from.z
        val steps = max(max(abs(dx), abs(dy)), abs(dz))
        val cap = max(limit, 1)
        if (steps == 0) return listOf(from)

        val adx = abs(dx)
        val ady = abs(dy)
        val adz = abs(dz)
        val sx = dx.compareTo(0)
        val sy = dy.compareTo(0)
        val sz = dz.compareTo(0)

        val out = ArrayList<VoxelCell>(minOf(steps + 1, cap))
        var x = from.x
        var y = from.y
        var z = from.z
        var ex = 0
        var ey = 0
        var ez = 0
        for (i in 0..steps) {
            if (out.size >= cap) break
            out.add(VoxelCell(x, y, z))
            ex += adx
            ey += ady
            ez += adz
            if (ex >= steps) {
                ex -= steps
                x += sx
            }
            if (ey >= steps) {
                ey -= steps
                y += sy
            }
            if (ez >= steps) {
                ez -= steps
                z += sz
            }
        }
        return out
    }

    /**
     * Distinct opaque colours in sprite order. The import quantizes these rather
     * than every pixel, so a 32x32 sprite costs at most a few hundred palette
     * lookups instead of 1024.
     */
    fun uniqueSpriteColors(pixels: IntArray, limit: Int = 255): List<Int> {
        val seen = LinkedHashSet<Int>()
        for (pixel in pixels) {
            if ((pixel ushr 24) and 0xFF == 0) continue
            seen.add(pixel)
            if (seen.size >= limit) break
        }
        return seen.toList()
    }

    /**
     * Voxel placement for a sprite import. Mirrors `bv::extrudeSprite2D`: axis Z
     * stands the art upright on `y = 0` and grows it backwards in Z, axis Y lays
     * it flat and grows it upwards in Y. Both centre the art on the volume
     * footprint, and the sprite's top row always ends up on top.
     */
    fun planSpriteImport(
        frames: List<IntArray>,
        srcWidth: Int,
        srcHeight: Int,
        info: VoxelInfo,
        axis: SpriteExtrudeAxis,
        mode: SpriteExtrudeMode,
        depth: Int,
        sliceThickness: Int,
        slots: Map<Int, Int> = emptyMap()
    ): SpriteImportPlan {
        if (srcWidth <= 0 || srcHeight <= 0 || frames.isEmpty()) {
            return SpriteImportPlan(emptyList(), emptyList(), 0)
        }
        val stacked = mode == SpriteExtrudeMode.LAYER_STACK
        val runLength = clampSpriteDepth(depth)
        val thickness = clampSliceThickness(sliceThickness)
        val slices = if (stacked) frames.size else runLength
        val step = if (stacked) thickness else 1
        val upright = axis == SpriteExtrudeAxis.UPRIGHT_Z

        val offsetX = max(0, (info.width - srcWidth) / 2)
        val offsetVertical = max(0, (info.depth - srcHeight) / 2)

        val voxels = ArrayList<SpriteVoxel>()
        val colors = LinkedHashSet<Int>()
        var outOfBounds = 0
        for (slice in 0 until slices) {
            val frame = if (stacked) slice else 0
            val pixels = frames.getOrNull(frame) ?: continue
            if (pixels.size < srcWidth * srcHeight) continue
            for (sy in 0 until srcHeight) {
                for (sx in 0 until srcWidth) {
                    val rgba = pixels[sy * srcWidth + sx]
                    if ((rgba ushr 24) and 0xFF == 0) continue
                    val cell = if (upright) {
                        VoxelCell(offsetX + sx, srcHeight - 1 - sy, offsetVertical + slice * step)
                    } else {
                        VoxelCell(offsetX + sx, slice * step, offsetVertical + sy)
                    }
                    if (!VoxelMath.isInside(cell, info)) {
                        outOfBounds++
                        continue
                    }
                    colors.add(rgba)
                    voxels.add(SpriteVoxel(cell, rgba, slots[rgba] ?: 0))
                }
            }
        }
        return SpriteImportPlan(voxels, colors.toList(), outOfBounds)
    }
}
