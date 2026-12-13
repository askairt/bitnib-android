package com.bitnib.studio.voxel

/** Chunk and selection helpers shared by the viewport, the HUD and the edit path. */
object VoxelMath {
    const val CHUNK_SIZE = 16
    const val MAX_VOLUME_DIM = 128
    const val DEFAULT_VOLUME_DIM = 32

    fun chunkIndex(value: Int): Int = Math.floorDiv(value, CHUNK_SIZE)

    fun chunkLocal(value: Int): Int = Math.floorMod(value, CHUNK_SIZE)

    fun chunkCountFor(dimension: Int): Int = (dimension + CHUNK_SIZE - 1) / CHUNK_SIZE

    fun isInside(cell: VoxelCell, info: VoxelInfo): Boolean =
        cell.x in 0 until info.width && cell.y in 0 until info.height && cell.z in 0 until info.depth

    /** Mirrored cells for the enabled axes, de-duplicated when a mirror is the source. */
    fun symmetryTargets(
        cell: VoxelCell,
        info: VoxelInfo,
        symmetryX: Boolean,
        symmetryY: Boolean,
        symmetryZ: Boolean
    ): List<VoxelCell> {
        val xs = if (symmetryX) listOf(cell.x, info.width - 1 - cell.x) else listOf(cell.x)
        val ys = if (symmetryY) listOf(cell.y, info.height - 1 - cell.y) else listOf(cell.y)
        val zs = if (symmetryZ) listOf(cell.z, info.depth - 1 - cell.z) else listOf(cell.z)
        val out = ArrayList<VoxelCell>(8)
        for (z in zs) {
            for (y in ys) {
                for (x in xs) {
                    val candidate = VoxelCell(x, y, z)
                    if (candidate !in out) out.add(candidate)
                }
            }
        }
        return out
    }

    /** Pins the reticle to the plane it was locked on, so sculpting stays on-axis. */
    fun applyAxisLock(hit: VoxelRaycastHit, axis: AxisLock, anchor: VoxelCell?): VoxelRaycastHit {
        if (axis == AxisLock.NONE || anchor == null) return hit
        return when (axis) {
            AxisLock.X -> hit.copy(
                voxelX = anchor.x, placeX = anchor.x, normalX = 0, isGroundPlane = false
            )
            AxisLock.Y -> hit.copy(
                voxelY = anchor.y, placeY = anchor.y, normalY = 0, isGroundPlane = false
            )
            AxisLock.Z -> hit.copy(
                voxelZ = anchor.z, placeZ = anchor.z, normalZ = 0, isGroundPlane = false
            )
            AxisLock.NONE -> hit
        }
    }

    /** Cell an attach lands in, or null when the ray produced nothing usable. */
    fun attachTarget(hit: VoxelRaycastHit?, info: VoxelInfo): VoxelCell? {
        if (hit == null || !hit.hit) return null
        val cell = VoxelCell(hit.placeX, hit.placeY, hit.placeZ)
        return if (isInside(cell, info)) cell else null
    }

    /** Cell carve and paint act on: the voxel already under the cursor. */
    fun surfaceTarget(hit: VoxelRaycastHit?, info: VoxelInfo): VoxelCell? {
        if (hit == null || !hit.hit) return null
        val cell = VoxelCell(hit.voxelX, hit.voxelY, hit.voxelZ)
        return if (isInside(cell, info)) cell else null
    }

    fun snapIntoBounds(cell: VoxelCell, info: VoxelInfo): VoxelCell = VoxelCell(
        cell.x.coerceIn(0, (info.width - 1).coerceAtLeast(0)),
        cell.y.coerceIn(0, (info.height - 1).coerceAtLeast(0)),
        cell.z.coerceIn(0, (info.depth - 1).coerceAtLeast(0))
    )

    /**
     * Ground-plane and Y-Slice fallback hits are the only target an empty volume
     * offers (right after `Clear`), and the Iso framing puts the screen centre a
     * fraction of a voxel outside the footprint. The engine snaps those hits, and
     * this is the matching guard on the Kotlin side: a plane hit always resolves
     * to a cell the next attach can actually use, so sculpting resumes on the very
     * first tap instead of silently doing nothing.
     */
    fun snapPlaneHit(hit: VoxelRaycastHit, info: VoxelInfo): VoxelRaycastHit {
        if (!hit.hit || !hit.isGroundPlane) return hit
        val cell = snapIntoBounds(VoxelCell(hit.placeX, hit.placeY, hit.placeZ), info)
        if (cell.x == hit.placeX && cell.y == hit.placeY && cell.z == hit.placeZ) return hit
        return hit.copy(
            voxelX = cell.x,
            voxelY = cell.y,
            voxelZ = cell.z,
            placeX = cell.x,
            placeY = cell.y,
            placeZ = cell.z
        )
    }

    fun formatCoordinates(hit: VoxelRaycastHit?): String {
        if (hit == null || !hit.hit) return "- - -"
        val cell = if (hit.isGroundPlane) {
            VoxelCell(hit.placeX, hit.placeY, hit.placeZ)
        } else {
            VoxelCell(hit.voxelX, hit.voxelY, hit.voxelZ)
        }
        return "${cell.x}, ${cell.y}, ${cell.z}"
    }
}
