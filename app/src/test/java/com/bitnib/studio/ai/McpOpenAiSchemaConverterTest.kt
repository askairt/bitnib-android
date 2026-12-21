package com.bitnib.studio.ai

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.FrameInfo
import com.bitnib.studio.engine.LayerInfo
import com.bitnib.studio.engine.SelectionState
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.mcp.McpProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class McpOpenAiSchemaConverterTest {

    private class MinimalTarget : SpriteCommandTarget {
        override val revision: StateFlow<Long> = MutableStateFlow(1L)
        override fun newSprite(width: Int, height: Int, colorMode: Int) {}
        override fun getSpriteInfoJson(): String =
            """{"width":16,"height":16,"colorMode":"rgba","activeLayer":0,"activeFrame":0,"frameCount":1,"layerCount":1,"layers":[],"frames":[],"palette":["#FF0000FF"]}"""
        override fun getSpriteInfo(): SpriteInfo = SpriteInfo(
            width = 16, height = 16, colorMode = "rgba", activeLayer = 0, activeFrame = 0,
            frameCount = 1, layerCount = 1,
            layers = listOf(LayerInfo(0, "Layer 1", true, 255, 0, false)),
            frames = listOf(FrameInfo(0, 100)),
            paletteHex = listOf("#FF0000FF")
        )
        override fun getCompositeRgba(frameIndex: Int, onionMode: Int): IntArray = IntArray(256) { 0xFF112233.toInt() }
        override fun getPixelArgb(x: Int, y: Int): Int = 0xFF112233.toInt()
        override fun drawPixels(xs: IntArray, ys: IntArray, argbColors: IntArray, symH: Boolean, symV: Boolean, tiled: Boolean) {}
        override fun drawLine(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, erase: Boolean, opts: DrawOptions) {}
        override fun drawRect(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions) {}
        override fun drawEllipse(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions) {}
        override fun floodFill(x: Int, y: Int, argbColor: Int, contiguous: Boolean, tiled: Boolean) {}
        override fun applyOutline(argbColor: Int, eightWay: Boolean) {}
        override fun rotSpriteCel(angleDegrees: Float) {}
        override fun addLayer(name: String): Int = 1
        override fun removeLayer(layerIndex: Int): Boolean = true
        override fun setLayerVisibility(layerIndex: Int, visible: Boolean) {}
        override fun setLayerOpacity(layerIndex: Int, opacity: Int) {}
        override fun setLayerBlendMode(layerIndex: Int, blendMode: Int) {}
        override fun addFrame(durationMs: Int, copyActive: Boolean): Int = 1
        override fun deleteFrame(frameIndex: Int): Boolean = true
        override fun setFrameDuration(frameIndex: Int, durationMs: Int) {}
        override fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int) {}
        override fun setPalette(argbColors: IntArray) {}
        override fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int): Int = 0
        override fun deleteTag(tagIndex: Int): Boolean = true
        override fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean = true
        override fun setSelection(x: Int, y: Int, w: Int, h: Int) {}
        override fun clearSelection() {}
        override fun getSelection(): SelectionState = SelectionState()
        override fun moveSelection(dx: Int, dy: Int) {}
        override fun flipSelection(horizontal: Boolean) {}
        override fun copySelection(): Boolean = true
        override fun pasteClipboard(dstX: Int, dstY: Int): Boolean = true
        override fun deleteSelection() {}
        override fun stampClipboard(cx: Int, cy: Int, symH: Boolean, symV: Boolean, tiled: Boolean): Boolean = true
        override fun hasClipboard(): Boolean = false
        override fun blitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray) {}
        override fun magicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean = true
        override fun lassoSelect(xs: IntArray, ys: IntArray): Boolean = true
        override fun moveLayer(layerIndex: Int, delta: Int): Boolean = true
        override fun duplicateLayer(layerIndex: Int): Int = 1
        override fun mergeLayerDown(layerIndex: Int): Boolean = true
        override fun resizeCanvas(newW: Int, newH: Int, anchorX: Int, anchorY: Int): Boolean = true
        override fun cropToSelection(): Boolean = true
        override fun trimCanvas(): Boolean = true
        override fun upscale2xEpx(): Boolean = true
        override fun clearCel(frameIndex: Int, layerIndex: Int): Boolean = true
        override fun unlinkCel(frameIndex: Int, layerIndex: Int): Boolean = true
        override fun moveFrame(frameIndex: Int, delta: Int): Boolean = true
        override fun copyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean = true
        override fun renameLayer(layerIndex: Int, name: String): Boolean = true
        override fun setLayerLocked(layerIndex: Int, locked: Boolean): Boolean = true
        override fun addGroupLayer(name: String): Int = 1
        override fun setLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean = true
        override fun setLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean = true
        override fun convertColorMode(colorMode: Int): Boolean = true
        override fun replaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean, allLayers: Boolean): Int = 0
        override fun updatePaletteEntry(index: Int, argbColor: Int): Boolean = true
        override fun extractPaletteFromSprite(maxColors: Int): Int = 1
        override fun drawText(x: Int, y: Int, text: String, argbColor: Int, scale: Int, spacing: Int): Int = 0
        override fun ditherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean = true
        override fun adjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean): Int = 0
        override fun undo(): Boolean = true
        override fun redo(): Boolean = true
        override fun canUndo(): Boolean = true
        override fun canRedo(): Boolean = true
        override fun loadAseprite(bytes: ByteArray): Boolean = true
        override fun saveAseprite(): ByteArray = byteArrayOf()
    }

    private fun protocol(): McpProtocol = McpProtocol(
        engine = MinimalTarget(),
        pngEncoder = { _, w, h, scale -> byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, w.toByte(), h.toByte(), scale.toByte()) }
    )

    @Test
    fun compactConversionOnlyKeepsCoreTools() {
        val toolsJson = protocol().getToolsJson()
        val compact = McpOpenAiSchemaConverter.convertTools(toolsJson, compact = true)
        val names = compact.map { it.name }
        assertTrue(names.contains("draw_grid"))
        assertTrue(names.contains("render_procedural_animation"))
        assertTrue(names.contains("export_png"))
        assertTrue(names.contains("batch_calls"))
        assertTrue(names.contains("get_sprite_info"))
        // Not part of the compact set
        assertFalse(names.contains("export_gif"))
        assertFalse(names.contains("lasso_select"))
        // Every compact tool must actually exist in the catalog
        val catalogNames = (0 until JSONObject(toolsJson).getJSONArray("tools").length())
            .map { JSONObject(toolsJson).getJSONArray("tools").getJSONObject(it).getString("name") }
            .toSet()
        names.forEach { assertTrue("Unknown tool $it", catalogNames.contains(it)) }
        assertTrue(compact.size <= McpOpenAiSchemaConverter.COMPACT_TOOL_NAMES.size)
    }

    @Test
    fun fullConversionIncludesAll57ToolsWithOpenAiShape() {
        val toolsJson = protocol().getToolsJson()
        val full = McpOpenAiSchemaConverter.convertTools(toolsJson, compact = false)
        assertEquals(57, full.size)
        val grid = full.first { it.name == "draw_grid" }
        assertTrue(grid.description.contains("grid"))
        val params = JSONObject(grid.parametersJson)
        assertEquals("object", params.getString("type"))
        assertTrue(params.getJSONObject("properties").has("rows"))
        assertTrue(params.getJSONObject("properties").has("palette"))
        val required = params.getJSONArray("required")
        val requiredNames = (0 until required.length()).map { required.getString(it) }.toSet()
        assertEquals(setOf("palette", "rows"), requiredNames)

        // Serialize a full request through the client payload builder and check the wire shape.
        val payload = OpenAiCompatClient.buildChatPayload(
            ChatRequest(
                baseUrl = "https://api.openai.com/v1",
                apiKey = "test-placeholder",
                model = "gpt-4o-mini",
                messages = listOf(OpenAiMessage.user("hi")),
                tools = listOf(grid),
                temperature = 0.7
            )
        )
        val wireTool = payload.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", wireTool.getString("type"))
        val fn = wireTool.getJSONObject("function")
        assertEquals("draw_grid", fn.getString("name"))
        assertEquals("object", fn.getJSONObject("parameters").getString("type"))
        assertEquals("auto", payload.getString("tool_choice"))
    }

    @Test
    fun extractToolResultReadsTextAndBase64Png() {
        val pngBytes = byteArrayOf(1, 2, 3, 4, 5)
        val b64 = Base64.getEncoder().encodeToString(pngBytes)
        val reply = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put(
                "result",
                JSONObject()
                    .put("isError", false)
                    .put(
                        "content",
                        org.json.JSONArray()
                            .put(JSONObject().put("type", "image").put("data", b64).put("mimeType", "image/png"))
                            .put(JSONObject().put("type", "text").put("text", "Exported frame 0 (64x64 px, scale 4x)"))
                    )
            )
            .toString()

        val result = McpOpenAiSchemaConverter.extractToolResult(reply)
        assertFalse(result.isError)
        assertTrue(result.text.contains("Exported frame 0"))
        assertEquals(1, result.images.size)
        assertEquals("image/png", result.images[0].mimeType)
        assertTrue(result.images[0].isPng())
        assertNotNull(result.firstPngBytes())
        assertEquals(5, result.firstPngBytes()!!.size)
        assertEquals(1.toByte(), result.firstPngBytes()!![0])
    }

    @Test
    fun extractToolResultHandlesJsonRpcErrorsAndEmptyPayloads() {
        val rpcError = """{"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Invalid params"}}"""
        val errResult = McpOpenAiSchemaConverter.extractToolResult(rpcError)
        assertTrue(errResult.isError)
        assertTrue(errResult.text.contains("Invalid params"))
        assertTrue(errResult.images.isEmpty())

        val nullResult = McpOpenAiSchemaConverter.extractToolResult(null)
        assertTrue(nullResult.isError)
        assertNull(nullResult.firstPngBytes())
    }

    @Test
    fun toolCallRpcArgumentsAreParsedAndFallbackToEmptyObject() {
        val rpc = JSONObject(
            McpOpenAiSchemaConverter.buildToolCallRpc(
                id = 7L,
                name = "draw_grid",
                argumentsJson = """{"palette":{"A":"#FF0000"},"rows":["A.","AA"]}"""
            )
        )
        assertEquals("2.0", rpc.getString("jsonrpc"))
        assertEquals(7, rpc.getInt("id"))
        assertEquals("tools/call", rpc.getString("method"))
        val params = rpc.getJSONObject("params")
        assertEquals("draw_grid", params.getString("name"))
        assertEquals(2, params.getJSONObject("arguments").getJSONArray("rows").length())

        // Malformed JSON from the model degrades to an empty arguments object instead of crashing.
        val brokenRpc = JSONObject(
            McpOpenAiSchemaConverter.buildToolCallRpc(8L, "undo", "{not valid json")
        )
        assertEquals(0, brokenRpc.getJSONObject("params").getJSONObject("arguments").length())
    }

    @Test
    fun summarizeArgsTruncatesLongPayloads() {
        val longArgs = JSONObject().put("blob", "x".repeat(500)).toString()
        val summary = McpOpenAiSchemaConverter.summarizeArgs(longArgs, maxLen = 60)
        assertEquals(61, summary.length) // 60 chars + ellipsis
        assertTrue(summary.endsWith("…"))
        assertEquals("{}", McpOpenAiSchemaConverter.summarizeArgs(""))
    }
}
