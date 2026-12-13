package com.bitnib.studio.voxel.io

import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoxelMeshExporterTest {

    private class FakeMeshSource(
        private val info: VoxelInfo,
        private val chunks: List<ChunkMeshData>,
        private val materials: Map<Int, VoxelMaterial>
    ) : VoxelMeshDataSource {
        override fun volumeInfo(): VoxelInfo = info
        override fun usedSlots(): IntArray = materials.keys.sorted().toIntArray()
        override fun material(slot: Int): VoxelMaterial =
            materials[slot] ?: error("no material for slot $slot")

        override fun chunkMeshes(): List<ChunkMeshData> = chunks
    }

    private fun attr(slot: Int, ao: Int, face: Int, type: Int): Float =
        Float.fromBits(slot or (ao shl 8) or (face shl 10) or (type shl 13))

    /** One +Y quad at y = 0 spanning (0..1) x (0..1). */
    private fun quad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        slot: Int,
        face: Int,
        type: VoxelMaterialType
    ): Pair<FloatArray, IntArray> {
        // Four corners of an axis-aligned unit face, CCW seen from outside.
        val corners = when (face) {
            0 -> arrayOf(
                floatArrayOf(x1, y0, z0), floatArrayOf(x1, y0, z1),
                floatArrayOf(x1, y1, z1), floatArrayOf(x1, y1, z0)
            )

            2 -> arrayOf(
                floatArrayOf(x0, y1, z0), floatArrayOf(x1, y1, z0),
                floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1)
            )

            else -> arrayOf(
                floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1),
                floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1)
            )
        }
        val vertices = FloatArray(16)
        corners.forEachIndexed { index, corner ->
            vertices[index * 4] = corner[0]
            vertices[index * 4 + 1] = corner[1]
            vertices[index * 4 + 2] = corner[2]
            vertices[index * 4 + 3] = attr(slot, 3, face, type.nativeId)
        }
        // Two triangles, split like the greedy mesher does.
        return vertices to intArrayOf(0, 1, 2, 0, 2, 3)
    }

    private fun source(): FakeMeshSource {
        val (opaqueV, opaqueI) = quad(0f, 1f, 0f, 1f, 1f, 1f, 3, 2, VoxelMaterialType.MATTE)
        val (glassV, glassI) = quad(1f, 0f, 0f, 1f, 1f, 1f, 5, 0, VoxelMaterialType.GLASS)
        val (emitV, emitI) = quad(0f, 0f, 1f, 1f, 1f, 1f, 9, 4, VoxelMaterialType.EMISSIVE)
        val chunk = ChunkMeshData(
            cx = 0, cy = 0, cz = 0,
            opaqueVertices = opaqueV + emitV,
            opaqueIndices = opaqueI + emitI.map { it + 4 }.toIntArray(),
            translucentVertices = glassV,
            translucentIndices = glassI
        )
        val materials = mapOf(
            3 to VoxelMaterial(3, 0xFFFF3B2E.toInt(), VoxelMaterialType.MATTE, 0.8f, 0f, 0f, 1f, 1.45f),
            5 to VoxelMaterial(5, 0x8000FF66.toInt(), VoxelMaterialType.GLASS, 0.1f, 0f, 0f, 0.5f, 1.52f),
            9 to VoxelMaterial(9, 0xFF0000FF.toInt(), VoxelMaterialType.EMISSIVE, 0.4f, 0f, 0.8f, 1f, 1.45f)
        )
        return FakeMeshSource(
            info = VoxelInfo(width = 8, height = 8, depth = 8),
            chunks = listOf(chunk),
            materials = materials
        )
    }

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun glbJson(bytes: ByteArray): JSONObject {
        val jsonLength = leInt(bytes, 12)
        assertEquals(0x4E4F534A, leInt(bytes, 16))
        val json = String(bytes, 20, jsonLength, Charsets.UTF_8).trimEnd(' ')
        return JSONObject(json)
    }

    @Test
    fun glbHeaderAndChunkLayoutAreValid() {
        val result = VoxelMeshExporter.exportGlb(source())
        val bytes = result.bytes
        assertEquals(0x46546C67, leInt(bytes, 0))
        assertEquals(2, leInt(bytes, 4))
        assertEquals(bytes.size, leInt(bytes, 8))

        val jsonLength = leInt(bytes, 12)
        assertEquals(0x4E4F534A, leInt(bytes, 16))
        assertTrue("JSON chunk must be 4-byte aligned", jsonLength % 4 == 0)

        val binHeaderOffset = 20 + jsonLength
        val binLength = leInt(bytes, binHeaderOffset)
        assertEquals(0x004E4942, leInt(bytes, binHeaderOffset + 4))
        assertTrue("BIN chunk must be 4-byte aligned", binLength % 4 == 0)
        assertEquals(bytes.size, binHeaderOffset + 8 + binLength)
    }

    @Test
    fun glbJsonDescribesMeshesMaterialsAndAccessors() {
        val result = VoxelMeshExporter.exportGlb(source())
        val json = glbJson(result.bytes)

        assertEquals("2.0", json.getJSONObject("asset").getString("version"))
        val primitives = json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
        assertEquals(3, primitives.length())
        assertEquals(3, json.getJSONArray("materials").length())
        assertEquals(3, result.materialCount)
        assertEquals(6, result.triangleCount)
        assertEquals(12, result.vertexCount)

        val bufferViews = json.getJSONArray("bufferViews")
        val accessors = json.getJSONArray("accessors")
        for (i in 0 until primitives.length()) {
            val primitive = primitives.getJSONObject(i)
            val attributes = primitive.getJSONObject("attributes")
            assertTrue(attributes.has("POSITION"))
            assertTrue(attributes.has("NORMAL"))
            assertTrue(primitive.has("indices"))
            assertEquals(4, primitive.getInt("mode"))

            val position = accessors.getJSONObject(attributes.getInt("POSITION"))
            assertEquals(5126, position.getInt("componentType"))
            assertEquals("VEC3", position.getString("type"))
            assertTrue("POSITION needs min bounds", position.has("min"))
            assertTrue("POSITION needs max bounds", position.has("max"))
            assertEquals(3, position.getJSONArray("min").length())

            val indexAccessor = accessors.getJSONObject(primitive.getInt("indices"))
            assertEquals(5123, indexAccessor.getInt("componentType"))
            assertEquals("SCALAR", indexAccessor.getString("type"))
        }

        for (i in 0 until bufferViews.length()) {
            val view = bufferViews.getJSONObject(i)
            assertEquals(0, view.getInt("byteOffset") % 4)
            assertTrue(view.has("target"))
        }
    }

    @Test
    fun glbMaterialsCarryPbrAndAlphaModes() {
        val json = glbJson(VoxelMeshExporter.exportGlb(source()).bytes)
        val materials = json.getJSONArray("materials")
        val byName = HashMap<String, JSONObject>()
        for (i in 0 until materials.length()) {
            val material = materials.getJSONObject(i)
            byName[material.getString("name")] = material
            assertNotNull(material.getJSONObject("pbrMetallicRoughness"))
        }
        val matte = byName.getValue("slot_3")
        assertEquals(4, matte.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor").length())
        assertFalse(matte.has("alphaMode"))

        val glass = byName.getValue("slot_5")
        assertEquals("BLEND", glass.getString("alphaMode"))
        assertEquals(0.1f, glass.getJSONObject("pbrMetallicRoughness").getDouble("roughnessFactor").toFloat(), 1e-4f)

        val emissive = byName.getValue("slot_9")
        assertTrue(emissive.has("emissiveFactor"))
        assertEquals(0.8f, emissive.getJSONArray("emissiveFactor").getDouble(0).toFloat(), 1e-4f)
    }

    @Test
    fun glbPositionsAreCenteredAndAboveGround() {
        val json = glbJson(VoxelMeshExporter.exportGlb(source()).bytes)
        val accessors = json.getJSONArray("accessors")
        val primitives = json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
        for (i in 0 until primitives.length()) {
            val accessor = accessors.getJSONObject(
                primitives.getJSONObject(i).getJSONObject("attributes").getInt("POSITION")
            )
            val min = accessor.getJSONArray("min")
            val max = accessor.getJSONArray("max")
            // y >= 0 everywhere: the model rests on the ground plane.
            assertTrue(min.getDouble(1) >= 0.0)
            // X/Z are centered on the origin.
            assertTrue(min.getDouble(0) < 0.0)
            assertTrue(min.getDouble(2) < 0.0)
            assertTrue(max.getDouble(1) > 0.0)
        }
    }

    @Test
    fun objAndMtlAreValidWavefront() {
        val result = VoxelMeshExporter.exportObj(source())
        val obj = result.obj
        assertTrue(obj.contains("mtllib bitnib-voxel.mtl"))
        assertTrue(obj.contains("o slot_3"))
        assertTrue(obj.contains("usemtl slot_3"))
        assertTrue(obj.contains("v "))
        assertTrue(obj.contains("vn "))
        assertTrue(obj.contains("f "))

        val vertexCount = obj.lineSequence().count { it.startsWith("v ") }
        val normalCount = obj.lineSequence().count { it.startsWith("vn ") }
        assertEquals(12, vertexCount)
        assertEquals(12, normalCount)

        // Every face index must reference an existing vertex/normal.
        val faceCount = obj.lineSequence().count { it.startsWith("f ") }
        assertEquals(6, faceCount)
        val indexPattern = Regex("""f (\d+)//(\d+) (\d+)//(\d+) (\d+)//(\d+)""")
        for (line in obj.lineSequence().filter { it.startsWith("f ") }) {
            val match = indexPattern.matchEntire(line)
            assertNotNull("bad face line: $line", match)
            for (group in 1..6) {
                val value = match!!.groupValues[group].toInt()
                assertTrue(value in 1..vertexCount)
            }
        }

        val mtl = result.mtl
        assertTrue(mtl.contains("newmtl slot_3"))
        assertTrue(mtl.contains("newmtl slot_5"))
        assertTrue(mtl.contains("newmtl slot_9"))
        assertTrue(mtl.contains("Kd "))
        assertTrue("emissive slots export Ke", mtl.contains("Ke "))
        assertTrue("glass slots export Ni", mtl.contains("Ni "))
    }

    @Test
    fun emptyVolumeStillProducesAValidGlbContainer() {
        val empty = FakeMeshSource(VoxelInfo(4, 4, 4), emptyList(), emptyMap())
        val result = VoxelMeshExporter.exportGlb(empty)
        val json = glbJson(result.bytes)
        assertEquals(0, result.triangleCount)
        assertTrue(json.has("buffers"))
        // A BIN chunk is always present and 4-byte aligned.
        val jsonLength = leInt(result.bytes, 12)
        val binLength = leInt(result.bytes, 20 + jsonLength)
        assertTrue(binLength % 4 == 0)
    }
}
