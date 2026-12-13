package com.bitnib.studio.voxel.io

import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.engine.VoxelGlbExport
import com.bitnib.studio.voxel.engine.VoxelObjExport
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Geometry and palette view the mesh exporters read. [com.bitnib.studio.voxel.engine.VoxelNativeEngine]
 * implements it over the native chunk meshes; JVM tests supply synthetic quads.
 */
interface VoxelMeshDataSource {
    fun volumeInfo(): VoxelInfo
    fun usedSlots(): IntArray
    fun material(slot: Int): VoxelMaterial
    fun chunkMeshes(): List<ChunkMeshData>
}

/**
 * Turns the greedy-meshed voxel volume into interchange formats.
 *
 * Positions are centred on X/Z and rest on `y = 0`, at [METERS_PER_VOXEL] metres
 * per voxel, so every engine (Blender, Godot, Unity, Three.js) imports the model
 * at a sane real-world scale without a manual unit fix-up. Geometry is grouped by
 * palette slot, so one material drives one primitive / OBJ group.
 */
object VoxelMeshExporter {

    /** 0.1 m per voxel: a 32-voxel mascot is a 3.2 m tall model. */
    const val METERS_PER_VOXEL = 0.1f

    private const val GLB_MAGIC = 0x46546C67
    private const val GLB_VERSION = 2
    private const val CHUNK_JSON = 0x4E4F534A
    private const val CHUNK_BIN = 0x004E4942

    private const val COMPONENT_FLOAT = 5126
    private const val COMPONENT_USHORT = 5123
    private const val COMPONENT_UINT = 5125
    private const val TARGET_ARRAY_BUFFER = 34962
    private const val TARGET_ELEMENT_ARRAY_BUFFER = 34963
    private const val PRIMITIVE_TRIANGLES = 4

    /** Face index -> outward normal, mirrored from `bv::kVoxelFaceNormals`. */
    private val FACE_NORMALS = arrayOf(
        floatArrayOf(1f, 0f, 0f),
        floatArrayOf(-1f, 0f, 0f),
        floatArrayOf(0f, 1f, 0f),
        floatArrayOf(0f, -1f, 0f),
        floatArrayOf(0f, 0f, 1f),
        floatArrayOf(0f, 0f, -1f)
    )

    /** Per-slot triangle soup in export space. */
    class SlotGeometry(
        val slot: Int,
        val positions: FloatArray,
        val normals: FloatArray,
        val indices: IntArray
    ) {
        val vertexCount: Int get() = positions.size / 3
        val triangleCount: Int get() = indices.size / 3
    }

    // ---- Geometry ----------------------------------------------------------

    fun buildSlotGeometry(source: VoxelMeshDataSource): List<SlotGeometry> {
        val info = source.volumeInfo()
        val builders = LinkedHashMap<Int, Builder>()
        for (chunk in source.chunkMeshes()) {
            appendPass(chunk.opaqueVertices, chunk.opaqueIndices, info, builders)
            appendPass(chunk.translucentVertices, chunk.translucentIndices, info, builders)
        }
        return builders.map { (slot, builder) ->
            SlotGeometry(
                slot = slot,
                positions = builder.positions.toArray(),
                normals = builder.normals.toArray(),
                indices = builder.indices.toArray()
            )
        }
    }

    private fun appendPass(
        vertices: FloatArray,
        indices: IntArray,
        info: VoxelInfo,
        builders: MutableMap<Int, Builder>
    ) {
        val vertexCount = vertices.size / 4
        if (vertexCount == 0 || indices.size < 3) return
        val remap = IntArray(vertexCount) { -1 }
        var i = 0
        while (i + 2 < indices.size) {
            val a = indices[i]
            val b = indices[i + 1]
            val c = indices[i + 2]
            i += 3
            if (a < 0 || b < 0 || c < 0 || a >= vertexCount || b >= vertexCount || c >= vertexCount) {
                continue
            }
            val slot = vertices[a * 4 + 3].toRawBits() and 0xFF
            if (slot == 0) continue
            val builder = builders.getOrPut(slot) { Builder() }
            builder.indices.add(indexOf(builder, remap, vertices, a, info))
            builder.indices.add(indexOf(builder, remap, vertices, b, info))
            builder.indices.add(indexOf(builder, remap, vertices, c, info))
        }
    }

    private fun indexOf(
        builder: Builder,
        remap: IntArray,
        vertices: FloatArray,
        vertexIndex: Int,
        info: VoxelInfo
    ): Int {
        val cached = remap[vertexIndex]
        if (cached >= 0) return cached
        val base = vertexIndex * 4
        val attr = vertices[base + 3].toRawBits()
        val face = (attr shr 10) and 0x7
        val normal = FACE_NORMALS[face]
        builder.positions.add((vertices[base] - info.width * 0.5f) * METERS_PER_VOXEL)
        builder.positions.add(vertices[base + 1] * METERS_PER_VOXEL)
        builder.positions.add((vertices[base + 2] - info.depth * 0.5f) * METERS_PER_VOXEL)
        builder.normals.add(normal[0])
        builder.normals.add(normal[1])
        builder.normals.add(normal[2])
        // The vertex is registered before its first index is appended, so the
        // caller appends this value straight after.
        val assigned = builder.vertexCount - 1
        remap[vertexIndex] = assigned
        return assigned
    }

    // ---- glTF 2.0 binary ---------------------------------------------------

    fun exportGlb(source: VoxelMeshDataSource): VoxelGlbExport {
        val geometry = buildSlotGeometry(source)
        val bin = ByteArrayOutputStream()
        val bufferViews = JSONArray()
        val accessors = JSONArray()
        val materials = JSONArray()
        val primitives = JSONArray()
        var triangleCount = 0
        var vertexCount = 0

        for (geom in geometry) {
            val material = source.material(geom.slot)
            val materialIndex = materials.length()
            materials.put(buildMaterial(material))

            val positionView = appendBufferView(bin, bufferViews, floatBytes(geom.positions), TARGET_ARRAY_BUFFER)
            val positionBounds = bounds(geom.positions)
            val positionAccessor = accessors.length()
            accessors.put(
                accessor(
                    bufferView = positionView,
                    componentType = COMPONENT_FLOAT,
                    count = geom.vertexCount,
                    type = "VEC3",
                    min = positionBounds.first,
                    max = positionBounds.second
                )
            )

            val normalView = appendBufferView(bin, bufferViews, floatBytes(geom.normals), TARGET_ARRAY_BUFFER)
            val normalBounds = bounds(geom.normals)
            val normalAccessor = accessors.length()
            accessors.put(
                accessor(
                    bufferView = normalView,
                    componentType = COMPONENT_FLOAT,
                    count = geom.vertexCount,
                    type = "VEC3",
                    min = normalBounds.first,
                    max = normalBounds.second
                )
            )

            val useShort = geom.vertexCount <= 0xFFFF
            val indexBytes = indexBytes(geom.indices, useShort)
            val indexView = appendBufferView(bin, bufferViews, indexBytes, TARGET_ELEMENT_ARRAY_BUFFER)
            val indexAccessor = accessors.length()
            accessors.put(
                accessor(
                    bufferView = indexView,
                    componentType = if (useShort) COMPONENT_USHORT else COMPONENT_UINT,
                    count = geom.indices.size,
                    type = "SCALAR",
                    min = null,
                    max = null
                )
            )

            primitives.put(
                JSONObject()
                    .put(
                        "attributes",
                        JSONObject()
                            .put("POSITION", positionAccessor)
                            .put("NORMAL", normalAccessor)
                    )
                    .put("indices", indexAccessor)
                    .put("material", materialIndex)
                    .put("mode", PRIMITIVE_TRIANGLES)
            )
            triangleCount += geom.triangleCount
            vertexCount += geom.vertexCount
        }

        val binary = pad(bin.toByteArray(), 4, 0x00)
        val root = JSONObject()
            .put(
                "asset",
                JSONObject()
                    .put("version", "2.0")
                    .put("generator", "Bitnib Voxel")
            )
            .put("scene", 0)
        if (primitives.length() > 0) {
            root.put(
                "scenes",
                JSONArray().put(JSONObject().put("nodes", JSONArray().put(0)))
            )
                .put(
                    "nodes",
                    JSONArray().put(
                        JSONObject()
                            .put("name", "BitnibVoxel")
                            .put("mesh", 0)
                    )
                )
                .put(
                    "meshes",
                    JSONArray().put(
                        JSONObject()
                            .put("name", "BitnibVoxel")
                            .put("primitives", primitives)
                    )
                )
                .put("materials", materials)
        } else {
            root.put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray())))
                .put("nodes", JSONArray())
        }
        root.put("accessors", accessors)
            .put("bufferViews", bufferViews)
            .put("buffers", JSONArray().put(JSONObject().put("byteLength", binary.size)))

        val json = pad(root.toString().toByteArray(StandardCharsets.UTF_8), 4, 0x20)

        val total = 12 + 8 + json.size + 8 + binary.size
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(GLB_MAGIC)
        out.putInt(GLB_VERSION)
        out.putInt(total)
        out.putInt(json.size)
        out.putInt(CHUNK_JSON)
        out.put(json)
        out.putInt(binary.size)
        out.putInt(CHUNK_BIN)
        out.put(binary)

        return VoxelGlbExport(
            bytes = out.array(),
            triangleCount = triangleCount,
            materialCount = geometry.size,
            vertexCount = vertexCount
        )
    }

    private fun buildMaterial(material: VoxelMaterial): JSONObject {
        val argb = material.colorArgb
        val alpha = if (material.type.isTranslucent) {
            material.opacity.coerceIn(0.02f, 1f)
        } else {
            ((argb ushr 24) and 0xFF) / 255f
        }
        val pbr = JSONObject()
            .put(
                "baseColorFactor",
                JSONArray()
                    .put(((argb ushr 16) and 0xFF) / 255f)
                    .put(((argb ushr 8) and 0xFF) / 255f)
                    .put((argb and 0xFF) / 255f)
                    .put(alpha)
            )
            .put("metallicFactor", material.metallic.coerceIn(0f, 1f))
            .put("roughnessFactor", material.roughness.coerceIn(0f, 1f))

        val json = JSONObject()
            .put("name", "slot_${material.slot}")
            .put("pbrMetallicRoughness", pbr)
            .put("doubleSided", false)
        if (material.type == VoxelMaterialType.EMISSIVE) {
            val emission = material.emission.coerceIn(0f, 1f)
            json.put(
                "emissiveFactor",
                JSONArray().put(emission).put(emission).put(emission)
            )
        }
        if (material.type.isTranslucent) {
            json.put("alphaMode", "BLEND")
        }
        return json
    }

    private fun accessor(
        bufferView: Int,
        componentType: Int,
        count: Int,
        type: String,
        min: JSONArray?,
        max: JSONArray?
    ): JSONObject {
        val json = JSONObject()
            .put("bufferView", bufferView)
            .put("componentType", componentType)
            .put("count", count)
            .put("type", type)
        if (min != null && max != null) {
            json.put("min", min).put("max", max)
        }
        return json
    }

    private fun appendBufferView(
        bin: ByteArrayOutputStream,
        bufferViews: JSONArray,
        bytes: ByteArray,
        target: Int
    ): Int {
        while (bin.size() % 4 != 0) bin.write(0)
        val offset = bin.size()
        bin.write(bytes)
        val index = bufferViews.length()
        bufferViews.put(
            JSONObject()
                .put("buffer", 0)
                .put("byteOffset", offset)
                .put("byteLength", bytes.size)
                .put("target", target)
        )
        return index
    }

    private fun floatBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    private fun indexBytes(indices: IntArray, useShort: Boolean): ByteArray {
        val buffer = if (useShort) {
            ByteBuffer.allocate(indices.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { b ->
                indices.forEach { b.putShort((it and 0xFFFF).toShort()) }
            }
        } else {
            ByteBuffer.allocate(indices.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b ->
                indices.forEach { b.putInt(it) }
            }
        }
        return buffer.array()
    }

    private fun bounds(values: FloatArray): Pair<JSONArray, JSONArray> {
        val min = JSONArray()
        val max = JSONArray()
        for (axis in 0 until 3) {
            var low = Float.MAX_VALUE
            var high = -Float.MAX_VALUE
            var i = axis
            while (i < values.size) {
                low = minOf(low, values[i])
                high = maxOf(high, values[i])
                i += 3
            }
            if (values.isEmpty()) {
                low = 0f
                high = 0f
            }
            min.put(low.toDouble())
            max.put(high.toDouble())
        }
        return min to max
    }

    private fun pad(bytes: ByteArray, alignment: Int, fill: Int): ByteArray {
        val remainder = bytes.size % alignment
        if (remainder == 0) return bytes
        val padded = bytes.copyOf(bytes.size + (alignment - remainder))
        for (i in bytes.size until padded.size) padded[i] = fill.toByte()
        return padded
    }

    // ---- Wavefront OBJ + MTL ----------------------------------------------

    fun exportObj(source: VoxelMeshDataSource, mtlFileName: String = "bitnib-voxel.mtl"): VoxelObjExport {
        val info = source.volumeInfo()
        val geometry = buildSlotGeometry(source)
        val obj = StringBuilder(4096)
        val mtl = StringBuilder(1024)

        obj.append("# Bitnib Voxel OBJ export\n")
        obj.append("# ${info.width}x${info.height}x${info.depth} voxels, ")
            .append("${METERS_PER_VOXEL} m/voxel, Y-up, centred on X/Z\n")
        obj.append("mtllib ").append(mtlFileName).append("\n\n")
        obj.append("# Generated by Bitnib Studio\n\n")

        mtl.append("# Bitnib Voxel MTL export\n\n")

        var vertexBase = 1
        var normalBase = 1
        for (geom in geometry) {
            val material = source.material(geom.slot)
            appendMtl(mtl, material)

            val name = "slot_${geom.slot}"
            obj.append("o ").append(name).append('\n')
            obj.append("usemtl ").append(name).append('\n')
            for (i in 0 until geom.vertexCount) {
                obj.append("v ")
                    .append(format(geom.positions[i * 3]))
                    .append(' ').append(format(geom.positions[i * 3 + 1]))
                    .append(' ').append(format(geom.positions[i * 3 + 2]))
                    .append('\n')
            }
            for (i in 0 until geom.vertexCount) {
                obj.append("vn ")
                    .append(format(geom.normals[i * 3]))
                    .append(' ').append(format(geom.normals[i * 3 + 1]))
                    .append(' ').append(format(geom.normals[i * 3 + 2]))
                    .append('\n')
            }
            var i = 0
            while (i + 2 < geom.indices.size) {
                // Positions and normals share an index because every exported
                // vertex is one position/normal pair.
                val a = geom.indices[i] + vertexBase
                val b = geom.indices[i + 1] + vertexBase
                val c = geom.indices[i + 2] + vertexBase
                val na = geom.indices[i] + normalBase
                val nb = geom.indices[i + 1] + normalBase
                val nc = geom.indices[i + 2] + normalBase
                obj.append("f ")
                    .append(a).append("//").append(na).append(' ')
                    .append(b).append("//").append(nb).append(' ')
                    .append(c).append("//").append(nc).append('\n')
                i += 3
            }
            obj.append('\n')
            vertexBase += geom.vertexCount
            normalBase += geom.vertexCount
        }

        return VoxelObjExport(obj.toString(), mtl.toString())
    }

    private fun appendMtl(mtl: StringBuilder, material: VoxelMaterial) {
        val argb = material.colorArgb
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val name = "slot_${material.slot}"
        mtl.append("newmtl ").append(name).append('\n')
        mtl.append("Kd ").append(format(r)).append(' ').append(format(g)).append(' ')
            .append(format(b)).append('\n')
        mtl.append("Ka 0.000 0.000 0.000\n")
        val specular = material.metallic.coerceIn(0f, 1f)
        mtl.append("Ks ").append(format(specular)).append(' ').append(format(specular)).append(' ')
            .append(format(specular)).append('\n')
        mtl.append("Ns ").append(format((1f - material.roughness.coerceIn(0f, 1f)) * 250f)).append('\n')
        mtl.append("d ").append(format(material.opacity.coerceIn(0f, 1f))).append('\n')
        if (material.type == VoxelMaterialType.EMISSIVE) {
            val e = material.emission.coerceIn(0f, 1f)
            mtl.append("Ke ").append(format(e)).append(' ').append(format(e)).append(' ')
                .append(format(e)).append('\n')
            mtl.append("illum 2\n")
        } else if (material.type.isTranslucent) {
            mtl.append("Ni ").append(format(material.ior.coerceIn(1f, 3f))).append('\n')
            mtl.append("illum 4\n")
        } else {
            mtl.append("illum 2\n")
        }
        mtl.append('\n')
    }

    private fun format(value: Float): String {
        val rounded = Math.round(value.toDouble() * 100000.0) / 100000.0
        return rounded.toString()
    }

    private class Builder {
        val positions = FloatList()
        val normals = FloatList()
        val indices = IntList()
        val vertexCount: Int get() = positions.size / 3
    }

    private class FloatList(initialCapacity: Int = 1024) {
        private var data = FloatArray(initialCapacity)
        var size = 0
            private set

        fun add(value: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = value
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private class IntList(initialCapacity: Int = 1024) {
        private var data = IntArray(initialCapacity)
        var size = 0
            private set

        fun add(value: Int) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = value
        }

        fun toArray(): IntArray = data.copyOf(size)
    }
}
