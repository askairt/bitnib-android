package com.bitnib.studio.mcp

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.storage.DecodedImage
import com.bitnib.studio.storage.StorageExporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

data class McpLogEntry(
    val timestamp: String,
    val tool: String,
    val summary: String,
    val ok: Boolean
)

/**
 * Pure JSON-RPC 2.0 / MCP (2025-03-26) protocol handler wired directly to [SpriteCommandTarget].
 */
class McpProtocol(
    private val engine: SpriteCommandTarget,
    private val serverVersion: String = DEFAULT_SERVER_VERSION,
    private val pngEncoder: (IntArray, Int, Int, Int) -> ByteArray = { pixels, w, h, scale ->
        StorageExporter.encodePngBytes(pixels, w, h, scale)
    },
    private val pngDecoder: (ByteArray) -> DecodedImage? = { bytes ->
        StorageExporter.decodePngToArgb(bytes)
    }
) {
    private val _logs = MutableStateFlow<List<McpLogEntry>>(emptyList())
    val logs: StateFlow<List<McpLogEntry>> = _logs.asStateFlow()

    val toolCount: Int by lazy { buildToolsArray().length() }

    val toolsHash: String by lazy { computeToolsHash(buildToolsArray().toString()) }

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun getHealthJson(port: Int): String =
        JSONObject()
            .put("status", "ok")
            .put("name", SERVER_NAME)
            .put("version", serverVersion)
            .put("port", port)
            .put("protocol", PROTOCOL_VERSION)
            .put("toolCount", toolCount)
            .put("toolsHash", toolsHash)
            .toString()

    fun getToolsJson(): String =
        JSONObject()
            .put("name", SERVER_NAME)
            .put("version", serverVersion)
            .put("protocol", PROTOCOL_VERSION)
            .put("toolCount", toolCount)
            .put("toolsHash", toolsHash)
            .put("tools", buildToolsArray())
            .toString()

    private fun buildInstructions(): String =
        "Bitnib v$serverVersion ($toolCount tools, hash $toolsHash) is live on device. " +
            "Always inspect available tools via `tools/list` (or `GET /tools`) to pick up new capabilities. " +
            "Recommended workflow: 1) Call `get_sprite_info` (or `get_cel_grid`) to inspect dimensions, layers, frames, and palette. " +
            "2) Prefer `draw_grid` or `draw_image` for fast multi-pixel edits in 1 call. " +
            "3) Visually verify results with `render_preview` or `export_gif`."

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun appendLog(tool: String, summary: String, ok: Boolean) {
        val entry = McpLogEntry(
            timestamp = timeFmt.format(Date()),
            tool = tool,
            summary = summary,
            ok = ok
        )
        _logs.value = (listOf(entry) + _logs.value).take(80)
    }

    /**
     * Handles a JSON-RPC 2.0 request string.
     * Returns null when the input is a JSON-RPC notification (no `id`), which maps to HTTP 202.
     */
    fun handleJsonRpc(rawBody: String): String? {
        val req: JSONObject = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.message}")
        }

        val hasId = req.has("id") && !req.isNull("id")
        val id: Any = if (hasId) req.get("id") else JSONObject.NULL
        val method = req.optString("method", "")

        if (method.isEmpty()) {
            return errorResponse(id, -32600, "Invalid Request: missing method")
        }

        if (!hasId) {
            // Notification (e.g. notifications/initialized)
            return null
        }

        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> {
                val clientProto = params.optString("protocolVersion", PROTOCOL_VERSION)
                val result = JSONObject()
                    .put("protocolVersion", if (clientProto.isNotBlank()) clientProto else PROTOCOL_VERSION)
                    .put(
                        "capabilities",
                        JSONObject().put("tools", JSONObject().put("listChanged", false))
                    )
                    .put(
                        "serverInfo",
                        JSONObject()
                            .put("name", SERVER_NAME)
                            .put("version", serverVersion)
                    )
                    .put("instructions", buildInstructions())
                appendLog("initialize", "Client connected ($clientProto · v$serverVersion)", true)
                successResponse(id, result)
            }

            "ping" -> successResponse(id, JSONObject())

            "tools/list" -> {
                val result = JSONObject().put("tools", buildToolsArray())
                successResponse(id, result)
            }

            "tools/call" -> {
                val toolName = params.optString("name", "")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                if (toolName.isBlank()) {
                    return errorResponse(id, -32602, "Invalid params: missing tool name")
                }
                val toolResult = executeTool(toolName, args)
                successResponse(id, toolResult)
            }

            else -> errorResponse(id, -32601, "Method not found: $method")
        }
    }

    private fun executeTool(name: String, args: JSONObject): JSONObject {
        return try {
            when (name) {
                "get_sprite_info" -> {
                    val infoJson = engine.getSpriteInfoJson()
                    appendLog(name, "Inspected sprite info", true)
                    textContent(infoJson)
                }

                "new_sprite" -> {
                    val w = args.optInt("width", 32).coerceIn(1, 2048)
                    val h = args.optInt("height", 32).coerceIn(1, 2048)
                    val modeStr = args.optString("colorMode", "rgba").lowercase(Locale.US)
                    val mode = if (modeStr == "indexed") 1 else 0
                    engine.newSprite(w, h, mode)
                    appendLog(name, "Created ${w}x${h} ($modeStr)", true)
                    textContent(engine.getSpriteInfoJson())
                }

                "draw_pixels" -> {
                    val arr = args.optJSONArray("pixels") ?: JSONArray()
                    val symH = args.optBoolean("symmetryH", false)
                    val symV = args.optBoolean("symmetryV", false)
                    val tiled = args.optBoolean("tiled", false)

                    val xs = IntArray(arr.length())
                    val ys = IntArray(arr.length())
                    val cols = IntArray(arr.length())
                    for (i in 0 until arr.length()) {
                        val p = arr.getJSONObject(i)
                        xs[i] = p.getInt("x")
                        ys[i] = p.getInt("y")
                        cols[i] = parseHexColor(p.optString("color", "#FFFFFFFF"))
                    }
                    engine.drawPixels(xs, ys, cols, symH, symV, tiled)
                    appendLog(name, "Drew ${arr.length()} pixels", true)
                    textContent("{\"ok\":true,\"count\":${arr.length()}}")
                }

                "draw_line" -> {
                    val x0 = args.getInt("x0")
                    val y0 = args.getInt("y0")
                    val x1 = args.getInt("x1")
                    val y1 = args.getInt("y1")
                    val color = parseHexColor(args.optString("color", "#FFFFFFFF"))
                    val erase = args.optBoolean("erase", false)
                    val opts = DrawOptions(
                        brushSize = args.optInt("brushSize", 1),
                        symmetryH = args.optBoolean("symmetryH", false),
                        symmetryV = args.optBoolean("symmetryV", false),
                        tiled = args.optBoolean("tiled", false)
                    )
                    engine.drawLine(x0, y0, x1, y1, color, erase, opts)
                    appendLog(name, "Line ($x0,$y0)->($x1,$y1)", true)
                    textContent("{\"ok\":true}")
                }

                "draw_rect" -> {
                    val x0 = args.getInt("x0")
                    val y0 = args.getInt("y0")
                    val x1 = args.getInt("x1")
                    val y1 = args.getInt("y1")
                    val color = parseHexColor(args.optString("color", "#FFFFFFFF"))
                    val filled = args.optBoolean("filled", false)
                    val erase = args.optBoolean("erase", false)
                    val opts = DrawOptions(
                        brushSize = args.optInt("brushSize", 1),
                        symmetryH = args.optBoolean("symmetryH", false),
                        symmetryV = args.optBoolean("symmetryV", false),
                        tiled = args.optBoolean("tiled", false)
                    )
                    engine.drawRect(x0, y0, x1, y1, color, filled, erase, opts)
                    appendLog(name, "Rect ($x0,$y0)-($x1,$y1) filled=$filled", true)
                    textContent("{\"ok\":true}")
                }

                "flood_fill" -> {
                    val x = args.getInt("x")
                    val y = args.getInt("y")
                    val color = parseHexColor(args.optString("color", "#FFFFFFFF"))
                    val contiguous = args.optBoolean("contiguous", true)
                    val tiled = args.optBoolean("tiled", false)
                    engine.floodFill(x, y, color, contiguous, tiled)
                    appendLog(name, "Fill at ($x,$y)", true)
                    textContent("{\"ok\":true}")
                }

                "apply_outline" -> {
                    val color = parseHexColor(args.optString("color", "#000000FF"))
                    val eightWay = args.optBoolean("eightWay", false)
                    engine.applyOutline(color, eightWay)
                    appendLog(name, "Applied outline (8-way=$eightWay)", true)
                    textContent("{\"ok\":true}")
                }

                "add_layer" -> {
                    val layerName = args.optString("name", "")
                    val idx = engine.addLayer(layerName)
                    appendLog(name, "Added layer #$idx", true)
                    textContent("{\"ok\":true,\"layerIndex\":$idx}")
                }

                "set_layer_visibility" -> {
                    val idx = args.getInt("layerIndex")
                    val vis = args.getBoolean("visible")
                    engine.setLayerVisibility(idx, vis)
                    appendLog(name, "Layer #$idx visible=$vis", true)
                    textContent("{\"ok\":true}")
                }

                "add_frame" -> {
                    val dur = args.optInt("durationMs", 100)
                    val copy = args.optBoolean("copyActive", false)
                    val idx = engine.addFrame(dur, copy)
                    appendLog(name, "Added frame #$idx (${dur}ms)", true)
                    textContent("{\"ok\":true,\"frameIndex\":$idx}")
                }

                "set_active_cel" -> {
                    val layerIdx = args.optInt("layerIndex", -1)
                    val frameIdx = args.optInt("frameIndex", -1)
                    engine.setActiveLayerFrame(layerIdx, frameIdx)
                    appendLog(name, "Active cel L=$layerIdx F=$frameIdx", true)
                    textContent("{\"ok\":true}")
                }

                "set_palette" -> {
                    val colorsArr = args.getJSONArray("colors")
                    val ints = IntArray(colorsArr.length()) { i ->
                        parseHexColor(colorsArr.getString(i))
                    }
                    engine.setPalette(ints)
                    appendLog(name, "Updated palette (${ints.size} colors)", true)
                    textContent("{\"ok\":true,\"count\":${ints.size}}")
                }

                "render_preview" -> {
                    val info = engine.getSpriteInfo()
                    val frameIdx = args.optInt("frameIndex", info.activeFrame)
                    val scale = args.optInt("scale", 4).coerceIn(1, 16)
                    val pixels = engine.getCompositeRgba(frameIdx, onionMode = 0)
                    val png = pngEncoder(pixels, info.width, info.height, scale)
                    val b64 = Base64.getEncoder().encodeToString(png)
                    appendLog(name, "Rendered frame $frameIdx (${scale}x)", true)
                    JSONObject()
                        .put("isError", false)
                        .put(
                            "content",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("type", "image")
                                        .put("data", b64)
                                        .put("mimeType", "image/png")
                                )
                                .put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put(
                                            "text",
                                            "Rendered frame $frameIdx (${info.width * scale}x${info.height * scale} px)"
                                        )
                                )
                        )
                }

                "export_sprite_sheet" -> {
                    val cols = args.optInt("columns", 0)
                    val sheet = StorageExporter.buildSpriteSheet(engine, cols)
                    val b64 = Base64.getEncoder().encodeToString(sheet.pngBytes)
                    appendLog(name, "Exported sheet ${sheet.sheetWidth}x${sheet.sheetHeight}", true)
                    JSONObject()
                        .put("isError", false)
                        .put(
                            "content",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("type", "image")
                                        .put("data", b64)
                                        .put("mimeType", "image/png")
                                )
                                .put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put("text", sheet.jsonMetadata)
                                )
                        )
                }

                "export_gif" -> {
                    val scale = args.optInt("scale", 4).coerceIn(1, 8)
                    val gifBytes = StorageExporter.encodeAnimatedGif(engine, scale)
                    val b64 = Base64.getEncoder().encodeToString(gifBytes)
                    val info = engine.getSpriteInfo()
                    appendLog(name, "Exported GIF (${info.frameCount} frames, ${scale}x)", true)
                    JSONObject()
                        .put("isError", false)
                        .put(
                            "content",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("type", "image")
                                        .put("data", b64)
                                        .put("mimeType", "image/gif")
                                )
                                .put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put(
                                            "text",
                                            "Exported animated GIF (${info.width * scale}x${info.height * scale}, ${info.frameCount} frames, ${gifBytes.size} bytes)"
                                        )
                                )
                        )
                }

                "draw_grid" -> {
                    val originX = args.optInt("originX", 0)
                    val originY = args.optInt("originY", 0)
                    val palObj = args.getJSONObject("palette")
                    val rowsArr = args.getJSONArray("rows")
                    val symH = args.optBoolean("symmetryH", false)
                    val symV = args.optBoolean("symmetryV", false)
                    val tiled = args.optBoolean("tiled", false)

                    val charToColor = HashMap<Char, Int>()
                    val keys = palObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k.isNotEmpty()) {
                            charToColor[k[0]] = parseHexColor(palObj.getString(k))
                        }
                    }

                    val xsList = ArrayList<Int>()
                    val ysList = ArrayList<Int>()
                    val csList = ArrayList<Int>()
                    for (ry in 0 until rowsArr.length()) {
                        val rowStr = rowsArr.getString(ry)
                        for (rx in rowStr.indices) {
                            val ch = rowStr[rx]
                            if (ch == '.' || ch == ' ') continue
                            val col = charToColor[ch] ?: continue
                            xsList.add(originX + rx)
                            ysList.add(originY + ry)
                            csList.add(col)
                        }
                    }
                    if (xsList.isNotEmpty()) {
                        engine.drawPixels(
                            xsList.toIntArray(),
                            ysList.toIntArray(),
                            csList.toIntArray(),
                            symH,
                            symV,
                            tiled
                        )
                    }
                    appendLog(name, "Drew grid (${xsList.size} px)", true)
                    textContent("{\"ok\":true,\"count\":${xsList.size}}")
                }

                "get_cel_grid" -> {
                    val info = engine.getSpriteInfo()
                    val frameIdx = args.optInt("frameIndex", info.activeFrame)
                    val pixels = engine.getCompositeRgba(frameIdx, onionMode = 0)
                    val symbols = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
                    val colorToSym = LinkedHashMap<Int, Char>()
                    val palJson = JSONObject()
                    var symIdx = 0

                    val rowsJson = JSONArray()
                    for (y in 0 until info.height) {
                        val sb = StringBuilder(info.width)
                        for (x in 0 until info.width) {
                            val abgr = pixels[y * info.width + x]
                            val a = (abgr ushr 24) and 0xFF
                            if (a < 128) {
                                sb.append('.')
                            } else {
                                var ch = colorToSym[abgr]
                                if (ch == null) {
                                    ch = if (symIdx < symbols.length) symbols[symIdx++] else '?'
                                    colorToSym[abgr] = ch
                                    val r = abgr and 0xFF
                                    val g = (abgr ushr 8) and 0xFF
                                    val b = (abgr ushr 16) and 0xFF
                                    palJson.put(
                                        ch.toString(),
                                        String.format(Locale.US, "#%02X%02X%02X%02X", r, g, b, a)
                                    )
                                }
                                sb.append(ch)
                            }
                        }
                        rowsJson.put(sb.toString())
                    }
                    val outJson = JSONObject()
                        .put("width", info.width)
                        .put("height", info.height)
                        .put("frameIndex", frameIdx)
                        .put("palette", palJson)
                        .put("rows", rowsJson)
                    appendLog(name, "Read cel grid frame $frameIdx", true)
                    textContent(outJson.toString())
                }

                "draw_image" -> {
                    val b64 = args.getString("base64Png")
                    val x = args.optInt("x", 0)
                    val y = args.optInt("y", 0)
                    val raw = Base64.getDecoder().decode(b64)
                    val decoded = pngDecoder(raw)
                        ?: return textContent("Failed to decode base64Png", isError = true)
                    engine.blitRgba(x, y, decoded.width, decoded.height, decoded.argbPixels)
                    appendLog(name, "Blitted ${decoded.width}x${decoded.height} image at ($x,$y)", true)
                    textContent("{\"ok\":true,\"width\":${decoded.width},\"height\":${decoded.height}}")
                }

                "add_tag" -> {
                    val tagName = args.getString("name")
                    val fromF = args.getInt("fromFrame")
                    val toF = args.getInt("toFrame")
                    val dir = args.optInt("direction", 0)
                    val idx = engine.addTag(tagName, fromF, toF, dir)
                    appendLog(name, "Tag '$tagName' ($fromF..$toF)", true)
                    textContent("{\"ok\":true,\"tagIndex\":$idx}")
                }

                "set_frame_duration" -> {
                    val fi = args.getInt("frameIndex")
                    val dur = args.getInt("durationMs")
                    engine.setFrameDuration(fi, dur)
                    appendLog(name, "Frame #$fi duration=${dur}ms", true)
                    textContent("{\"ok\":true}")
                }

                "link_cel" -> {
                    val src = args.getInt("srcFrame")
                    val dst = args.getInt("dstFrame")
                    val li = args.optInt("layerIndex", 0)
                    val ok = engine.linkCel(src, dst, li)
                    appendLog(name, "Linked F$src -> F$dst (L$li)", ok)
                    textContent("{\"ok\":$ok}")
                }

                "set_layer_blend_mode" -> {
                    val li = args.getInt("layerIndex")
                    val modeStr = args.getString("blendMode").lowercase(Locale.US)
                    val modeId = when (modeStr) {
                        "multiply" -> 1
                        "screen" -> 2
                        "overlay" -> 3
                        "darken" -> 4
                        "lighten" -> 5
                        "addition", "add" -> 14
                        else -> 0
                    }
                    engine.setLayerBlendMode(li, modeId)
                    appendLog(name, "Layer #$li blend=$modeStr", true)
                    textContent("{\"ok\":true}")
                }

                "set_selection" -> {
                    val x = args.getInt("x")
                    val y = args.getInt("y")
                    val w = args.getInt("w")
                    val h = args.getInt("h")
                    engine.setSelection(x, y, w, h)
                    appendLog(name, "Selection ($x,$y ${w}x${h})", true)
                    textContent("{\"ok\":true}")
                }

                "flip_selection" -> {
                    val horizontal = args.optBoolean("horizontal", true)
                    engine.flipSelection(horizontal)
                    appendLog(name, "Flipped ${if (horizontal) "H" else "V"}", true)
                    textContent("{\"ok\":true}")
                }

                "magic_wand_select" -> {
                    val x = args.getInt("x")
                    val y = args.getInt("y")
                    val contiguous = args.optBoolean("contiguous", true)
                    val ok = engine.magicWandSelect(x, y, contiguous)
                    appendLog(name, "Magic wand ($x,$y) contig=$contiguous", ok)
                    textContent("{\"ok\":$ok}")
                }

                "lasso_select" -> {
                    val arr = args.getJSONArray("points")
                    val xs = IntArray(arr.length())
                    val ys = IntArray(arr.length())
                    for (i in 0 until arr.length()) {
                        val pt = arr.getJSONObject(i)
                        xs[i] = pt.getInt("x")
                        ys[i] = pt.getInt("y")
                    }
                    val ok = engine.lassoSelect(xs, ys)
                    appendLog(name, "Lasso select (${arr.length()} pts)", ok)
                    textContent("{\"ok\":$ok}")
                }

                "move_layer" -> {
                    val li = args.getInt("layerIndex")
                    val delta = args.getInt("delta")
                    val ok = engine.moveLayer(li, delta)
                    appendLog(name, "Move layer #$li delta=$delta", ok)
                    textContent("{\"ok\":$ok}")
                }

                "duplicate_layer" -> {
                    val li = args.getInt("layerIndex")
                    val newIdx = engine.duplicateLayer(li)
                    val ok = newIdx >= 0
                    appendLog(name, "Duplicated layer #$li -> #$newIdx", ok)
                    textContent("{\"ok\":$ok,\"layerIndex\":$newIdx}")
                }

                "merge_layer_down" -> {
                    val li = args.getInt("layerIndex")
                    val ok = engine.mergeLayerDown(li)
                    appendLog(name, "Merged layer #$li down", ok)
                    textContent("{\"ok\":$ok}")
                }

                "delete_layer" -> {
                    val li = args.getInt("layerIndex")
                    val ok = engine.removeLayer(li)
                    appendLog(name, "Deleted layer #$li", ok)
                    textContent("{\"ok\":$ok}")
                }

                "rename_layer" -> {
                    val li = args.getInt("layerIndex")
                    val newName = args.getString("name")
                    val ok = engine.renameLayer(li, newName)
                    appendLog(name, "Renamed layer #$li -> '$newName'", ok)
                    textContent("{\"ok\":$ok}")
                }

                "set_layer_locked" -> {
                    val li = args.getInt("layerIndex")
                    val locked = args.getBoolean("locked")
                    val ok = engine.setLayerLocked(li, locked)
                    appendLog(name, "Layer #$li locked=$locked", ok)
                    textContent("{\"ok\":$ok}")
                }

                "add_group_layer" -> {
                    val groupName = args.optString("name", "")
                    val idx = engine.addGroupLayer(groupName)
                    appendLog(name, "Added group layer #$idx", idx >= 0)
                    textContent("{\"layerIndex\":$idx}")
                }

                "set_layer_parent" -> {
                    val li = args.getInt("layerIndex")
                    val parentIdx = args.getInt("parentGroupIndex")
                    val ok = engine.setLayerParent(li, parentIdx)
                    appendLog(name, "Set layer #$li parent=$parentIdx", ok)
                    textContent("{\"ok\":$ok}")
                }

                "set_layer_collapsed" -> {
                    val li = args.getInt("layerIndex")
                    val collapsed = args.getBoolean("collapsed")
                    val ok = engine.setLayerCollapsed(li, collapsed)
                    appendLog(name, "Group #$li collapsed=$collapsed", ok)
                    textContent("{\"ok\":$ok}")
                }

                "delete_frame" -> {
                    val fi = args.getInt("frameIndex")
                    val ok = engine.deleteFrame(fi)
                    appendLog(name, "Deleted frame #$fi", ok)
                    textContent("{\"ok\":$ok}")
                }

                "clear_cel" -> {
                    val fi = args.getInt("frameIndex")
                    val li = args.getInt("layerIndex")
                    val ok = engine.clearCel(fi, li)
                    appendLog(name, "Cleared cel F$fi L$li", ok)
                    textContent("{\"ok\":$ok}")
                }

                "unlink_cel" -> {
                    val fi = args.getInt("frameIndex")
                    val li = args.getInt("layerIndex")
                    val ok = engine.unlinkCel(fi, li)
                    appendLog(name, "Unlinked cel F$fi L$li", ok)
                    textContent("{\"ok\":$ok}")
                }

                "resize_canvas" -> {
                    val w = args.getInt("width")
                    val h = args.getInt("height")
                    val ax = args.optInt("anchorX", -1)
                    val ay = args.optInt("anchorY", -1)
                    val ok = engine.resizeCanvas(w, h, ax, ay)
                    appendLog(name, "Resized canvas to ${w}x${h} (anchor $ax,$ay)", ok)
                    textContent("{\"ok\":$ok}")
                }

                "crop_to_selection" -> {
                    val ok = engine.cropToSelection()
                    appendLog(name, "Cropped canvas to active selection", ok)
                    textContent("{\"ok\":$ok}")
                }

                "trim_canvas" -> {
                    val ok = engine.trimCanvas()
                    appendLog(name, "Trimmed transparent canvas borders", ok)
                    textContent("{\"ok\":$ok}")
                }

                "move_frame" -> {
                    val fi = args.getInt("frameIndex")
                    val delta = args.getInt("delta")
                    val ok = engine.moveFrame(fi, delta)
                    appendLog(name, "Moved frame #$fi delta=$delta", ok)
                    textContent("{\"ok\":$ok}")
                }

                "copy_cel" -> {
                    val sf = args.getInt("srcFrame")
                    val sl = args.getInt("srcLayer")
                    val df = args.getInt("dstFrame")
                    val dl = args.getInt("dstLayer")
                    val ok = engine.copyCelTo(sf, sl, df, dl)
                    appendLog(name, "Copied cel F$sf L$sl -> F$df L$dl", ok)
                    textContent("{\"ok\":$ok}")
                }

                "upscale_2x_epx" -> {
                    val ok = engine.upscale2xEpx()
                    appendLog(name, "2x EPX upscale", ok)
                    textContent("{\"ok\":$ok}")
                }

                "convert_color_mode" -> {
                    val modeStr = args.getString("colorMode").lowercase(Locale.US)
                    val modeInt = if (modeStr == "indexed") 1 else 0
                    val ok = engine.convertColorMode(modeInt)
                    appendLog(name, "Color mode -> $modeStr", ok)
                    textContent("{\"ok\":$ok,\"colorMode\":\"$modeStr\"}")
                }

                "replace_color" -> {
                    val fromCol = parseHexColor(args.getString("fromColor"))
                    val toCol = parseHexColor(args.getString("toColor"))
                    val allFrames = args.optBoolean("allFrames", false)
                    val allLayers = args.optBoolean("allLayers", false)
                    val count = engine.replaceColor(fromCol, toCol, allFrames, allLayers)
                    appendLog(name, "Replaced $count px", true)
                    textContent("{\"ok\":true,\"replacedCount\":$count}")
                }

                "update_palette_entry" -> {
                    val idx = args.getInt("index")
                    val col = parseHexColor(args.getString("color"))
                    val ok = engine.updatePaletteEntry(idx, col)
                    appendLog(name, "Palette #$idx -> ${args.getString("color")}", ok)
                    textContent("{\"ok\":$ok}")
                }

                "extract_palette_from_sprite" -> {
                    val maxColors = args.optInt("maxColors", 256)
                    val count = engine.extractPaletteFromSprite(maxColors)
                    appendLog(name, "Extracted $count colors from sprite", count > 0)
                    textContent("{\"ok\":${count > 0},\"extractedCount\":$count}")
                }

                "undo" -> {
                    val ok = engine.undo()
                    appendLog(name, if (ok) "Undid last edit" else "Nothing to undo", true)
                    textContent("{\"ok\":$ok}")
                }

                "redo" -> {
                    val ok = engine.redo()
                    appendLog(name, if (ok) "Redid edit" else "Nothing to redo", true)
                    textContent("{\"ok\":$ok}")
                }

                else -> {
                    appendLog(name, "Unknown tool: $name", false)
                    textContent("Unknown tool: $name", isError = true)
                }
            }
        } catch (e: Exception) {
            appendLog(name, "Error: ${e.message}", false)
            textContent("Tool '$name' failed: ${e.message}", isError = true)
        }
    }

    private fun textContent(text: String, isError: Boolean = false): JSONObject =
        JSONObject()
            .put("isError", isError)
            .put(
                "content",
                JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", text)
                )
            )

    private fun successResponse(id: Any, result: JSONObject): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)
            .toString()

    private fun errorResponse(id: Any, code: Int, message: String): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put(
                "error",
                JSONObject()
                    .put("code", code)
                    .put("message", message)
            )
            .toString()

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        const val SERVER_NAME = "bitnib-android"
        const val DEFAULT_SERVER_VERSION = "0.6.0"

        private fun computeToolsHash(serializedTools: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(serializedTools.toByteArray(StandardCharsets.UTF_8))
            val sb = StringBuilder(12)
            for (i in 0 until 6) {
                val b = digest[i].toInt() and 0xFF
                sb.append(Character.forDigit((b ushr 4) and 0xF, 16))
                sb.append(Character.forDigit(b and 0xF, 16))
            }
            return sb.toString()
        }

        fun parseHexColor(hex: String): Int {
            val clean = hex.trim().removePrefix("#")
            return when (clean.length) {
                6 -> {
                    val rgb = clean.toLong(16).toInt()
                    (0xFF shl 24) or (rgb and 0x00FFFFFF)
                }
                8 -> {
                    // #RRGGBBAA -> Android ARGB 0xAARRGGBB
                    val rgba = clean.toLong(16)
                    val r = ((rgba shr 24) and 0xFF).toInt()
                    val g = ((rgba shr 16) and 0xFF).toInt()
                    val b = ((rgba shr 8) and 0xFF).toInt()
                    val a = (rgba and 0xFF).toInt()
                    (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                else -> 0xFFFFFFFF.toInt()
            }
        }

        private fun toolDef(
            name: String,
            description: String,
            properties: JSONObject = JSONObject(),
            required: List<String> = emptyList()
        ): JSONObject {
            val schema = JSONObject()
                .put("type", "object")
                .put("properties", properties)
            if (required.isNotEmpty()) {
                schema.put("required", JSONArray(required))
            }
            return JSONObject()
                .put("name", name)
                .put("description", description)
                .put("inputSchema", schema)
        }

        private fun prop(type: String, desc: String): JSONObject =
            JSONObject().put("type", type).put("description", desc)

        private fun buildToolsArray(): JSONArray = JSONArray().apply {
            put(toolDef("get_sprite_info", "Returns active sprite dimensions, layers, frames, tags, and palette."))
            put(
                toolDef(
                    "new_sprite",
                    "Creates a new sprite canvas.",
                    JSONObject()
                        .put("width", prop("integer", "Width in pixels (1..2048)"))
                        .put("height", prop("integer", "Height in pixels (1..2048)"))
                        .put("colorMode", prop("string", "rgba or indexed")),
                    listOf("width", "height")
                )
            )
            put(
                toolDef(
                    "draw_pixels",
                    "Draws a batch of pixels onto the active layer and frame.",
                    JSONObject()
                        .put(
                            "pixels",
                            JSONObject()
                                .put("type", "array")
                                .put("description", "Array of {x, y, color} objects (#RRGGBB or #RRGGBBAA)")
                        )
                        .put("symmetryH", prop("boolean", "Mirror horizontally"))
                        .put("symmetryV", prop("boolean", "Mirror vertically"))
                        .put("tiled", prop("boolean", "Wrap coordinates across canvas edges")),
                    listOf("pixels")
                )
            )
            put(
                toolDef(
                    "draw_line",
                    "Draws a Bresenham pixel line on the active cel.",
                    JSONObject()
                        .put("x0", prop("integer", "Start X"))
                        .put("y0", prop("integer", "Start Y"))
                        .put("x1", prop("integer", "End X"))
                        .put("y1", prop("integer", "End Y"))
                        .put("color", prop("string", "Hex color #RRGGBB or #RRGGBBAA"))
                        .put("erase", prop("boolean", "Erase instead of draw")),
                    listOf("x0", "y0", "x1", "y1")
                )
            )
            put(
                toolDef(
                    "draw_rect",
                    "Draws an outlined or filled rectangle on the active cel.",
                    JSONObject()
                        .put("x0", prop("integer", "Corner X0"))
                        .put("y0", prop("integer", "Corner Y0"))
                        .put("x1", prop("integer", "Corner X1"))
                        .put("y1", prop("integer", "Corner Y1"))
                        .put("color", prop("string", "Hex color #RRGGBB or #RRGGBBAA"))
                        .put("filled", prop("boolean", "Fill interior")),
                    listOf("x0", "y0", "x1", "y1")
                )
            )
            put(
                toolDef(
                    "flood_fill",
                    "Flood-fills starting at (x, y) on the active cel.",
                    JSONObject()
                        .put("x", prop("integer", "Seed X"))
                        .put("y", prop("integer", "Seed Y"))
                        .put("color", prop("string", "Hex color"))
                        .put("contiguous", prop("boolean", "Contiguous flood fill (default true)"))
                        .put("tiled", prop("boolean", "Wrap across canvas edges")),
                    listOf("x", "y", "color")
                )
            )
            put(
                toolDef(
                    "apply_outline",
                    "Generates a crisp 1px pixel-art outline around opaque pixels on the active cel.",
                    JSONObject()
                        .put("color", prop("string", "Outline hex color"))
                        .put("eightWay", prop("boolean", "Include diagonal neighbors")),
                    listOf("color")
                )
            )
            put(
                toolDef(
                    "add_layer",
                    "Adds a new layer and makes it active.",
                    JSONObject().put("name", prop("string", "Layer name"))
                )
            )
            put(
                toolDef(
                    "set_layer_visibility",
                    "Shows or hides a layer by index.",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("visible", prop("boolean", "Visibility state")),
                    listOf("layerIndex", "visible")
                )
            )
            put(
                toolDef(
                    "add_frame",
                    "Inserts a new animation frame after the active frame.",
                    JSONObject()
                        .put("durationMs", prop("integer", "Frame duration in milliseconds"))
                        .put("copyActive", prop("boolean", "Duplicate cels from active frame"))
                )
            )
            put(
                toolDef(
                    "set_active_cel",
                    "Selects the active layer and frame index.",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("frameIndex", prop("integer", "Frame index"))
                )
            )
            put(
                toolDef(
                    "set_palette",
                    "Replaces the sprite palette with an array of hex colors.",
                    JSONObject().put("colors", prop("array", "Array of #RRGGBB or #RRGGBBAA strings")),
                    listOf("colors")
                )
            )
            put(
                toolDef(
                    "render_preview",
                    "Renders the sprite frame to a base64 PNG image for visual inspection.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index (defaults to active frame)"))
                        .put("scale", prop("integer", "Nearest-neighbor scale factor (1..16, default 4)"))
                )
            )
            put(
                toolDef(
                    "export_sprite_sheet",
                    "Exports all frames packed into a sprite sheet PNG and Aseprite JSON metadata.",
                    JSONObject().put("columns", prop("integer", "Number of columns (0 = single row)"))
                )
            )
            put(
                toolDef(
                    "export_gif",
                    "Exports all animation frames as an animated GIF89a image (base64).",
                    JSONObject().put("scale", prop("integer", "Nearest-neighbor scale factor (1..8, default 4)"))
                )
            )
            put(
                toolDef(
                    "draw_grid",
                    "Draws an entire pixel grid in one batch from a character palette map and ASCII rows ('.' or space = skip).",
                    JSONObject()
                        .put("originX", prop("integer", "Top-left X (default 0)"))
                        .put("originY", prop("integer", "Top-left Y (default 0)"))
                        .put("palette", prop("object", "Map of single-char keys to #RRGGBB or #RRGGBBAA hex colors"))
                        .put("rows", prop("array", "Array of strings representing pixel rows"))
                        .put("symmetryH", prop("boolean", "Mirror horizontally"))
                        .put("symmetryV", prop("boolean", "Mirror vertically"))
                        .put("tiled", prop("boolean", "Wrap across canvas edges")),
                    listOf("palette", "rows")
                )
            )
            put(
                toolDef(
                    "get_cel_grid",
                    "Returns a compact ASCII character grid + color legend of a sprite frame for non-vision inspection.",
                    JSONObject().put("frameIndex", prop("integer", "Frame index (defaults to active frame)"))
                )
            )
            put(
                toolDef(
                    "draw_image",
                    "Decodes a base64 PNG and blits non-transparent pixels onto the active cel.",
                    JSONObject()
                        .put("base64Png", prop("string", "Base64-encoded PNG image"))
                        .put("x", prop("integer", "Destination X (default 0)"))
                        .put("y", prop("integer", "Destination Y (default 0)")),
                    listOf("base64Png")
                )
            )
            put(
                toolDef(
                    "add_tag",
                    "Creates a named animation tag across a frame range.",
                    JSONObject()
                        .put("name", prop("string", "Tag name (e.g. idle, walk)"))
                        .put("fromFrame", prop("integer", "Start frame index"))
                        .put("toFrame", prop("integer", "End frame index"))
                        .put("direction", prop("integer", "0=forward, 1=reverse, 2=ping-pong")),
                    listOf("name", "fromFrame", "toFrame")
                )
            )
            put(
                toolDef(
                    "set_frame_duration",
                    "Sets the duration in milliseconds for a frame.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index"))
                        .put("durationMs", prop("integer", "Duration in ms (10..60000)")),
                    listOf("frameIndex", "durationMs")
                )
            )
            put(
                toolDef(
                    "link_cel",
                    "Links dstFrame on layerIndex to share pixel data with srcFrame.",
                    JSONObject()
                        .put("srcFrame", prop("integer", "Source frame index"))
                        .put("dstFrame", prop("integer", "Destination frame index"))
                        .put("layerIndex", prop("integer", "Layer index (default 0)")),
                    listOf("srcFrame", "dstFrame")
                )
            )
            put(
                toolDef(
                    "set_layer_blend_mode",
                    "Sets a layer's blend mode (normal, multiply, screen, overlay, darken, lighten, addition).",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("blendMode", prop("string", "Blend mode name")),
                    listOf("layerIndex", "blendMode")
                )
            )
            put(
                toolDef(
                    "set_selection",
                    "Sets (or clears with w<=0) the active rectangular marquee selection.",
                    JSONObject()
                        .put("x", prop("integer", "Selection X"))
                        .put("y", prop("integer", "Selection Y"))
                        .put("w", prop("integer", "Selection width"))
                        .put("h", prop("integer", "Selection height")),
                    listOf("x", "y", "w", "h")
                )
            )
            put(
                toolDef(
                    "flip_selection",
                    "Flips the active selection (or whole cel if none) horizontally or vertically.",
                    JSONObject().put("horizontal", prop("boolean", "true=horizontal, false=vertical"))
                )
            )
            put(
                toolDef(
                    "magic_wand_select",
                    "Creates a pixel-masked selection matching the color at (x, y).",
                    JSONObject()
                        .put("x", prop("integer", "Seed X"))
                        .put("y", prop("integer", "Seed Y"))
                        .put("contiguous", prop("boolean", "Contiguous flood selection (default true)")),
                    listOf("x", "y")
                )
            )
            put(
                toolDef(
                    "lasso_select",
                    "Creates a freehand polygon masked selection from {x, y} vertices.",
                    JSONObject().put(
                        "points",
                        JSONObject()
                            .put("type", "array")
                            .put("description", "Array of {x, y} polygon vertex objects (at least 3)")
                    ),
                    listOf("points")
                )
            )
            put(
                toolDef(
                    "move_layer",
                    "Reorders a layer in the stack by delta (+1 = up, -1 = down).",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("delta", prop("integer", "Stack offset (+1 up, -1 down)")),
                    listOf("layerIndex", "delta")
                )
            )
            put(
                toolDef(
                    "duplicate_layer",
                    "Duplicates a layer and all of its frame cels.",
                    JSONObject().put("layerIndex", prop("integer", "Layer index to duplicate")),
                    listOf("layerIndex")
                )
            )
            put(
                toolDef(
                    "merge_layer_down",
                    "Composites a layer onto the layer below it and removes the upper layer.",
                    JSONObject().put("layerIndex", prop("integer", "Upper layer index (> 0)")),
                    listOf("layerIndex")
                )
            )
            put(
                toolDef(
                    "delete_layer",
                    "Deletes a layer by index (if more than one layer exists).",
                    JSONObject().put("layerIndex", prop("integer", "Layer index")),
                    listOf("layerIndex")
                )
            )
            put(
                toolDef(
                    "rename_layer",
                    "Renames a layer by index.",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("name", prop("string", "New non-empty layer name")),
                    listOf("layerIndex", "name")
                )
            )
            put(
                toolDef(
                    "set_layer_locked",
                    "Locks or unlocks a layer to prevent accidental edits.",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index"))
                        .put("locked", prop("boolean", "true=lock, false=unlock")),
                    listOf("layerIndex", "locked")
                )
            )
            put(
                toolDef(
                    "add_group_layer",
                    "Creates a folder/group layer for hierarchical layer organization.",
                    JSONObject().put("name", prop("string", "Optional group name")),
                    emptyList()
                )
            )
            put(
                toolDef(
                    "set_layer_parent",
                    "Nests a layer into a group layer or ungroups it to top level (-1).",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Layer index to move"))
                        .put("parentGroupIndex", prop("integer", "Target group layer index, or -1 to ungroup")),
                    listOf("layerIndex", "parentGroupIndex")
                )
            )
            put(
                toolDef(
                    "set_layer_collapsed",
                    "Collapses or expands a group layer in the timeline tree.",
                    JSONObject()
                        .put("layerIndex", prop("integer", "Group layer index"))
                        .put("collapsed", prop("boolean", "true=collapse, false=expand")),
                    listOf("layerIndex", "collapsed")
                )
            )
            put(
                toolDef(
                    "delete_frame",
                    "Deletes an animation frame by index (if more than one frame exists).",
                    JSONObject().put("frameIndex", prop("integer", "Frame index")),
                    listOf("frameIndex")
                )
            )
            put(
                toolDef(
                    "clear_cel",
                    "Clears all pixel or link data from a cel at (frameIndex, layerIndex).",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index"))
                        .put("layerIndex", prop("integer", "Layer index")),
                    listOf("frameIndex", "layerIndex")
                )
            )
            put(
                toolDef(
                    "unlink_cel",
                    "Converts a linked cel at (frameIndex, layerIndex) into an independent editable cel.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index"))
                        .put("layerIndex", prop("integer", "Layer index")),
                    listOf("frameIndex", "layerIndex")
                )
            )
            put(
                toolDef(
                    "resize_canvas",
                    "Resizes the sprite canvas to width x height (1..2048) around an anchor (-1=left/top, 0=center, 1=right/bottom).",
                    JSONObject()
                        .put("width", prop("integer", "New canvas width (1..2048)"))
                        .put("height", prop("integer", "New canvas height (1..2048)"))
                        .put("anchorX", prop("integer", "Horizontal anchor: -1=left, 0=center, 1=right (default -1)"))
                        .put("anchorY", prop("integer", "Vertical anchor: -1=top, 0=center, 1=bottom (default -1)")),
                    listOf("width", "height")
                )
            )
            put(toolDef("crop_to_selection", "Crops the entire sprite canvas cleanly to the active selection bounds."))
            put(toolDef("trim_canvas", "Auto-trims fully transparent outer borders across all frames and layers."))
            put(
                toolDef(
                    "move_frame",
                    "Reorders an animation frame left (-1) or right (+1) while preserving linked cels.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index to move"))
                        .put("delta", prop("integer", "Offset (-1 left, +1 right, or step count)")),
                    listOf("frameIndex", "delta")
                )
            )
            put(
                toolDef(
                    "copy_cel",
                    "Copies cel pixels unlinked from (srcFrame, srcLayer) to (dstFrame, dstLayer).",
                    JSONObject()
                        .put("srcFrame", prop("integer", "Source frame index"))
                        .put("srcLayer", prop("integer", "Source layer index"))
                        .put("dstFrame", prop("integer", "Destination frame index"))
                        .put("dstLayer", prop("integer", "Destination layer index")),
                    listOf("srcFrame", "srcLayer", "dstFrame", "dstLayer")
                )
            )
            put(toolDef("upscale_2x_epx", "Upscales the entire sprite 2x using crisp EPX pixel-art scaling."))
            put(
                toolDef(
                    "convert_color_mode",
                    "Converts the sprite color mode between 'rgba' and 'indexed'.",
                    JSONObject().put("colorMode", prop("string", "'rgba' or 'indexed'")),
                    listOf("colorMode")
                )
            )
            put(
                toolDef(
                    "replace_color",
                    "Replaces matching pixels of fromColor with toColor on active cel or whole sprite.",
                    JSONObject()
                        .put("fromColor", prop("string", "Source hex color #RRGGBB or #RRGGBBAA"))
                        .put("toColor", prop("string", "Target hex color #RRGGBB or #RRGGBBAA"))
                        .put("allFrames", prop("boolean", "Apply across all frames (default false)"))
                        .put("allLayers", prop("boolean", "Apply across all unlocked layers (default false)")),
                    listOf("fromColor", "toColor")
                )
            )
            put(
                toolDef(
                    "update_palette_entry",
                    "Updates a palette entry at index (live-recolors matching pixels in Indexed mode).",
                    JSONObject()
                        .put("index", prop("integer", "Palette index"))
                        .put("color", prop("string", "New hex color #RRGGBB or #RRGGBBAA")),
                    listOf("index", "color")
                )
            )
            put(
                toolDef(
                    "extract_palette_from_sprite",
                    "Extracts unique opaque colors from the sprite into its palette (and remaps indices in Indexed mode).",
                    JSONObject().put("maxColors", prop("integer", "Max colors to extract (1..256, default 256)")),
                    emptyList()
                )
            )
            put(toolDef("undo", "Undoes the most recent edit."))
            put(toolDef("redo", "Redoes the most recently undone edit."))
        }
    }
}
