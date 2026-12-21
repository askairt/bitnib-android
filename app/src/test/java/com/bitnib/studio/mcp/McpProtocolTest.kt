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

        data class BlitRecord(
            val layer: Int,
            val frame: Int,
            val width: Int,
            val height: Int,
            val pixels: IntArray
        )

        val layerNames = mutableListOf("Layer 1")
        val addedFrames = mutableListOf(100)
        val frameDurations = mutableMapOf<Int, Int>()
        val blits = mutableListOf<BlitRecord>()
        val linkedCels = mutableListOf<Triple<Int, Int, Int>>()
        var activeLayerIdx = 0
        var activeFrameIdx = 0
        var paletteSet: IntArray? = null

        override fun newSprite(width: Int, height: Int, colorMode: Int) {
            this.width = width
            this.height = height
            layerNames.clear()
            layerNames.add("Layer 1")
            addedFrames.clear()
            addedFrames.add(100)
            frameDurations.clear()
            blits.clear()
            linkedCels.clear()
            activeLayerIdx = 0
            activeFrameIdx = 0
            paletteSet = null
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
        override fun addLayer(name: String): Int {
            layerNames.add(name.ifBlank { "Layer ${layerNames.size + 1}" })
            activeLayerIdx = layerNames.size - 1
            return activeLayerIdx
        }
        override fun removeLayer(layerIndex: Int): Boolean = true
        override fun setLayerVisibility(layerIndex: Int, visible: Boolean) {}
        override fun setLayerOpacity(layerIndex: Int, opacity: Int) {}
        override fun setLayerBlendMode(layerIndex: Int, blendMode: Int) {}
        override fun addFrame(durationMs: Int, copyActive: Boolean): Int {
            addedFrames.add(durationMs)
            activeFrameIdx = addedFrames.size - 1
            return activeFrameIdx
        }
        override fun deleteFrame(frameIndex: Int): Boolean = true
        override fun setFrameDuration(frameIndex: Int, durationMs: Int) {
            frameDurations[frameIndex] = durationMs
        }
        override fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int) {
            activeLayerIdx = layerIndex
            activeFrameIdx = frameIndex
        }
        override fun setPalette(argbColors: IntArray) {
            paletteSet = argbColors
        }
        override fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int): Int = 0
        override fun deleteTag(tagIndex: Int): Boolean = true
        override fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean {
            linkedCels.add(Triple(srcFrame, dstFrame, layerIndex))
            return true
        }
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
            blits.add(BlitRecord(activeLayerIdx, activeFrameIdx, w, h, argbPixels))
        }
        override fun magicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean = true
        override fun lassoSelect(xs: IntArray, ys: IntArray): Boolean = true
        override fun moveLayer(layerIndex: Int, delta: Int): Boolean = true
        override fun duplicateLayer(layerIndex: Int): Int = 1
        override fun mergeLayerDown(layerIndex: Int): Boolean = true
        override fun resizeCanvas(newW: Int, newH: Int, anchorX: Int, anchorY: Int): Boolean {
            lastResizeAnchor = anchorX to anchorY
            return true
        }
        override fun cropToSelection(): Boolean {
            cropCalls++
            return true
        }
        override fun trimCanvas(): Boolean {
            trimCalls++
            return true
        }
        override fun upscale2xEpx(): Boolean = true
        override fun clearCel(frameIndex: Int, layerIndex: Int): Boolean {
            clearCelCalls++
            return true
        }
        override fun unlinkCel(frameIndex: Int, layerIndex: Int): Boolean = true
        override fun moveFrame(frameIndex: Int, delta: Int): Boolean {
            lastMoveFrame = frameIndex to delta
            return true
        }
        override fun copyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean {
            copyCelCalls++
            return true
        }
        override fun renameLayer(layerIndex: Int, name: String): Boolean {
            renamedTo = name
            if (layerIndex in layerNames.indices) layerNames[layerIndex] = name
            return true
        }
        override fun setLayerLocked(layerIndex: Int, locked: Boolean): Boolean {
            lastLocked = locked
            return true
        }
        override fun addGroupLayer(name: String): Int {
            addedGroupName = name
            return 1
        }
        override fun setLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean {
            lastParentGroup = parentGroupIndex
            return true
        }
        override fun setLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean {
            lastCollapsed = collapsed
            return true
        }
        override fun convertColorMode(colorMode: Int): Boolean {
            lastColorMode = colorMode
            return true
        }
        override fun replaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean, allLayers: Boolean): Int = 5
        override fun updatePaletteEntry(index: Int, argbColor: Int): Boolean {
            updatedPaletteIdx = index
            return true
        }
        override fun extractPaletteFromSprite(maxColors: Int): Int {
            extractedMaxColors = maxColors
            return 12
        }
        var lastText: String? = null
        var lastDitherPat = -1
        var lastHueShift = 0f
        var txnBegins = 0
        var txnEnds = 0

        override fun beginTransaction() { txnBegins++ }
        override fun endTransaction() { txnEnds++ }

        override fun drawText(x: Int, y: Int, text: String, argbColor: Int, scale: Int, spacing: Int): Int {
            lastText = text
            drawCalls += text.length
            return 24
        }
        override fun ditherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean {
            lastDitherPat = pattern
            return true
        }
        override fun adjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean): Int {
            lastHueShift = hueShiftDeg
            return 42
        }

        var clearCelCalls = 0
        var lastResizeAnchor: Pair<Int, Int>? = null
        var cropCalls = 0
        var trimCalls = 0
        var lastMoveFrame: Pair<Int, Int>? = null
        var copyCelCalls = 0
        var renamedTo: String? = null
        var lastLocked: Boolean? = null
        var addedGroupName: String? = null
        var lastParentGroup: Int? = null
        var lastCollapsed: Boolean? = null
        var lastColorMode: Int? = null
        var updatedPaletteIdx: Int? = null
        var extractedMaxColors: Int? = null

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
        assertTrue(names.contains("render_procedural_animation"))
        assertTrue(names.contains("get_cel_grid"))
        assertTrue(names.contains("draw_image"))
        assertTrue(names.contains("add_tag"))
        assertTrue(names.contains("set_frame_duration"))
        assertTrue(names.contains("set_layer_blend_mode"))
        assertTrue(names.contains("undo"))

        // Track A & B parity tools (v0.5.0)
        val expectedNewTools = listOf(
            "magic_wand_select",
            "lasso_select",
            "move_layer",
            "duplicate_layer",
            "merge_layer_down",
            "delete_layer",
            "rename_layer",
            "set_layer_locked",
            "delete_frame",
            "clear_cel",
            "unlink_cel",
            "resize_canvas",
            "crop_to_selection",
            "trim_canvas",
            "upscale_2x_epx",
            "convert_color_mode",
            "replace_color",
            "update_palette_entry",
            "add_group_layer",
            "set_layer_parent",
            "set_layer_collapsed",
            "move_frame",
            "copy_cel",
            "extract_palette_from_sprite",
            "draw_text",
            "dither_gradient",
            "adjust_hsb",
            "export_tileset",
            "export_png",
            "batch_calls",
            "render_procedural_animation"
        )
        expectedNewTools.forEach { toolName ->
            assertTrue("Missing tool $toolName", names.contains(toolName))
        }
        assertEquals(57, names.size)
    }

    @Test
    fun renderProceduralAnimationBuildsLayersFramesAndLinksInOneTransaction() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)
        val spec = """
            {"width":16,"height":16,"frameCount":3,"durationMs":120,
             "palette":{"body":"#2EC44D","line":"#123D1B"},
             "layers":[
               {"name":"Background","linkStatic":true,"shapes":[
                  {"type":"rect","x":0,"y":0,"w":16,"h":16,"color":"#102030"}]},
               {"name":"Slime","shapes":[
                  {"type":"ellipse","x":3,"y":5,"w":10,"h":9,"color":"body","outline":"line",
                   "shadowColor":"#00000055","animate":{"bounceAmp":2,"squashAmp":0.15}}]}
             ]}
        """.trimIndent()
        val reply = proto.handleJsonRpc(
            JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 42)
                .put("method", "tools/call")
                .put(
                    "params",
                    JSONObject()
                        .put("name", "render_procedural_animation")
                        .put("arguments", JSONObject(spec))
                )
                .toString()
        )!!
        val result = JSONObject(reply).getJSONObject("result")
        assertFalse(result.getBoolean("isError"))
        val summary = JSONObject(result.getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue(summary.getBoolean("ok"))
        assertEquals(16, summary.getInt("width"))
        assertEquals(16, summary.getInt("height"))
        assertEquals(3, summary.getInt("frameCount"))
        assertEquals(2, summary.getInt("layerCount"))
        assertEquals(1, summary.getJSONArray("linkedStaticLayers").length())
        assertEquals(0, summary.getJSONArray("linkedStaticLayers").getInt(0))

        assertEquals(16, target.width)
        assertEquals(16, target.height)
        assertEquals(listOf("Background", "Slime"), target.layerNames)
        assertEquals(listOf(100, 120, 120), target.addedFrames)
        assertEquals(3, target.frameDurations.size)
        assertEquals(120, target.frameDurations[0])

        assertTrue(target.blits.any { it.layer == 0 && it.frame == 0 })
        assertTrue(target.blits.none { it.layer == 0 && it.frame > 0 })
        assertEquals(
            listOf(0, 1, 2),
            target.blits.filter { it.layer == 1 }.map { it.frame }.sorted()
        )
        // Static layer linked from frame 0 across the remaining frames.
        assertEquals(listOf(Triple(0, 1, 0), Triple(0, 2, 0)), target.linkedCels)

        assertEquals(1, target.txnBegins)
        assertEquals(1, target.txnEnds)
        assertEquals(2, target.paletteSet?.size)
    }

    @Test
    fun renderProceduralAnimationRejectsInvalidSpecWithoutStartingTransaction() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)
        val reply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":43,"method":"tools/call","params":{"name":"render_procedural_animation","arguments":{"width":0,"height":8,"layers":[]}}}"""
        )!!
        val result = JSONObject(reply).getJSONObject("result")
        assertTrue(result.getBoolean("isError"))
        val text = result.getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(text.contains("width"))
        assertEquals(0, target.txnBegins)
        assertEquals(0, target.txnEnds)
        assertEquals(0, target.blits.size)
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

        val wandReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"magic_wand_select","arguments":{"x":2,"y":3,"contiguous":false}}}"""
        )!!
        assertFalse(JSONObject(wandReply).getJSONObject("result").getBoolean("isError"))

        val lassoReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":12,"method":"tools/call","params":{"name":"lasso_select","arguments":{"points":[{"x":0,"y":0},{"x":4,"y":0},{"x":2,"y":4}]}}}"""
        )!!
        assertFalse(JSONObject(lassoReply).getJSONObject("result").getBoolean("isError"))

        val renameReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":13,"method":"tools/call","params":{"name":"rename_layer","arguments":{"layerIndex":0,"name":"Ink"}}}"""
        )!!
        assertFalse(JSONObject(renameReply).getJSONObject("result").getBoolean("isError"))
        assertEquals("Ink", target.renamedTo)

        val lockReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":14,"method":"tools/call","params":{"name":"set_layer_locked","arguments":{"layerIndex":0,"locked":true}}}"""
        )!!
        assertFalse(JSONObject(lockReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(true, target.lastLocked)

        val clearCelReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":15,"method":"tools/call","params":{"name":"clear_cel","arguments":{"frameIndex":0,"layerIndex":0}}}"""
        )!!
        assertFalse(JSONObject(clearCelReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.clearCelCalls)

        val epxReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":16,"method":"tools/call","params":{"name":"upscale_2x_epx","arguments":{}}}"""
        )!!
        assertFalse(JSONObject(epxReply).getJSONObject("result").getBoolean("isError"))

        val modeReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":17,"method":"tools/call","params":{"name":"convert_color_mode","arguments":{"colorMode":"indexed"}}}"""
        )!!
        assertFalse(JSONObject(modeReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.lastColorMode)

        val repReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":18,"method":"tools/call","params":{"name":"replace_color","arguments":{"fromColor":"#FF0000","toColor":"#00FF00","allFrames":true,"allLayers":true}}}"""
        )!!
        assertFalse(JSONObject(repReply).getJSONObject("result").getBoolean("isError"))

        val palUpdReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":19,"method":"tools/call","params":{"name":"update_palette_entry","arguments":{"index":2,"color":"#112233"}}}"""
        )!!
        assertFalse(JSONObject(palUpdReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(2, target.updatedPaletteIdx)

        val addGrpReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"add_group_layer","arguments":{"name":"Character"}}}"""
        )!!
        assertFalse(JSONObject(addGrpReply).getJSONObject("result").getBoolean("isError"))
        assertEquals("Character", target.addedGroupName)

        val setParentReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":21,"method":"tools/call","params":{"name":"set_layer_parent","arguments":{"layerIndex":0,"parentGroupIndex":1}}}"""
        )!!
        assertFalse(JSONObject(setParentReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.lastParentGroup)

        val collapseReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":22,"method":"tools/call","params":{"name":"set_layer_collapsed","arguments":{"layerIndex":1,"collapsed":true}}}"""
        )!!
        assertFalse(JSONObject(collapseReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(true, target.lastCollapsed)

        val resizeAnchorReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":23,"method":"tools/call","params":{"name":"resize_canvas","arguments":{"width":64,"height":64,"anchorX":0,"anchorY":1}}}"""
        )!!
        assertFalse(JSONObject(resizeAnchorReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(0 to 1, target.lastResizeAnchor)

        val cropReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":24,"method":"tools/call","params":{"name":"crop_to_selection","arguments":{}}}"""
        )!!
        assertFalse(JSONObject(cropReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.cropCalls)

        val trimReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":25,"method":"tools/call","params":{"name":"trim_canvas","arguments":{}}}"""
        )!!
        assertFalse(JSONObject(trimReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.trimCalls)

        val moveFrameReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":26,"method":"tools/call","params":{"name":"move_frame","arguments":{"frameIndex":1,"delta":-1}}}"""
        )!!
        assertFalse(JSONObject(moveFrameReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1 to -1, target.lastMoveFrame)

        val copyCelReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":27,"method":"tools/call","params":{"name":"copy_cel","arguments":{"srcFrame":0,"srcLayer":0,"dstFrame":1,"dstLayer":0}}}"""
        )!!
        assertFalse(JSONObject(copyCelReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(1, target.copyCelCalls)

        val extractPalReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":28,"method":"tools/call","params":{"name":"extract_palette_from_sprite","arguments":{"maxColors":32}}}"""
        )!!
        assertFalse(JSONObject(extractPalReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(32, target.extractedMaxColors)
    }

    @Test
    fun initialize_and_discovery_endpoints_expose_version_instructions_and_toolsHash() {
        val proto = McpProtocol(FakeSpriteTarget(), serverVersion = "0.6.1")

        val initReply = proto.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"initialize"}""")!!
        val initResult = JSONObject(initReply).getJSONObject("result")
        assertEquals("0.6.1", initResult.getJSONObject("serverInfo").getString("version"))
        val instructions = initResult.getString("instructions")
        assertTrue(instructions.contains("tools/list"))
        assertTrue(instructions.contains("0.6.1"))

        val toolsListReply = proto.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!
        val toolsArray = JSONObject(toolsListReply).getJSONObject("result").getJSONArray("tools")

        val healthJson = JSONObject(proto.getHealthJson(38421))
        assertEquals("ok", healthJson.getString("status"))
        assertEquals("bitnib-android", healthJson.getString("name"))
        assertEquals("0.6.1", healthJson.getString("version"))
        assertEquals(38421, healthJson.getInt("port"))
        assertEquals(toolsArray.length(), healthJson.getInt("toolCount"))
        val hash = healthJson.getString("toolsHash")
        assertEquals(12, hash.length)
        assertTrue(hash.matches(Regex("[0-9a-f]{12}")))

        val toolsJson = JSONObject(proto.getToolsJson())
        assertEquals("0.6.1", toolsJson.getString("version"))
        assertEquals(toolsArray.length(), toolsJson.getInt("toolCount"))
        assertEquals(hash, toolsJson.getString("toolsHash"))
        assertEquals(toolsArray.length(), toolsJson.getJSONArray("tools").length())
    }

    @Test
    fun option1_power_tools_draw_text_dither_gradient_and_adjust_hsb() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)

        val textReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":30,"method":"tools/call","params":{"name":"draw_text","arguments":{"x":2,"y":3,"text":"HI","color":"#FF6B4AFF","scale":2}}}"""
        )!!
        assertFalse(JSONObject(textReply).getJSONObject("result").getBoolean("isError"))
        assertEquals("HI", target.lastText)

        val gradReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":31,"method":"tools/call","params":{"name":"dither_gradient","arguments":{"colorA":"#FF0000FF","colorB":"#0000FFFF","direction":"diagonal","pattern":"bayer2"}}}"""
        )!!
        assertFalse(JSONObject(gradReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(0, target.lastDitherPat)

        val hsbReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":32,"method":"tools/call","params":{"name":"adjust_hsb","arguments":{"hueShiftDeg":45.0,"satDelta":0.2,"valDelta":-0.1,"allFrames":true}}}"""
        )!!
        assertFalse(JSONObject(hsbReply).getJSONObject("result").getBoolean("isError"))
        assertEquals(45.0f, target.lastHueShift, 0.01f)

        val tilesetReply = proto.handleJsonRpc(
            """{"jsonrpc":"2.0","id":33,"method":"tools/call","params":{"name":"export_tileset","arguments":{"tileWidth":8,"tileHeight":8,"scale":2}}}"""
        )!!
        val tilesetRes = JSONObject(tilesetReply).getJSONObject("result")
        assertFalse(tilesetRes.getBoolean("isError"))
        val tsContent = tilesetRes.getJSONArray("content")
        assertEquals("image", tsContent.getJSONObject(0).getString("type"))
        val tmj = JSONObject(tsContent.getJSONObject(1).getString("text"))
        assertEquals("orthogonal", tmj.getString("orientation"))
        assertEquals(16, tmj.getInt("tilewidth"))
    }

    @Test
    fun mcp_v2_batch_calls_resources_prompts_and_export_png() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)

        // Capabilities advertise tools, resources, prompts
        val initRes = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":40,"method":"initialize"}""")!!)
            .getJSONObject("result")
        val caps = initRes.getJSONObject("capabilities")
        assertTrue(caps.has("resources"))
        assertTrue(caps.has("prompts"))

        // export_png returns base64 image + scale summary
        val pngRes = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":41,"method":"tools/call","params":{"name":"export_png","arguments":{"scale":4}}}""")!!
        ).getJSONObject("result")
        assertFalse(pngRes.getBoolean("isError"))
        assertEquals("image", pngRes.getJSONArray("content").getJSONObject(0).getString("type"))

        // batch_calls wraps execution in 1 transaction and blocks nested batch_calls
        val batchRes = JSONObject(
            proto.handleJsonRpc(
                """{"jsonrpc":"2.0","id":42,"method":"tools/call","params":{"name":"batch_calls","arguments":{"calls":[{"name":"draw_text","arguments":{"x":0,"y":0,"text":"A"}},{"name":"adjust_hsb","arguments":{"hueShiftDeg":15}}]}}}"""
            )!!
        ).getJSONObject("result")
        assertFalse(batchRes.getBoolean("isError"))
        assertEquals(1, target.txnBegins)
        assertEquals(1, target.txnEnds)
        val batchJson = JSONObject(batchRes.getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue(batchJson.getBoolean("ok"))
        assertEquals(2, batchJson.getInt("executed"))

        val nestedRes = JSONObject(
            proto.handleJsonRpc(
                """{"jsonrpc":"2.0","id":43,"method":"tools/call","params":{"name":"batch_calls","arguments":{"calls":[{"name":"batch_calls","arguments":{"calls":[]}}]}}}"""
            )!!
        ).getJSONObject("result")
        assertTrue(nestedRes.getBoolean("isError"))
        assertEquals(2, target.txnBegins)
        assertEquals(2, target.txnEnds)

        // resources/list & resources/read
        val resList = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":44,"method":"resources/list"}""")!!)
            .getJSONObject("result").getJSONArray("resources")
        assertEquals(4, resList.length())

        val infoRes = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":45,"method":"resources/read","params":{"uri":"bitnib://sprite/info"}}""")!!
        ).getJSONObject("result").getJSONArray("contents").getJSONObject(0)
        assertTrue(infoRes.getString("text").contains("width"))

        val previewRes = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":46,"method":"resources/read","params":{"uri":"bitnib://sprite/preview.png"}}""")!!
        ).getJSONObject("result").getJSONArray("contents").getJSONObject(0)
        assertEquals("image/png", previewRes.getString("mimeType"))
        assertTrue(previewRes.getString("blob").isNotBlank())

        val badRes = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":47,"method":"resources/read","params":{"uri":"bitnib://missing"}}""")!!
        )
        assertTrue(badRes.has("error"))

        // prompts/list & prompts/get
        val promptsList = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":48,"method":"prompts/list"}""")!!)
            .getJSONObject("result").getJSONArray("prompts")
        assertEquals(4, promptsList.length())

        val walkPrompt = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":49,"method":"prompts/get","params":{"name":"walk_cycle","arguments":{"subject":"slime","size":"32","frames":"4"}}}""")!!
        ).getJSONObject("result").getJSONArray("messages").getJSONObject(0)
        assertTrue(walkPrompt.getJSONObject("content").getString("text").contains("slime"))

        val badPrompt = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":50,"method":"prompts/get","params":{"name":"missing"}}""")!!
        )
        assertTrue(badPrompt.has("error"))
    }

    @Test
    fun batchCallsExposesItemsSchemaAndAcceptsFlattenedOrAliasedArgs() {
        val target = FakeSpriteTarget()
        val proto = createProtocol(target)

        // Schema check: calls.items defines {name, arguments}
        val tools = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":51,"method":"tools/list"}""")!!)
            .getJSONObject("result").getJSONArray("tools")
        val batchTool = (0 until tools.length())
            .map { tools.getJSONObject(it) }
            .first { it.getString("name") == "batch_calls" }
        val callsItems = batchTool.getJSONObject("inputSchema")
            .getJSONObject("properties")
            .getJSONObject("calls")
            .getJSONObject("items")
        assertEquals("object", callsItems.getString("type"))
        assertTrue(callsItems.getJSONObject("properties").has("name"))
        assertTrue(callsItems.getJSONObject("properties").has("arguments"))

        // Flattened sibling args (draw_grid without nested "arguments"), "args" alias, and stringified JSON "arguments"
        val res = JSONObject(
            proto.handleJsonRpc(
                """{"jsonrpc":"2.0","id":52,"method":"tools/call","params":{"name":"batch_calls","arguments":{"calls":[{"name":"draw_grid","originX":0,"originY":0,"palette":{"o":"#FF0000"},"rows":["oo"]},{"name":"draw_text","args":{"x":1,"y":1,"text":"HI"}},{"name":"adjust_hsb","arguments":"{\"hueShiftDeg\":10}"}]}}}"""
            )!!
        ).getJSONObject("result")
        assertFalse(res.getBoolean("isError"))
        val payload = JSONObject(res.getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue(payload.getBoolean("ok"))
        assertEquals(3, payload.getInt("executed"))
        assertEquals("HI", target.lastText)
        assertEquals(10f, target.lastHueShift, 0.001f)
    }
}
