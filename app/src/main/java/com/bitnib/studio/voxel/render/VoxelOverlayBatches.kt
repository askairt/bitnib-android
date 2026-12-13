package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.VoxelColor
import com.bitnib.studio.voxel.VoxelRaycastHit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Vertex layout the native mesher emits: 3 floats position + 1 attr word. */
internal const val VOXEL_VERTEX_STRIDE = 16

/** Overlay line layout: 3 floats position + 4 floats colour. */
internal const val VOXEL_LINE_STRIDE = 28
internal const val VOXEL_LINE_FLOATS = 7

/**
 * Reusable vertex sink for overlay geometry. Direct buffers keep the per-frame
 * cost at zero allocations.
 */
internal class LineBatch(capacityFloats: Int) {
    private val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(capacityFloats * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var count = 0

    val vertexCount: Int get() = count / VOXEL_LINE_FLOATS

    val byteCount: Int get() = count * 4

    fun reset() {
        count = 0
        buffer.limit(buffer.capacity())
    }

    fun prepare(): FloatBuffer {
        buffer.position(0)
        buffer.limit(count)
        return buffer
    }

    private fun put(value: Float) {
        if (count >= buffer.capacity()) return
        buffer.put(count++, value)
    }

    private fun add(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
        if (count + VOXEL_LINE_FLOATS > buffer.capacity()) return
        put(x)
        put(y)
        put(z)
        put(r)
        put(g)
        put(b)
        put(a)
    }

    fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, argb: Int) {
        val color = VoxelColor.argbFloats(argb)
        add(x0, y0, z0, color[0], color[1], color[2], color[3])
        add(x1, y1, z1, color[0], color[1], color[2], color[3])
    }

    fun box(minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float, argb: Int) {
        line(minX, minY, minZ, maxX, minY, minZ, argb)
        line(maxX, minY, minZ, maxX, minY, maxZ, argb)
        line(maxX, minY, maxZ, minX, minY, maxZ, argb)
        line(minX, minY, maxZ, minX, minY, minZ, argb)
        line(minX, maxY, minZ, maxX, maxY, minZ, argb)
        line(maxX, maxY, minZ, maxX, maxY, maxZ, argb)
        line(maxX, maxY, maxZ, minX, maxY, maxZ, argb)
        line(minX, maxY, maxZ, minX, maxY, minZ, argb)
        line(minX, minY, minZ, minX, maxY, minZ, argb)
        line(maxX, minY, minZ, maxX, maxY, minZ, argb)
        line(maxX, minY, maxZ, maxX, maxY, maxZ, argb)
        line(minX, minY, maxZ, minX, maxY, maxZ, argb)
    }

    /** Every `majorEvery`-th line stays at full strength; the rest fade back. */
    fun grid(step: Int, planeY: Float, width: Int, depth: Int, argb: Int, majorEvery: Int) {
        val safeStep = step.coerceAtLeast(1)
        val minorArgb = VoxelColor.withAlpha(argb, VoxelColor.alpha(argb) / 255f * 0.4f)
        var index = 0
        var x = 0
        while (x <= width) {
            val color = if (index % majorEvery == 0) argb else minorArgb
            line(x.toFloat(), planeY, 0f, x.toFloat(), planeY, depth.toFloat(), color)
            x += safeStep
            index++
        }
        index = 0
        var z = 0
        while (z <= depth) {
            val color = if (index % majorEvery == 0) argb else minorArgb
            line(0f, planeY, z.toFloat(), width.toFloat(), planeY, z.toFloat(), color)
            z += safeStep
            index++
        }
    }

    /** Outline of the exact voxel face the hit normal points through. */
    fun faceHighlight(hit: VoxelRaycastHit, argb: Int) {
        val minX = hit.voxelX.toFloat()
        val minY = hit.voxelY.toFloat()
        val minZ = hit.voxelZ.toFloat()
        val maxX = minX + 1f
        val maxY = minY + 1f
        val maxZ = minZ + 1f
        val epsilon = 0.004f
        val axis: Int
        val plane: Float
        if (hit.normalX != 0) {
            axis = 0
            plane = if (hit.normalX > 0) maxX + epsilon else minX - epsilon
        } else if (hit.normalY != 0) {
            axis = 1
            plane = if (hit.normalY > 0) maxY + epsilon else minY - epsilon
        } else {
            axis = 2
            plane = if (hit.normalZ > 0) maxZ + epsilon else minZ - epsilon
        }
        when (axis) {
            0 -> {
                line(plane, minY, minZ, plane, maxY, minZ, argb)
                line(plane, maxY, minZ, plane, maxY, maxZ, argb)
                line(plane, maxY, maxZ, plane, minY, maxZ, argb)
                line(plane, minY, maxZ, plane, minY, minZ, argb)
            }
            1 -> {
                line(minX, plane, minZ, maxX, plane, minZ, argb)
                line(maxX, plane, minZ, maxX, plane, maxZ, argb)
                line(maxX, plane, maxZ, minX, plane, maxZ, argb)
                line(minX, plane, maxZ, minX, plane, minZ, argb)
            }
            else -> {
                line(minX, minY, plane, maxX, minY, plane, argb)
                line(maxX, minY, plane, maxX, maxY, plane, argb)
                line(maxX, maxY, plane, minX, maxY, plane, argb)
                line(minX, maxY, plane, minX, minY, plane, argb)
            }
        }
    }

    fun normalIndicator(hit: VoxelRaycastHit, argb: Int) {
        val centerX = hit.voxelX + 0.5f
        val centerY = hit.voxelY + 0.5f
        val centerZ = hit.voxelZ + 0.5f
        line(
            centerX, centerY, centerZ,
            centerX + hit.normalX * 0.85f,
            centerY + hit.normalY * 0.85f,
            centerZ + hit.normalZ * 0.85f,
            argb
        )
    }

    /** Border of the symmetry mirror plane, so an active mirror is legible. */
    fun mirrorOutline(
        axis: AxisLock,
        coordinate: Float,
        width: Int,
        height: Int,
        depth: Int,
        argb: Int
    ) {
        val maxX = width.toFloat()
        val maxY = height.toFloat()
        val maxZ = depth.toFloat()
        when (axis) {
            AxisLock.X -> {
                line(coordinate, 0f, 0f, coordinate, maxY, 0f, argb)
                line(coordinate, maxY, 0f, coordinate, maxY, maxZ, argb)
                line(coordinate, maxY, maxZ, coordinate, 0f, maxZ, argb)
                line(coordinate, 0f, maxZ, coordinate, 0f, 0f, argb)
            }
            AxisLock.Y -> {
                line(0f, coordinate, 0f, maxX, coordinate, 0f, argb)
                line(maxX, coordinate, 0f, maxX, coordinate, maxZ, argb)
                line(maxX, coordinate, maxZ, 0f, coordinate, maxZ, argb)
                line(0f, coordinate, maxZ, 0f, coordinate, 0f, argb)
            }
            AxisLock.Z -> {
                line(0f, 0f, coordinate, maxX, 0f, coordinate, argb)
                line(maxX, 0f, coordinate, maxX, maxY, coordinate, argb)
                line(maxX, maxY, coordinate, 0f, maxY, coordinate, argb)
                line(0f, maxY, coordinate, 0f, 0f, coordinate, argb)
            }
            AxisLock.NONE -> Unit
        }
    }
}

/** Triangle sink for the translucent ghost voxels; 3 floats per vertex. */
internal class FaceBatch(capacityFloats: Int) {
    private val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(capacityFloats * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var count = 0

    val vertexCount: Int get() = count / 3

    val byteCount: Int get() = count * 4

    fun reset() {
        count = 0
        buffer.limit(buffer.capacity())
    }

    fun prepare(): FloatBuffer {
        buffer.position(0)
        buffer.limit(count)
        return buffer
    }

    private fun add(x: Float, y: Float, z: Float) {
        if (count + 3 > buffer.capacity()) return
        buffer.put(count++, x)
        buffer.put(count++, y)
        buffer.put(count++, z)
    }

    private fun quad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float
    ) {
        add(x0, y0, z0)
        add(x1, y1, z1)
        add(x2, y2, z2)
        add(x0, y0, z0)
        add(x2, y2, z2)
        add(x3, y3, z3)
    }

    fun cube(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float
    ) {
        quad(minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ)
        quad(maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ)
        quad(maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ)
        quad(minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ)
        quad(minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ)
        quad(minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ)
    }

    /** One translucent quad spanning the volume at a symmetry mirror plane. */
    fun mirrorPlane(
        axis: AxisLock,
        coordinate: Float,
        width: Int,
        height: Int,
        depth: Int
    ) {
        val maxX = width.toFloat()
        val maxY = height.toFloat()
        val maxZ = depth.toFloat()
        when (axis) {
            AxisLock.X -> quad(
                coordinate, 0f, 0f,
                coordinate, maxY, 0f,
                coordinate, maxY, maxZ,
                coordinate, 0f, maxZ
            )
            AxisLock.Y -> quad(
                0f, coordinate, 0f,
                maxX, coordinate, 0f,
                maxX, coordinate, maxZ,
                0f, coordinate, maxZ
            )
            AxisLock.Z -> quad(
                0f, 0f, coordinate,
                maxX, 0f, coordinate,
                maxX, maxY, coordinate,
                0f, maxY, coordinate
            )
            AxisLock.NONE -> Unit
        }
    }
}
