package com.bitnib.studio.voxel

/** Material families the C++ palette understands; [nativeId] must match `bv::MaterialType`. */
enum class VoxelMaterialType(val nativeId: Int, val badge: String) {
    MATTE(0, "M"),
    METAL(1, "Mt"),
    GLASS(2, "G"),
    WATER(3, "W"),
    EMISSIVE(4, "\u2726");

    val isTranslucent: Boolean get() = this == GLASS || this == WATER

    companion object {
        fun fromNativeId(id: Int): VoxelMaterialType = entries.firstOrNull { it.nativeId == id } ?: MATTE
    }
}

enum class VoxelToolKind(val nativeId: Int, val label: String, val shortcut: String) {
    ATTACH(0, "Attach", "A"),
    CARVE(1, "Carve", "C"),
    PAINT(2, "Paint", "P"),
    EYEDROPPER(3, "Pick", "I"),
    BOX(4, "Box", "B"),
    LINE(5, "Line", "L"),
    EXTRUDE_FACE(6, "Extrd", "E"),
    FLOOD_FILL(7, "Fill", "F");

    /** Tools that commit on the second anchored tap instead of on a single tap. */
    val isAnchored: Boolean get() = this == BOX || this == LINE

    /** Freehand tools the brush radius applies to. */
    val usesBrush: Boolean get() = this == ATTACH || this == CARVE || this == PAINT

    companion object {
        fun fromNativeId(id: Int): VoxelToolKind = entries.firstOrNull { it.nativeId == id } ?: ATTACH

        /** Tools offered on the thumb grid, in HUD order. */
        val hudOrder: List<VoxelToolKind> = entries
    }
}

enum class BrushShape(val label: String) {
    CUBE("Cube"),
    SPHERE("Sphere")
}

/** Axis a 2D sprite is extruded along. */
enum class SpriteExtrudeAxis(val label: String, val nativeId: Int) {
    /** Standing upright on `y = 0`, extruded along Z. */
    UPRIGHT_Z("Upright Z", 2),

    /** Flat relief on `y = 0`, extruded along Y. */
    FLAT_Y("Flat Y", 1)
}

enum class SpriteExtrudeMode(val label: String) {
    /** One depth pass of the active frame's composite. */
    EXTRUDE("Extrude"),

    /** Every visible frame becomes its own slice. */
    LAYER_STACK("Layer Stack")
}

enum class CameraPreset(val label: String) {
    ISO("Iso"),
    FRONT("Front"),
    BACK("Back"),
    LEFT("Left"),
    RIGHT("Right"),
    TOP("Top"),
    BOTTOM("Btm"),
    FIT("Fit");
}

/**
 * Smart Cursor keeps one finger gliding the 3D reticle across the viewport; Orbit
 * hands the same drag to the camera and applies tools on tap instead; Pan makes
 * one-finger drags translate the camera so panning never needs a chord.
 *
 * [hint] is the one-line gesture legend the HUD and the shader sheet show, so
 * the two never drift apart.
 */
enum class VoxelCursorMode(val label: String, val hint: String) {
    SMART_CURSOR("Smart", "1F glide \u00B7 2F orbit \u00B7 3F pan"),
    ORBIT("Orbit", "1F orbit \u00B7 2F pan + pinch"),
    PAN("Pan", "1F pan \u00B7 2F orbit + pinch");

    /** Direct modes place on a one-finger tap instead of gliding a reticle. */
    val isDirect: Boolean get() = this != SMART_CURSOR

    /** Smart -> Orbit -> Pan -> Smart, for the quick cycle chip. */
    fun next(): VoxelCursorMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromName(name: String?): VoxelCursorMode =
            entries.firstOrNull { it.name == name } ?: SMART_CURSOR
    }
}

/** Constrains reticle motion to a world axis anchored where the lock was engaged. */
enum class AxisLock { NONE, X, Y, Z }

data class VoxelCell(val x: Int, val y: Int, val z: Int)

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float) = Vec3(x * scale, y * scale, z * scale)

    fun length(): Float = kotlin.math.sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val len = length()
        return if (len < 1e-6f) Vec3(0f, 0f, 0f) else times(1f / len)
    }

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3) = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )
}

data class VoxelRay(val origin: Vec3, val direction: Vec3)

data class VoxelInfo(
    val width: Int = 32,
    val height: Int = 32,
    val depth: Int = 32,
    val chunksX: Int = 2,
    val chunksY: Int = 2,
    val chunksZ: Int = 2,
    val chunkCount: Int = 8,
    val filledVoxels: Int = 0,
    val allocatedChunks: Int = 0
)

data class VoxelRaycastHit(
    val hit: Boolean,
    val isGroundPlane: Boolean,
    val voxelX: Int,
    val voxelY: Int,
    val voxelZ: Int,
    val normalX: Int,
    val normalY: Int,
    val normalZ: Int,
    val placeX: Int,
    val placeY: Int,
    val placeZ: Int
)

data class VoxelMaterial(
    val slot: Int,
    val colorArgb: Int,
    val type: VoxelMaterialType,
    val roughness: Float,
    val metallic: Float,
    val emission: Float,
    val opacity: Float,
    val ior: Float
)

/**
 * One chunk's geometry in the packed 4-float vertex format the native mesher emits:
 * `x, y, z, attrBits` where attrBits is the raw int reinterpreted as a float.
 */
class ChunkMeshData(
    val cx: Int,
    val cy: Int,
    val cz: Int,
    val opaqueVertices: FloatArray,
    val opaqueIndices: IntArray,
    val translucentVertices: FloatArray,
    val translucentIndices: IntArray
) {
    val hasOpaque: Boolean get() = opaqueIndices.isNotEmpty()
    val hasTranslucent: Boolean get() = translucentIndices.isNotEmpty()
    val isEmpty: Boolean get() = !hasOpaque && !hasTranslucent
}
