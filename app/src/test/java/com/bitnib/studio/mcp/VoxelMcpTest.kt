package com.bitnib.studio.mcp

import com.bitnib.studio.voxel.VoxelInfo
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.engine.VoxelCellEdit
import com.bitnib.studio.voxel.engine.VoxelCommandTarget
import com.bitnib.studio.voxel.engine.VoxelGlbExport
import com.bitnib.studio.voxel.engine.VoxelObjExport
import com.bitnib.studio.voxel.render.ShaderModConfig
import com.bitnib.studio.voxel.render.ShaderPreset
import com.bitnib.studio.voxel.render.ShadowQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Drives the `voxel_*` MCP tool family against a fake [VoxelCommandTarget],
 * exactly like [McpProtocolTest] drives the 2D family against a fake sprite.
 */
class VoxelMcpTest {

    private class FakeVoxelTarget : VoxelCommandTarget {
        override val revision: StateFlow<Long> = MutableStateFlow(7L)

        var width = 32
        var height = 32
        var depth = 32
        var shader = ShaderModConfig()
        var created: Triple<Int, Int, Int>? = null
        var createdPreset: String? = null
        var boxCalls = 0
        var lastBoxArgs: IntArray? = null
        var lastSetCells: List<VoxelCellEdit>? = null
        var lastCarveCells: List<VoxelCellEdit>? = null
        var lastMaterial: VoxelMaterial? = null
        var glbExportCount = 0
        var turntableCalls = 0

        override fun volumeInfo(): VoxelInfo = VoxelInfo(
            width = width, height = height, depth = depth,
            chunksX = 2, chunksY = 2, chunksZ = 2, chunkCount = 8,
            filledVoxels = 42, allocatedChunks = 3
        )

        override fun infoJson(): String = JSONObject()
            .put("width", width)
            .put("height", height)
            .put("depth", depth)
            .put("filledVoxels", 42)
            .put("revision", revision.value)
            .put("shaderPreset", shader.preset.wireName)
            .put("usedSlotCount", 2)
            .put("usedSlots", JSONArray(listOf(1, 3)))
            .toString()

        override fun createVolume(width: Int, height: Int, depth: Int, preset: String): Boolean {
            this.width = width
            this.height = height
            this.depth = depth
            created = Triple(width, height, depth)
            createdPreset = preset
            return true
        }

        override fun usedSlots(): IntArray = intArrayOf(1, 3)

        override fun getVoxel(x: Int, y: Int, z: Int): Int = 3

        override fun setCells(cells: List<VoxelCellEdit>): Int {
            lastSetCells = cells
            return cells.size
        }

        override fun carveCells(cells: List<VoxelCellEdit>): Int {
            lastCarveCells = cells
            return cells.size
        }

        override fun boxRegion(
            x0: Int, y0: Int, z0: Int,
            x1: Int, y1: Int, z1: Int,
            slot: Int,
            filled: Boolean
        ): Int {
            boxCalls++
            lastBoxArgs = intArrayOf(x0, y0, z0, x1, y1, z1, slot, if (filled) 1 else 0)
            return 27
        }

        override fun lineRun(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, slot: Int): Int = 5

        override fun floodFillRegion(x: Int, y: Int, z: Int, slot: Int): Int = 11

        override fun material(slot: Int): VoxelMaterial =
            VoxelMaterial(slot, 0xFF112233.toInt(), VoxelMaterialType.MATTE, 0.5f, 0.1f, 0f, 1f, 1.45f)

        override fun setMaterial(slot: Int, material: VoxelMaterial): Boolean {
            lastMaterial = material
            return true
        }

        override fun shaderConfig(): ShaderModConfig = shader

        override fun applyShader(config: ShaderModConfig): ShaderModConfig {
            shader = config
            return config
        }

        override fun extrude2D(
            frames: List<IntArray>,
            srcWidth: Int,
            srcHeight: Int,
            layerStack: Boolean,
            depth: Int,
            upright: Boolean
        ): Int = frames.size * 4

        override fun exportVox(): ByteArray = byteArrayOf(
            'V'.code.toByte(), 'O'.code.toByte(), 'X'.code.toByte(), ' '.code.toByte(), 150.toByte()
        )

        override fun exportGlb(): VoxelGlbExport {
            glbExportCount++
            return VoxelGlbExport(
                bytes = byteArrayOf(0x67, 0x6C, 0x54, 0x46, 2, 0, 0, 0),
                triangleCount = 12,
                materialCount = 2,
                vertexCount = 8
            )
        }

        override fun exportObj(): VoxelObjExport =
            VoxelObjExport("o slot_1\n", "newmtl slot_1\n")

        override fun renderPng(
            width: Int,
            height: Int,
            transparent: Boolean,
            yawDeg: Float,
            pitchDeg: Float
        ): IntArray = IntArray(width * height) { 0xFF102030.toInt() }

        override fun renderTurntableGif(frames: Int, fps: Int, size: Int): ByteArray {
            turntableCalls++
            return byteArrayOf(0x47, 0x49, 0x46, 0x38, 0x39, 0x61)
        }
    }

    private fun createProtocol(
        voxel: VoxelCommandTarget? = FakeVoxelTarget(),
        pngEncoder: (IntArray, Int, Int, Int) -> ByteArray = { _, w, h, _ ->
            ByteArray(8) { index -> if (index == 0) 0x89.toByte() else (w + h).toByte() }
        }
    ): McpProtocol = McpProtocol(
        engine = McpProtocolTest.FakeSpriteTarget(),
        voxelEngine = voxel,
        pngEncoder = pngEncoder
    )

    private fun callVoxel(proto: McpProtocol, name: String, args: JSONObject = JSONObject()): JSONObject {
        val request = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", args))
        val reply = proto.handleJsonRpc(request.toString())
        assertNotNull(reply)
        return JSONObject(reply!!).getJSONObject("result")
    }

    private fun firstText(result: JSONObject): String =
        result.getJSONArray("content").getJSONObject(0).getString("text")

    private fun listedTools(proto: McpProtocol): List<String> {
        val reply = proto.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")
        val tools = JSONObject(reply!!).getJSONObject("result").getJSONArray("tools")
        return buildList {
            for (i in 0 until tools.length()) add(tools.getJSONObject(i).getString("name"))
        }
    }

    @Test
    fun toolsListIncludesTheWholeVoxelFamilyAndKeeps2DTools() {
        val proto = createProtocol()
        val names = listedTools(proto)
        val expected = listOf(
            "voxel_new", "voxel_get_info", "voxel_set_voxels", "voxel_box", "voxel_line",
            "voxel_carve", "voxel_fill", "voxel_set_material", "voxel_set_shader",
            "voxel_from_2d", "voxel_export_vox", "voxel_export_glb", "voxel_render_png",
            "voxel_render_turntable_gif"
        )
        for (tool in expected) {
            assertTrue("missing tool $tool", names.contains(tool))
        }
        // The 2D surface is untouched.
        assertTrue(names.contains("get_sprite_info"))
        assertTrue(names.contains("export_png"))
        assertTrue(names.contains("draw_grid"))
        assertTrue(names.contains("batch_calls"))
    }

    @Test
    fun voxelNewCreatesTheRequestedVolume() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(
            proto,
            "voxel_new",
            JSONObject().put("width", 48).put("height", 24).put("depth", 16).put("preset", "empty")
        )
        val payload = JSONObject(firstText(result))
        assertTrue(payload.getBoolean("ok"))
        assertEquals(Triple(48, 24, 16), target.created)
        assertEquals("empty", target.createdPreset)
    }

    @Test
    fun voxelBoxPlacesAnInclusiveRegion() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(
            proto,
            "voxel_box",
            JSONObject()
                .put("x0", 1).put("y0", 2).put("z0", 3)
                .put("x1", 4).put("y1", 5).put("z1", 6)
                .put("slot", 9)
                .put("filled", false)
        )
        val payload = JSONObject(firstText(result))
        assertTrue(payload.getBoolean("ok"))
        assertEquals(27, payload.getInt("changed"))
        assertEquals(1, target.boxCalls)
        assertTrue(target.lastBoxArgs!!.contentEquals(intArrayOf(1, 2, 3, 4, 5, 6, 9, 0)))
    }

    @Test
    fun voxelSetVoxelsIsOneUndoStep() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val voxels = JSONArray()
            .put(JSONObject().put("x", 1).put("y", 2).put("z", 3).put("slot", 4))
            .put(JSONObject().put("x", 2).put("y", 2).put("z", 3))
            .put(JSONObject().put("x", 3).put("y", 2).put("z", 3).put("slot", 6))
        val result = callVoxel(
            proto,
            "voxel_set_voxels",
            JSONObject().put("voxels", voxels).put("slot", 5)
        )
        val payload = JSONObject(firstText(result))
        assertEquals(3, payload.getInt("changed"))
        assertEquals(1, payload.getInt("undoSteps"))
        assertEquals(3, target.lastSetCells!!.size)
        // Entries without a slot fall back to the tool-level default.
        assertEquals(5, target.lastSetCells!![1].slot)
        assertEquals(4, target.lastSetCells!![0].slot)
    }

    @Test
    fun voxelCarveAcceptsABatchOrABoxRange() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        callVoxel(
            proto,
            "voxel_carve",
            JSONObject().put(
                "voxels",
                JSONArray()
                    .put(JSONObject().put("x", 1).put("y", 1).put("z", 1))
                    .put(JSONObject().put("x", 2).put("y", 1).put("z", 1))
            )
        )
        assertEquals(2, target.lastCarveCells!!.size)

        callVoxel(
            proto,
            "voxel_carve",
            JSONObject().put("x0", 0).put("y0", 0).put("z0", 0)
                .put("x1", 1).put("y1", 1).put("z1", 1)
        )
        assertEquals(8, target.lastCarveCells!!.size)
    }

    @Test
    fun voxelSetMaterialUpdatesPbrFields() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(
            proto,
            "voxel_set_material",
            JSONObject()
                .put("slot", 5)
                .put("color", "#80FF3355")
                .put("type", "glass")
                .put("roughness", 0.12)
                .put("metallic", 0.3)
                .put("emission", 0.5)
                .put("opacity", 0.6)
                .put("ior", 1.5)
        )
        val payload = JSONObject(firstText(result))
        assertTrue(payload.getBoolean("ok"))
        assertEquals("glass", payload.getString("type"))
        val material = target.lastMaterial!!
        assertEquals(5, material.slot)
        assertEquals(VoxelMaterialType.GLASS, material.type)
        assertEquals(0x80FF3355.toInt(), material.colorArgb)
        assertEquals(0.12f, material.roughness, 1e-4f)
        assertEquals(0.3f, material.metallic, 1e-4f)
        assertEquals(0.5f, material.emission, 1e-4f)
        assertEquals(0.6f, material.opacity, 1e-4f)
        assertEquals(1.5f, material.ior, 1e-4f)
    }

    @Test
    fun voxelSetShaderAppliesPresetThenOverrides() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)

        // A preset-only call adopts the whole mood.
        val presetResult = callVoxel(
            proto,
            "voxel_set_shader",
            JSONObject().put("preset", "night_emissive")
        )
        val presetPayload = JSONObject(firstText(presetResult))
        assertEquals("night_emissive", presetPayload.getString("preset"))
        assertEquals(ShaderPreset.NIGHT_EMISSIVE, target.shader.preset)
        assertEquals(ShadowQuality.MED, target.shader.shadows)
        assertTrue(target.shader.bloom)

        // Individual overrides flip the config to CUSTOM but keep the rest.
        val overrideResult = callVoxel(
            proto,
            "voxel_set_shader",
            JSONObject()
                .put("shadows", "high")
                .put("ao", false)
                .put("sun_elevation", -12)
                .put("projection", "ortho")
        )
        val payload = JSONObject(firstText(overrideResult))
        assertEquals("custom", payload.getString("preset"))
        assertEquals("high", payload.getString("shadows"))
        assertEquals("ortho", payload.getString("projection"))
        assertEquals(ShadowQuality.HIGH, target.shader.shadows)
        assertFalse(target.shader.aoEnabled)
        assertEquals(-12f, target.shader.sunElevationDeg, 1e-4f)
        assertTrue(target.shader.orthographic)
        // The preset's bloom survived the override pass.
        assertTrue(target.shader.bloom)
    }

    @Test
    fun voxelExportGlbReturnsBase64WithCounts() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(proto, "voxel_export_glb")
        val payload = JSONObject(firstText(result))
        assertTrue(payload.getBoolean("ok"))
        assertEquals("glb", payload.getString("format"))
        assertEquals(12, payload.getInt("triangleCount"))
        assertEquals(2, payload.getInt("materialCount"))
        assertEquals(8, payload.getInt("vertexCount"))
        val decoded = Base64.getDecoder().decode(payload.getString("base64"))
        assertEquals(8, decoded.size)
        assertEquals(payload.getInt("byteSize"), decoded.size)
        assertEquals(1, target.glbExportCount)
    }

    @Test
    fun voxelExportVoxReturnsBase64Bytes() {
        val proto = createProtocol()
        val payload = JSONObject(firstText(callVoxel(proto, "voxel_export_vox")))
        assertEquals("vox", payload.getString("format"))
        val decoded = Base64.getDecoder().decode(payload.getString("base64"))
        assertEquals("VOX ", String(decoded, 0, 4, Charsets.US_ASCII))
        assertEquals(150, decoded[4].toInt() and 0xFF)
    }

    @Test
    fun voxelGetInfoReturnsLiveVolumeSummary() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val payload = JSONObject(firstText(callVoxel(proto, "voxel_get_info")))
        assertEquals(32, payload.getInt("width"))
        assertEquals(42, payload.getInt("filledVoxels"))
        assertEquals(7L, payload.getLong("revision"))
        assertEquals("vanilla", payload.getString("shaderPreset"))
        assertEquals(2, payload.getJSONArray("usedSlots").length())
    }

    @Test
    fun voxelRenderPngReturnsAnImageContentBlock() {
        val proto = createProtocol()
        val result = callVoxel(
            proto,
            "voxel_render_png",
            JSONObject().put("width", 128).put("height", 128).put("transparent", true)
        )
        val content = result.getJSONArray("content")
        assertEquals("image", content.getJSONObject(0).getString("type"))
        assertEquals("image/png", content.getJSONObject(0).getString("mimeType"))
        assertTrue(content.getJSONObject(0).getString("data").isNotEmpty())
        assertTrue(content.getJSONObject(1).getString("text").contains("128x128"))
    }

    @Test
    fun voxelRenderTurntableGifReturnsAnImageContentBlock() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(
            proto,
            "voxel_render_turntable_gif",
            JSONObject().put("frames", 24).put("fps", 12).put("size", 256)
        )
        val content = result.getJSONArray("content")
        assertEquals("image/gif", content.getJSONObject(0).getString("mimeType"))
        assertEquals(1, target.turntableCalls)
    }

    @Test
    fun voxelToolsFailCleanlyWithoutAVoxelEngine() {
        val proto = McpProtocol(engine = McpProtocolTest.FakeSpriteTarget(), voxelEngine = null)
        val result = callVoxel(proto, "voxel_get_info")
        assertTrue(result.getBoolean("isError"))
        assertTrue(firstText(result).contains("Voxel engine"))
        // Unknown voxel_* names are still reported as tool errors.
        val unknown = callVoxel(proto, "voxel_not_a_tool")
        assertTrue(unknown.getBoolean("isError"))
    }

    @Test
    fun voxelFrom2DReadsTheActiveSprite() {
        val target = FakeVoxelTarget()
        val proto = createProtocol(target)
        val result = callVoxel(
            proto,
            "voxel_from_2d",
            JSONObject().put("mode", "extrude").put("depth", 6).put("upright", true)
        )
        val payload = JSONObject(firstText(result))
        assertTrue(payload.getBoolean("ok"))
        assertEquals("extrude", payload.getString("mode"))
        assertEquals(4, payload.getInt("changed"))
    }
}
