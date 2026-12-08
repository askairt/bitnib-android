package com.bitnib.studio.mcp

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.FrameInfo
import com.bitnib.studio.engine.LayerInfo
import com.bitnib.studio.engine.SelectionState
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.storage.DecodedImage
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

class McpProtocolTest {

    private class FakeSpriteTarget : SpriteCommandTarget {
        override val revision: StateFlow<Long> = MutableStateFlow(1L)
        var width = 16
        var height = 16
        var drawCalls = 0
        var undoCalls = 0

        override fun newSprite(width: Int, height: Int, colorMode: Int) {
            this.width = width
            this.height = height
        }

        override fun getSpriteInfoJson(): String =
            """{"width":$width,"height":$height,"colorMode":"rgba","activeLayer":0,"activeFrame":0,"frameCount":1,"layerCount":1,"layers":[],"frames":[{"index":0,"durationMs":100}],"palette":["#FF6B4AFF"]}"""

        override fun getSpriteInfo(): SpriteInfo = SpriteInfo(
            width = width,
            height = height,
            colorMode = "rgba",
            activeLayer = 0,
            activeFrame = 0,
            frameCount = 1,
            layerCount = 1,
            layers = listOf(LayerInfo(0, "Layer 1", true, 255, 0, false)),
            frames = listOf(FrameInfo(0, 100)),
            paletteHex = listOf("#FF6B4AFF")
        )

        override fun getCompositeRgba(frameIndex: Int, onionMode: Int): IntArray =
            IntArray(width * height) { 0xFF4A6BFF.toInt() }

        override fun getPixelArgb(x: Int, y: Int): Int = 0xFFFF6B4A.toInt()

        override fun drawPixels(
            xs: IntArray,
            ys: IntArray,
            argbColors: IntArray,
            symH: Boolean,
            symV: Boolean,
            tiled: Boolean
        ) {
            drawCalls += xs.size
        }

        override fun drawLine(
            x0: Int, y0: Int, x1: Int, y1: Int,
            argbColor: Int, erase: Boolean, opts: DrawOptions
        ) {}

        override fun drawRect(
            x0: Int, y0: Int, x1: Int, y1: Int,
            argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions
        ) {}

        override fun drawEllipse(
            x0: Int, y0: Int, x1: Int, y1: Int,
            argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions
        ) {}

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
        override fun blitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray) {
            drawCalls += argbPixels.size
        }
        override fun magicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean = true
        override fun lassoSelect(xs: IntArray, ys: IntArray): Boolean = true
        override fun moveLayer(layerIndex: Int, delta: Int): Boolean = true
        override fun duplicateLayer(layerIndex: Int): Int = 1
        override fun mergeLayerDown(layerIndex: Int): Boolean = true
        override fun resizeCanvas(newW: Int, newH: Int): Boolean = true
        override fun upscale2xEpx(): Boolean = true

        override fun undo(): Boolean {
            undoCalls++
            return true
        }

        override fun redo(): Boolean = true
        override fun canUndo(): Boolean = true
        override fun canRedo(): Boolean = false
        override fun loadAseprite(bytes: ByteArray): Boolean = true
        override fun saveAseprite(): ByteArray = byteArrayOf()
    }

    private fun createProtocol(target: FakeSpriteTarget = FakeSpriteTarget()): McpProtocol =
        McpProtocol(
            engine = target,
            pngEncoder = { _, w, h, scale ->
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, w.toByte(), h.toByte(), scale.toByte())
            },
            pngDecoder = { _ ->
                DecodedImage(2, 2, intArrayOf(-1, -1, -1, -1))
            }
        )

    @Test
    fun initializeAndNotificationsWork() {
        val proto = createProtocol()
        val initReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""
        )
        assertNotNull(initReply)
        val obj = JSONObject(initReply!!)
        assertEquals(1, obj.getInt("id"))
        val result = obj.getJSONObject("result")
        assertEquals("bitnib-android", result.getJSONObject("serverInfo").getString("name"))

        // Notification has no id -> returns null (HTTP 202)
        val notifReply = proto.handleJsonRpc("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertNull(notifReply)
    }

    @Test
    fun toolsListContainsCoreTools() {
        val proto = createProtocol()
        val reply = proto.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!
        val tools = JSONObject(reply).getJSONObject("result").getJSONArray("tools")
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }.toSet()
        assertTrue(names.contains("get_sprite_info"))
        assertTrue(names.contains("draw_pixels"))
        assertTrue(names.contains("render_preview"))
        assertTrue(names.contains("export_gif"))
        assertTrue(names.contains("draw_grid"))
        assertTrue(names.contains("get_cel_grid"))
        assertTrue(names.contains("draw_image"))
        assertTrue(names.contains("add_tag"))
        assertTrue(names.contains("set_frame_duration"))
        assertTrue(names.contains("set_layer_blend_mode"))
        assertTrue(names.contains("undo"))
    }

    @Test
    fun toolCallsDispatchToTargetAndReturnErrorsCleanly() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)

        val drawReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"draw_pixels","arguments":{"pixels":[{"x":1,"y":2,"color":"#FF6B4A"}]}}}"""
        )!!
        val drawResult = JSONObject(drawReply).getJSONObject("result")
        assertFalse(drawResult.getBoolean("isError"))
        assertEquals(1, target.drawCalls)

        val previewReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"render_preview","arguments":{"scale":2}}}"""
        )!!
        val previewContent = JSONObject(previewReply).getJSONObject("result").getJSONArray("content")
        assertEquals("image", previewContent.getJSONObject(0).getString("type"))

        val gifReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"export_gif","arguments":{"scale":2}}}"""
        )!!
        val gifResult = JSONObject(gifReply).getJSONObject("result")
        assertFalse(gifResult.getBoolean("isError"))
        val gifImg = gifResult.getJSONArray("content").getJSONObject(0)
        assertEquals("image/gif", gifImg.getString("mimeType"))
        val gifBytes = Base64.getDecoder().decode(gifImg.getString("data"))
        assertEquals("GIF89a", String(gifBytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B.toByte(), gifBytes.last())

        val unknownMethodReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":5,"method":"nope/method"}"""
        )!!
        assertEquals(-32601, JSONObject(unknownMethodReply).getJSONObject("error").getInt("code"))

        val parseErrReply = proto.handleJsonRpc("{bad json")!!
        assertEquals(-32700, JSONObject(parseErrReply).getJSONObject("error").getInt("code"))

        // draw_grid + get_cel_grid + add_tag + set_layer_blend_mode
        val gridReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"draw_grid","arguments":{"palette":{"A":"#FF0000"},"rows":["A.",".A"]}}}"""
        )!!
        assertFalse(JSONObject(gridReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(3, target.drawCalls)

        val celGridReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"get_cel_grid","arguments":{}}}"""
        )!!
        val celGridText = JSONObject(celGridReply).getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(JSONObject(celGridText).getJSONArray("rows").length() == 16)

        val tagReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"add_tag","arguments":{"name":"idle","fromFrame":0,"toFrame":0}}}"""
        )!!
        assertFalse(JSONObject(tagReply).getJSONObject("result").getBoolean("isError"))

        val imgReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"draw_image","arguments":{"base64Png":"AAAA","x":0,"y":0}}}"""
        )!!
        assertFalse(JSONObject(imgReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(7, target.drawCalls)
    }
}
