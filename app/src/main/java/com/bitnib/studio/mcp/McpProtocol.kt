package com.bitnib.studio.mcp

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.storage.DecodedImage
import com.bitnib.studio.storage.StorageExporter
import com.bitnib.studio.storage.TilesetExporter
import com.bitnib.studio.voxel.VoxelMaterial
import com.bitnib.studio.voxel.VoxelMaterialType
import com.bitnib.studio.voxel.engine.VoxelCellEdit
import com.bitnib.studio.voxel.engine.VoxelCommandTarget
import com.bitnib.studio.voxel.render.ShaderModConfig
import com.bitnib.studio.voxel.render.ShaderPreset
import com.bitnib.studio.voxel.render.ShadowQuality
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
 *
 * [voxelEngine] is optional so existing 2D-only call sites and the 2D unit tests
 * keep working unchanged; the app bridge passes the native voxel engine and the
 * `voxel_*` tools light up.
 */
class McpProtocol(
    private val engine: SpriteCommandTarget,
    private val serverVersion: String = DEFAULT_SERVER_VERSION,
    private val voxelEngine: VoxelCommandTarget? = null,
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
            .put("resourceCount", 4)
            .put("promptCount", 4)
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
        "Bitnib v$serverVersion ($toolCount tools, 4 resources, 4 prompts, hash $toolsHash) is live on device. " +
            "Always inspect available tools via `tools/list` (or `GET /tools`), resources via `resources/list`, and templates via `prompts/list`. " +
            "Recommended 2D workflow: 1) Read `bitnib://sprite/info` or call `get_sprite_info`. " +
            "2) Prefer `draw_grid`, `draw_image`, or `batch_calls` (transactional multi-step edits in 1 HTTP call & 1 Undo step). " +
            "3) Visually verify results with `export_png` / `render_preview` / `export_gif`. " +
            "3D workflow: `voxel_get_info` to inspect the volume, then sculpt with `voxel_set_voxels` / `voxel_box` / " +
            "`voxel_line` / `voxel_carve` / `voxel_fill`, paint with `voxel_set_material`, relight with `voxel_set_shader`, " +
            "verify with `voxel_render_png` / `voxel_render_turntable_gif`, and ship with `voxel_export_vox` / `voxel_export_glb`."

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
                        JSONObject()
                            .put("tools", JSONObject().put("listChanged", false))
                            .put(
                                "resources",
                                JSONObject().put("subscribe", false).put("listChanged", false)
                            )
                            .put("prompts", JSONObject().put("listChanged", false))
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

            "resources/list" -> successResponse(id, handleResourcesList())

            "resources/read" -> {
                val uri = params.optString("uri", "")
                if (uri.isBlank()) {
                    errorResponse(id, -32602, "Invalid params: missing resource uri")
                } else {
                    val res = handleResourcesRead(uri)
                    if (res == null) {
                        errorResponse(id, -32602, "Unknown resource URI: $uri")
                    } else {
                        successResponse(id, res)
                    }
                }
            }

            "prompts/list" -> successResponse(id, handlePromptsList())

            "prompts/get" -> {
                val promptName = params.optString("name", "")
                val promptArgs = params.optJSONObject("arguments") ?: JSONObject()
                if (promptName.isBlank()) {
                    errorResponse(id, -32602, "Invalid params: missing prompt name")
                } else {
                    val res = handlePromptsGet(promptName, promptArgs)
                    if (res == null) {
                        errorResponse(id, -32602, "Unknown prompt: $promptName")
                    } else {
                        successResponse(id, res)
                    }
                }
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
                    val scale = args.optInt("scale", 1).coerceIn(1, 8)
                    val sheet = StorageExporter.buildSpriteSheet(engine, cols, scale)
                    val b64 = Base64.getEncoder().encodeToString(sheet.pngBytes)
                    appendLog(name, "Exported sheet ${sheet.sheetWidth}x${sheet.sheetHeight} (${scale}x)", true)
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

                "draw_text" -> {
                    val x = args.optInt("x", 0)
                    val y = args.optInt("y", 0)
                    val text = args.getString("text")
                    val col = parseHexColor(args.optString("color", "#FFFFFFFF"))
                    val scale = args.optInt("scale", 1).coerceIn(1, 8)
                    val spacing = args.optInt("spacing", 1).coerceIn(0, 8)
                    val drawn = engine.drawText(x, y, text, col, scale, spacing)
                    appendLog(name, "Text '$text' ($drawn px)", drawn > 0)
                    textContent("{\"ok\":${drawn > 0},\"pixelsDrawn\":$drawn}")
                }

                "dither_gradient" -> {
                    val colA = parseHexColor(args.getString("colorA"))
                    val colB = parseHexColor(args.getString("colorB"))
                    val dirStr = args.optString("direction", "vertical").lowercase(Locale.US)
                    val dirId = when (dirStr) {
                        "horizontal", "horiz", "h" -> 1
                        "diagonal", "diag", "d" -> 2
                        "radial", "r" -> 3
                        else -> 0
                    }
                    val patStr = args.optString("pattern", "bayer4").lowercase(Locale.US)
                    val patId = when (patStr) {
                        "bayer2", "2x2" -> 0
                        "smooth", "linear" -> 2
                        else -> 1
                    }
                    val ok = engine.ditherGradient(colA, colB, dirId, patId)
                    appendLog(name, "Dither gradient ($dirStr, $patStr)", ok)
                    textContent("{\"ok\":$ok}")
                }

                "adjust_hsb" -> {
                    val hue = args.optDouble("hueShiftDeg", 0.0).toFloat()
                    val sat = args.optDouble("satDelta", 0.0).toFloat()
                    val valD = args.optDouble("valDelta", 0.0).toFloat()
                    val allF = args.optBoolean("allFrames", false)
                    val allL = args.optBoolean("allLayers", false)
                    val touched = engine.adjustHsb(hue, sat, valD, allF, allL)
                    appendLog(name, "Adjusted HSB ($touched px)", true)
                    textContent("{\"ok\":true,\"pixelsAdjusted\":$touched}")
                }

                "export_tileset" -> {
                    val info = engine.getSpriteInfo()
                    val frameIdx = args.optInt("frameIndex", info.activeFrame)
                    val tw = args.optInt("tileWidth", 16).coerceIn(1, 256)
                    val th = args.optInt("tileHeight", 16).coerceIn(1, 256)
                    val skipEmpty = args.optBoolean("skipEmpty", true)
                    val maxCols = args.optInt("columns", 0).coerceAtLeast(0)
                    val scale = args.optInt("scale", 1).coerceIn(1, 8)
                    val abgr = engine.getCompositeRgba(frameIdx, onionMode = 0)
                    val res = TilesetExporter.slicePixels(
                        abgrPixels = abgr,
                        spriteW = info.width,
                        spriteH = info.height,
                        tileW = tw,
                        tileH = th,
                        skipEmpty = skipEmpty,
                        maxCols = maxCols
                    )
                    val pngBytes = pngEncoder(res.tilesetAbgr, res.tilesetWidth, res.tilesetHeight, scale)
                    val b64 = Base64.getEncoder().encodeToString(pngBytes)
                    val tmjJson = TilesetExporter.buildTiledJson(res, "tileset.png", scale)
                    appendLog(name, "Tileset ${res.uniqueTiles.size} tiles (${tw}x${th})", true)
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
                                        .put("text", tmjJson)
                                )
                        )
                }

                "export_png" -> {
                    val info = engine.getSpriteInfo()
                    val frameIdx = args.optInt("frameIndex", info.activeFrame)
                    val scale = args.optInt("scale", 4).coerceIn(1, 8)
                    val pixels = engine.getCompositeRgba(frameIdx, onionMode = 0)
                    val pngBytes = pngEncoder(pixels, info.width, info.height, scale)
                    val b64 = Base64.getEncoder().encodeToString(pngBytes)
                    appendLog(name, "Exported PNG F$frameIdx (${info.width * scale}x${info.height * scale})", true)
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
                                            "Exported frame $frameIdx (${info.width * scale}x${info.height * scale} px, scale ${scale}x)"
                                        )
                                )
                        )
                }

                "batch_calls" -> executeBatchCalls(args)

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

                else -> if (name.startsWith("voxel_")) {
                    executeVoxelTool(name, args)
                } else {
                    appendLog(name, "Unknown tool: $name", false)
                    textContent("Unknown tool: $name", isError = true)
                }
            }
        } catch (e: Exception) {
            appendLog(name, "Error: ${e.message}", false)
            textContent("Tool '$name' failed: ${e.message}", isError = true)
        }
    }

    // ---- Voxel tools -------------------------------------------------------

    /**
     * Bitnib Voxel tool family. Every mutation goes through [VoxelCommandTarget],
     * so these run identically against the native engine and a JVM test fake.
     */
    private fun executeVoxelTool(name: String, args: JSONObject): JSONObject {
        val voxel = voxelEngine
            ?: return textContent(
                "Voxel engine is not attached to this session (3D mode unavailable)",
                isError = true
            )
        return try {
            when (name) {
                "voxel_new" -> {
                    val width = args.optInt("width", 32).coerceIn(1, 128)
                    val height = args.optInt("height", 32).coerceIn(1, 128)
                    val depth = args.optInt("depth", 32).coerceIn(1, 128)
                    val preset = args.optString("preset", "mascot").lowercase()
                    val ok = voxel.createVolume(width, height, depth, preset)
                    appendLog(name, "New volume ${width}x${height}x${depth} ($preset)", ok)
                    textContent(
                        JSONObject()
                            .put("ok", ok)
                            .put("width", width)
                            .put("height", height)
                            .put("depth", depth)
                            .put("preset", preset)
                            .toString()
                    )
                }

                "voxel_get_info" -> {
                    appendLog(name, "Inspected voxel volume", true)
                    textContent(voxel.infoJson())
                }

                "voxel_set_voxels" -> {
                    val cells = parseVoxelCells(args, defaultSlot = args.optInt("slot", 1))
                    val changed = voxel.setCells(cells)
                    appendLog(name, "Set $changed/${cells.size} voxels (1 Undo step)", true)
                    textContent(
                        JSONObject()
                            .put("ok", true)
                            .put("changed", changed)
                            .put("requested", cells.size)
                            .put("undoSteps", 1)
                            .toString()
                    )
                }

                "voxel_box" -> {
                    val slot = args.optInt("slot", 1).coerceIn(1, 255)
                    val filled = args.optBoolean("filled", true)
                    val changed = voxel.boxRegion(
                        args.optInt("x0", 0), args.optInt("y0", 0), args.optInt("z0", 0),
                        args.optInt("x1", 0), args.optInt("y1", 0), args.optInt("z1", 0),
                        slot, filled
                    )
                    appendLog(name, "Box placed ($changed voxels)", true)
                    textContent(
                        JSONObject()
                            .put("ok", changed > 0)
                            .put("changed", changed)
                            .put("slot", slot)
                            .put("filled", filled)
                            .toString()
                    )
                }

                "voxel_line" -> {
                    val slot = args.optInt("slot", 1).coerceIn(1, 255)
                    val changed = voxel.lineRun(
                        args.optInt("x0", 0), args.optInt("y0", 0), args.optInt("z0", 0),
                        args.optInt("x1", 0), args.optInt("y1", 0), args.optInt("z1", 0),
                        slot
                    )
                    appendLog(name, "Line drawn ($changed voxels)", true)
                    textContent(
                        JSONObject()
                            .put("ok", changed > 0)
                            .put("changed", changed)
                            .put("slot", slot)
                            .toString()
                    )
                }

                "voxel_carve" -> {
                    val explicit = parseVoxelCells(args, defaultSlot = 0)
                    val cells = if (explicit.isNotEmpty()) explicit else expandBoxCells(args)
                    val changed = voxel.carveCells(cells)
                    appendLog(name, "Carved $changed/${cells.size} voxels (1 Undo step)", true)
                    textContent(
                        JSONObject()
                            .put("ok", true)
                            .put("changed", changed)
                            .put("requested", cells.size)
                            .put("undoSteps", 1)
                            .toString()
                    )
                }

                "voxel_fill" -> {
                    val slot = args.optInt("slot", 1).coerceIn(1, 255)
                    val changed = voxel.floodFillRegion(
                        args.optInt("x", 0),
                        args.optInt("y", 0),
                        args.optInt("z", 0),
                        slot
                    )
                    appendLog(name, "Flood filled $changed voxels", true)
                    textContent(
                        JSONObject()
                            .put("ok", true)
                            .put("changed", changed)
                            .put("slot", slot)
                            .toString()
                    )
                }

                "voxel_set_material" -> {
                    val slot = args.optInt("slot", -1)
                    if (slot <= 0 || slot >= 256) {
                        textContent("slot must be 1..255", isError = true)
                    } else {
                        val current = voxel.material(slot)
                        val color = args.optString("color", "")
                        val typeName = args.optString("type", "")
                        val parsedColor = if (color.isNotBlank()) parseVoxelColor(color) else null
                        val material = current.copy(
                            colorArgb = parsedColor ?: current.colorArgb,
                            type = materialTypeFromName(typeName) ?: current.type,
                            roughness = args.optFloatOr("roughness", current.roughness).coerceIn(0f, 1f),
                            metallic = args.optFloatOr("metallic", current.metallic).coerceIn(0f, 1f),
                            emission = args.optFloatOr("emission", current.emission).coerceIn(0f, 8f),
                            opacity = args.optFloatOr("opacity", current.opacity).coerceIn(0f, 1f),
                            ior = args.optFloatOr("ior", current.ior).coerceIn(1f, 3f)
                        )
                        val ok = voxel.setMaterial(slot, material)
                        appendLog(name, "Material #$slot ${material.type.name.lowercase()}", ok)
                        textContent(
                            JSONObject()
                                .put("ok", ok)
                                .put("slot", slot)
                                .put("type", material.type.name.lowercase())
                                .put("color", String.format(Locale.US, "#%08X", material.colorArgb))
                                .put("roughness", material.roughness.toDouble())
                                .put("metallic", material.metallic.toDouble())
                                .put("emission", material.emission.toDouble())
                                .put("opacity", material.opacity.toDouble())
                                .put("ior", material.ior.toDouble())
                                .toString()
                        )
                    }
                }

                "voxel_set_shader" -> {
                    var config = voxel.shaderConfig()
                    ShaderPreset.fromWireName(args.optString("preset", ""))?.let { preset ->
                        config = config.withPreset(preset)
                    }
                    if (args.has("shadows")) {
                        val quality = shadowQualityFromName(args.optString("shadows", ""))
                        if (quality != null) config = config.withShadowQuality(quality)
                    }
                    if (args.has("ao")) config = config.withAo(args.optBoolean("ao"))
                    if (args.has("bloom")) config = config.withBloom(args.optBoolean("bloom"))
                    if (args.has("water_fx")) config = config.withWaterGlassFx(args.optBoolean("water_fx"))
                    if (args.has("sky_fog")) config = config.withSkyAndFog(args.optBoolean("sky_fog"))
                    if (args.has("sun_elevation")) {
                        config = config.withSunElevation(args.optDouble("sun_elevation").toFloat())
                    }
                    if (args.has("sun_azimuth")) {
                        config = config.withSunAzimuth(args.optDouble("sun_azimuth").toFloat())
                    }
                    if (args.has("exposure")) {
                        config = config.withExposure(args.optDouble("exposure").toFloat())
                    }
                    if (args.has("projection")) {
                        config = config.withOrthographic(
                            args.optString("projection").equals("ortho", ignoreCase = true)
                        )
                    }
                    val applied = voxel.applyShader(config)
                    appendLog(name, "Shader ${applied.preset.wireName}", true)
                    textContent(shaderJson(applied).toString())
                }

                "voxel_from_2d" -> {
                    val sprite = engine.getSpriteInfo()
                    val mode = args.optString("mode", "extrude").lowercase()
                    val layerStack = mode == "layer_stack"
                    val depth = args.optInt("depth", 4).coerceIn(1, 16)
                    val upright = args.optBoolean("upright", true)
                    val frameCount = if (layerStack) sprite.frameCount.coerceAtLeast(1) else 1
                    val frames = ArrayList<IntArray>(frameCount)
                    var readError = false
                    for (index in 0 until frameCount) {
                        val frame = if (layerStack) index else sprite.activeFrame
                        val pixels = runCatching { engine.getCompositeRgba(frame, 0) }.getOrNull()
                        if (pixels == null) {
                            readError = true
                            break
                        }
                        frames.add(pixels)
                    }
                    if (readError) {
                        textContent("Could not read the active 2D sprite", isError = true)
                    } else {
                        val changed = voxel.extrude2D(
                            frames, sprite.width, sprite.height, layerStack, depth, upright
                        )
                        appendLog(name, "2D->3D $mode ($changed voxels)", true)
                        textContent(
                            JSONObject()
                                .put("ok", changed > 0)
                                .put("changed", changed)
                                .put("mode", if (layerStack) "layer_stack" else "extrude")
                                .put("depth", depth)
                                .put("upright", upright)
                                .put("srcWidth", sprite.width)
                                .put("srcHeight", sprite.height)
                                .toString()
                        )
                    }
                }

                "voxel_export_vox" -> {
                    val bytes = voxel.exportVox()
                    val base64 = Base64.getEncoder().encodeToString(bytes)
                    appendLog(name, "Exported .vox (${bytes.size} bytes)", bytes.isNotEmpty())
                    textContent(
                        JSONObject()
                            .put("ok", bytes.isNotEmpty())
                            .put("format", "vox")
                            .put("byteSize", bytes.size)
                            .put("base64", base64)
                            .toString()
                    )
                }

                "voxel_export_glb" -> {
                    val result = voxel.exportGlb()
                    val base64 = Base64.getEncoder().encodeToString(result.bytes)
                    appendLog(
                        name,
                        "Exported .glb (${result.triangleCount} tris, ${result.materialCount} mats)",
                        result.bytes.isNotEmpty()
                    )
                    textContent(
                        JSONObject()
                            .put("ok", result.bytes.isNotEmpty())
                            .put("format", "glb")
                            .put("byteSize", result.bytes.size)
                            .put("triangleCount", result.triangleCount)
                            .put("materialCount", result.materialCount)
                            .put("vertexCount", result.vertexCount)
                            .put("base64", base64)
                            .toString()
                    )
                }

                "voxel_render_png" -> {
                    val width = args.optInt("width", 720).coerceIn(64, 2048)
                    val height = args.optInt("height", 720).coerceIn(64, 2048)
                    val transparent = args.optBoolean("transparent", false)
                    val yaw = if (args.has("yaw")) args.optDouble("yaw").toFloat() else Float.NaN
                    val pitch = if (args.has("pitch")) args.optDouble("pitch").toFloat() else Float.NaN
                    val pixels = voxel.renderPng(width, height, transparent, yaw, pitch)
                    if (pixels == null) {
                        appendLog(name, "No live GL viewport", false)
                        textContent(
                            "Voxel render needs the live 3D viewport; open 3D mode and retry",
                            isError = true
                        )
                    } else {
                        val png = pngEncoder(pixels, width, height, 1)
                        val base64 = Base64.getEncoder().encodeToString(png)
                        appendLog(name, "Rendered voxel PNG ${width}x$height", true)
                        imageContent(
                            base64 = base64,
                            mimeType = "image/png",
                            caption = "Rendered voxel frame ${width}x$height (${png.size} bytes)"
                        )
                    }
                }

                "voxel_render_turntable_gif" -> {
                    val frames = args.optInt("frames", 24).coerceIn(2, 120)
                    val fps = args.optInt("fps", 12).coerceIn(1, 60)
                    val size = args.optInt("size", 360).coerceIn(64, 1024)
                    val gif = voxel.renderTurntableGif(frames, fps, size)
                    if (gif == null) {
                        appendLog(name, "No live GL viewport", false)
                        textContent(
                            "Turntable render needs the live 3D viewport; open 3D mode and retry",
                            isError = true
                        )
                    } else {
                        val base64 = Base64.getEncoder().encodeToString(gif)
                        appendLog(name, "Rendered turntable $frames frames", true)
                        imageContent(
                            base64 = base64,
                            mimeType = "image/gif",
                            caption = "Turntable GIF ${size}x$size, $frames frames @ $fps fps " +
                                "(${gif.size} bytes, ${frames * 1000 / fps} ms loop)"
                        )
                    }
                }

                else -> {
                    appendLog(name, "Unknown voxel tool: $name", false)
                    textContent("Unknown voxel tool: $name", isError = true)
                }
            }
        } catch (e: Exception) {
            appendLog(name, "Error: ${e.message}", false)
            textContent("Voxel tool '$name' failed: ${e.message}", isError = true)
        }
    }

    private fun shaderJson(config: ShaderModConfig): JSONObject =
        JSONObject()
            .put("ok", true)
            .put("preset", config.preset.wireName)
            .put("shadows", config.shadows.name.lowercase())
            .put("ao", config.aoEnabled)
            .put("bloom", config.bloom)
            .put("water_fx", config.waterGlassFx)
            .put("sky_fog", config.skyAndFog)
            .put("sun_elevation", config.sunElevationDeg.toDouble())
            .put("sun_azimuth", config.sunAzimuthDeg.toDouble())
            .put("exposure", config.exposureEv.toDouble())
            .put("projection", if (config.orthographic) "ortho" else "persp")

    /**
     * Voxel material colours follow the Blender/Unity convention: `#RRGGBB` or
     * `#AARRGGBB` (alpha first), unlike the 2D sprite tools' `#RRGGBBAA`.
     */
    private fun parseVoxelColor(hex: String): Int? = runCatching {
        val clean = hex.trim().removePrefix("#")
        when (clean.length) {
            6 -> (0xFF shl 24) or clean.toLong(16).toInt()
            8 -> clean.toLong(16).toInt()
            else -> null
        }
    }.getOrNull()

    private fun materialTypeFromName(name: String): VoxelMaterialType? = when (name.trim().lowercase()) {        "matte", "diffuse" -> VoxelMaterialType.MATTE
        "metal", "metallic" -> VoxelMaterialType.METAL
        "glass" -> VoxelMaterialType.GLASS
        "water" -> VoxelMaterialType.WATER
        "emissive", "emit" -> VoxelMaterialType.EMISSIVE
        else -> null
    }

    private fun shadowQualityFromName(name: String): ShadowQuality? {
        val clean = name.trim().lowercase()
        return ShadowQuality.entries.firstOrNull {
            it.name.lowercase() == clean || it.label.lowercase() == clean
        }
    }

    /**
     * Reads `{x, y, z, slot}` objects. A missing array yields an empty list so
     * `voxel_carve` can fall back to its box-range form.
     */
    private fun parseVoxelCells(args: JSONObject, defaultSlot: Int): List<VoxelCellEdit> {
        val array = args.optJSONArray("voxels") ?: return emptyList()
        val cells = ArrayList<VoxelCellEdit>(minOf(array.length(), MAX_VOXEL_CELLS))
        for (index in 0 until array.length()) {
            if (cells.size >= MAX_VOXEL_CELLS) break
            val item = array.optJSONObject(index) ?: continue
            if (!item.has("x") || !item.has("y") || !item.has("z")) continue
            val slot = if (item.has("slot")) item.optInt("slot", defaultSlot) else defaultSlot
            cells.add(
                VoxelCellEdit(
                    x = item.optInt("x", 0),
                    y = item.optInt("y", 0),
                    z = item.optInt("z", 0),
                    slot = slot.coerceIn(0, 255)
                )
            )
        }
        return cells
    }

    /** Expands `x0..z1` into cell edits for `voxel_carve`'s box form. */
    private fun expandBoxCells(args: JSONObject): List<VoxelCellEdit> {
        if (!args.has("x0") || !args.has("x1")) return emptyList()
        val x0 = minOf(args.optInt("x0"), args.optInt("x1"))
        val x1 = maxOf(args.optInt("x0"), args.optInt("x1"))
        val y0 = minOf(args.optInt("y0"), args.optInt("y1"))
        val y1 = maxOf(args.optInt("y0"), args.optInt("y1"))
        val z0 = minOf(args.optInt("z0"), args.optInt("z1"))
        val z1 = maxOf(args.optInt("z0"), args.optInt("z1"))
        val span = (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong() * (z1 - z0 + 1).toLong()
        if (span <= 0 || span > MAX_VOXEL_CELLS) return emptyList()
        val cells = ArrayList<VoxelCellEdit>(span.toInt())
        for (z in z0..z1) {
            for (y in y0..y1) {
                for (x in x0..x1) cells.add(VoxelCellEdit(x, y, z))
            }
        }
        return cells
    }

    private fun imageContent(base64: String, mimeType: String, caption: String): JSONObject =
        JSONObject()
            .put("isError", false)
            .put(
                "content",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "image")
                            .put("data", base64)
                            .put("mimeType", mimeType)
                    )
                    .put(JSONObject().put("type", "text").put("text", caption))
            )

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

    private fun executeBatchCalls(args: JSONObject): JSONObject {
        val calls = args.optJSONArray("calls")
            ?: return textContent("Missing 'calls' array", isError = true)
        val stopOnError = args.optBoolean("stopOnError", true)
        val total = minOf(calls.length(), 64)
        val results = JSONArray()
        var executed = 0
        var anyError = false

        engine.beginTransaction()
        try {
            for (i in 0 until total) {
                val item = calls.optJSONObject(i) ?: JSONObject()
                val subName = item.optString("name", "")
                val subArgs = item.optJSONObject("arguments") ?: JSONObject()
                val res = if (subName == "batch_calls") {
                    textContent("Nested batch_calls is not allowed", isError = true)
                } else if (subName.isBlank()) {
                    textContent("Missing tool name at index $i", isError = true)
                } else {
                    executeTool(subName, subArgs)
                }
                val isErr = res.optBoolean("isError", false)
                val firstText = res.optJSONArray("content")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    .orEmpty()
                results.put(
                    JSONObject()
                        .put("index", i)
                        .put("name", subName)
                        .put("isError", isErr)
                        .put("summary", firstText.take(240))
                )
                executed++
                if (isErr) {
                    anyError = true
                    if (stopOnError) break
                }
            }
        } finally {
            engine.endTransaction()
        }

        appendLog("batch_calls", "Executed $executed/$total steps (1 Undo txn)", !anyError)
        val summary = JSONObject()
            .put("ok", !anyError)
            .put("executed", executed)
            .put("total", total)
            .put("results", results)
            .toString()
        return textContent(summary, isError = anyError && stopOnError)
    }

    private fun handleResourcesList(): JSONObject {
        val list = JSONArray()
            .put(
                JSONObject()
                    .put("uri", "bitnib://sprite/info")
                    .put("name", "Active Sprite Info")
                    .put("description", "Live dimensions, colorMode, active layer/frame, layers, cels, frames, and palette JSON.")
                    .put("mimeType", "application/json")
            )
            .put(
                JSONObject()
                    .put("uri", "bitnib://sprite/palette")
                    .put("name", "Active Sprite Palette")
                    .put("description", "Current sprite palette hex array and color mode.")
                    .put("mimeType", "application/json")
            )
            .put(
                JSONObject()
                    .put("uri", "bitnib://sprite/preview.png")
                    .put("name", "Active Frame Preview PNG")
                    .put("description", "Nearest-neighbor 4x rendered PNG of the active frame.")
                    .put("mimeType", "image/png")
            )
            .put(
                JSONObject()
                    .put("uri", "bitnib://server/tools")
                    .put("name", "Bitnib Live MCP Catalog")
                    .put("description", "Live tool schemas, count, server version, and toolsHash.")
                    .put("mimeType", "application/json")
            )
        return JSONObject().put("resources", list)
    }

    private fun handleResourcesRead(uri: String): JSONObject? {
        val contentItem = when (uri) {
            "bitnib://sprite/info" -> JSONObject()
                .put("uri", uri)
                .put("mimeType", "application/json")
                .put("text", engine.getSpriteInfoJson())

            "bitnib://sprite/palette" -> {
                val info = engine.getSpriteInfo()
                val palObj = JSONObject()
                    .put("colorMode", info.colorMode)
                    .put("count", info.paletteHex.size)
                    .put("colors", JSONArray(info.paletteHex))
                JSONObject()
                    .put("uri", uri)
                    .put("mimeType", "application/json")
                    .put("text", palObj.toString())
            }

            "bitnib://sprite/preview.png" -> {
                val info = engine.getSpriteInfo()
                val px = engine.getCompositeRgba(info.activeFrame, onionMode = 0)
                val png = pngEncoder(px, info.width, info.height, 4)
                val b64 = Base64.getEncoder().encodeToString(png)
                JSONObject()
                    .put("uri", uri)
                    .put("mimeType", "image/png")
                    .put("blob", b64)
            }

            "bitnib://server/tools" -> JSONObject()
                .put("uri", uri)
                .put("mimeType", "application/json")
                .put("text", getToolsJson())

            else -> return null
        }
        appendLog("resources/read", uri, true)
        return JSONObject().put("contents", JSONArray().put(contentItem))
    }

    private fun handlePromptsList(): JSONObject {
        fun arg(name: String, desc: String, required: Boolean = false) =
            JSONObject().put("name", name).put("description", desc).put("required", required)

        fun prompt(name: String, desc: String, args: JSONArray) =
            JSONObject().put("name", name).put("description", desc).put("arguments", args)

        val prompts = JSONArray()
            .put(
                prompt(
                    "walk_cycle",
                    "Generate a crisp multi-frame pixel-art walk cycle animation using batch_calls and draw_grid.",
                    JSONArray()
                        .put(arg("subject", "Character or creature to animate", true))
                        .put(arg("size", "Canvas size in pixels (e.g. 32)"))
                        .put(arg("frames", "Number of frames (e.g. 4 or 6)"))
                )
            )
            .put(
                prompt(
                    "idle_bounce",
                    "Create a subtle breathing/squish idle pixel-art animation loop with tags.",
                    JSONArray()
                        .put(arg("subject", "Character or prop to animate", true))
                        .put(arg("size", "Canvas size in pixels (e.g. 32)"))
                )
            )
            .put(
                prompt(
                    "seamless_tile",
                    "Author a seamless wrap-around pixel-art game tile and slice/export it.",
                    JSONArray()
                        .put(arg("material", "Tile material (e.g. grass, cobblestone, water)", true))
                        .put(arg("size", "Tile size in pixels (e.g. 16 or 32)"))
                )
            )
            .put(
                prompt(
                    "pixel_icon",
                    "Design a crisp 16x16 or 32x32 RPG/UI pixel icon with clean shading and 1px outline.",
                    JSONArray()
                        .put(arg("subject", "Icon subject (e.g. health potion, iron sword)", true))
                        .put(arg("size", "Icon size in pixels (e.g. 16 or 32)"))
                )
            )
        return JSONObject().put("prompts", prompts)
    }

    private fun handlePromptsGet(name: String, args: JSONObject): JSONObject? {
        val subject = args.optString("subject", "").ifBlank {
            args.optString("material", "pixel knight")
        }
        val size = args.optString("size", "32").ifBlank { "32" }
        val frames = args.optString("frames", "4").ifBlank { "4" }

        val instructionText = when (name) {
            "walk_cycle" ->
                "Create a ${size}x${size} $frames-frame walk cycle of '$subject' in Bitnib. " +
                    "Use `batch_calls` to execute `new_sprite`, `set_palette` (hue-shifted ramp), `draw_grid` per frame (`add_frame`), `set_frame_duration`, and `add_tag` (`walk`, 0..${frames.toIntOrNull()?.minus(1)?.coerceAtLeast(0) ?: 3}). Verify with `export_gif`."

            "idle_bounce" ->
                "Create a ${size}x${size} 4-frame idle bounce loop of '$subject' in Bitnib. " +
                    "Use `batch_calls` so the entire sprite builds in 1 Undo transaction, apply a subtle 1px squash on frame 2, and tag the loop `idle`. Verify with `export_gif`."

            "seamless_tile" ->
                "Create a seamless ${size}x${size} '$subject' tile in Bitnib with `tiled: true` on `draw_grid` or `dither_gradient` so edges wrap cleanly. Verify seams visually with `render_preview` and export with `export_tileset`."

            "pixel_icon" ->
                "Create a crisp ${size}x${size} RPG/UI icon of '$subject' using a cohesive 5-8 color hue-shifted palette, clean highlights, and `apply_outline` for silhouette clarity. Export with `export_png`."

            else -> return null
        }

        appendLog("prompts/get", name, true)
        val msg = JSONObject()
            .put("role", "user")
            .put("content", JSONObject().put("type", "text").put("text", instructionText))
        return JSONObject()
            .put("description", "Bitnib workflow template: $name")
            .put("messages", JSONArray().put(msg))
    }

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
        const val DEFAULT_SERVER_VERSION = "0.7.0"

        /** One voxel tool call carries at most 64^3 cells so a batch stays bounded. */
        const val MAX_VOXEL_CELLS = 64 * 64 * 64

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
                    JSONObject()
                        .put("columns", prop("integer", "Number of columns (0 = single row)"))
                        .put("scale", prop("integer", "Nearest-neighbor scale factor (1..8, default 1)"))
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
            put(
                toolDef(
                    "draw_text",
                    "Draws crisp 5x7 ASCII bitmap pixel text onto the active cel.",
                    JSONObject()
                        .put("x", prop("integer", "Top-left X pixel"))
                        .put("y", prop("integer", "Top-left Y pixel"))
                        .put("text", prop("string", "ASCII text string (supports newlines)"))
                        .put("color", prop("string", "Hex color #RRGGBB or #RRGGBBAA"))
                        .put("scale", prop("integer", "Integer font scale (1..8, default 1)"))
                        .put("spacing", prop("integer", "Character spacing in pixels (0..8, default 1)")),
                    listOf("text")
                )
            )
            put(
                toolDef(
                    "dither_gradient",
                    "Fills the active selection (or cel) with a Bayer ordered-dither or smooth gradient between colorA and colorB.",
                    JSONObject()
                        .put("colorA", prop("string", "Start hex color #RRGGBB or #RRGGBBAA"))
                        .put("colorB", prop("string", "End hex color #RRGGBB or #RRGGBBAA"))
                        .put("direction", prop("string", "'vertical', 'horizontal', 'diagonal', or 'radial'"))
                        .put("pattern", prop("string", "'bayer2', 'bayer4' (default), or 'smooth'")),
                    listOf("colorA", "colorB")
                )
            )
            put(
                toolDef(
                    "adjust_hsb",
                    "Adjusts Hue (-180..180 deg), Saturation (-1..1), and Brightness (-1..1) across selection, active cel, or sprite.",
                    JSONObject()
                        .put("hueShiftDeg", prop("number", "Hue shift in degrees (-180..180)"))
                        .put("satDelta", prop("number", "Saturation delta (-1.0..1.0)"))
                        .put("valDelta", prop("number", "Brightness/Value delta (-1.0..1.0)"))
                        .put("allFrames", prop("boolean", "Apply to all frames (default false)"))
                        .put("allLayers", prop("boolean", "Apply to all unlocked layers (default false)"))
                )
            )
            put(
                toolDef(
                    "export_tileset",
                    "Slices the active frame into deduplicated fixed-size tiles and exports tileset PNG + Tiled .tmj JSON.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index (defaults to active frame)"))
                        .put("tileWidth", prop("integer", "Tile width in pixels (default 16)"))
                        .put("tileHeight", prop("integer", "Tile height in pixels (default 16)"))
                        .put("skipEmpty", prop("boolean", "Skip completely transparent tiles (default true)"))
                        .put("columns", prop("integer", "Tileset atlas columns (0 = auto square)"))
                        .put("scale", prop("integer", "Nearest-neighbor scale factor (1..8, default 1)"))
                )
            )
            put(
                toolDef(
                    "export_png",
                    "Exports a crisp nearest-neighbor scaled PNG image (base64) of the active or requested frame.",
                    JSONObject()
                        .put("frameIndex", prop("integer", "Frame index (defaults to active frame)"))
                        .put("scale", prop("integer", "Nearest-neighbor scale factor (1..8, default 4)"))
                )
            )
            put(
                toolDef(
                    "batch_calls",
                    "Executes a list of MCP tool calls sequentially inside a single Undo transaction for fast multi-frame creation.",
                    JSONObject()
                        .put("calls", prop("array", "Array of objects {name, arguments} (max 64)"))
                        .put("stopOnError", prop("boolean", "Abort batch on first tool error (default true)")),
                    listOf("calls")
                )
            )
            put(toolDef("undo", "Undoes the most recent edit."))
            put(toolDef("redo", "Redoes the most recently undone edit."))
            addVoxelTools(this)
        }

        /**
         * Bitnib Voxel tool family. Registered unconditionally so `tools/list` is
         * stable; calls without a live engine return a clear tool error.
         */
        private fun addVoxelTools(tools: JSONArray) {
            tools.put(
                toolDef(
                    "voxel_new",
                    "Creates a new voxel volume (max 128^3) and optionally reseeds the starter mascot.",
                    JSONObject()
                        .put("width", prop("integer", "Width in voxels (1..128, default 32)"))
                        .put("height", prop("integer", "Height in voxels (Y-up, 1..128, default 32)"))
                        .put("depth", prop("integer", "Depth in voxels (1..128, default 32)"))
                        .put("preset", prop("string", "\"empty\" or \"mascot\" (default)")),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_get_info",
                    "Returns voxel dimensions, non-empty voxel count, revision, shader preset, and used palette slots."
                )
            )
            tools.put(
                toolDef(
                    "voxel_set_voxels",
                    "Writes a batch of voxels as one Undo step. Slot 0 clears the cell.",
                    JSONObject()
                        .put(
                            "voxels",
                            JSONObject()
                                .put("type", "array")
                                .put("description", "Array of {x, y, z, slot} objects (slot 1..255, 0 clears)")
                        )
                        .put("slot", prop("integer", "Default slot when an entry omits one")),
                    listOf("voxels")
                )
            )
            tools.put(
                toolDef(
                    "voxel_box",
                    "Fills or shells an inclusive two-corner box in one Undo step.",
                    JSONObject()
                        .put("x0", prop("integer", "Corner A X"))
                        .put("y0", prop("integer", "Corner A Y"))
                        .put("z0", prop("integer", "Corner A Z"))
                        .put("x1", prop("integer", "Corner B X"))
                        .put("y1", prop("integer", "Corner B Y"))
                        .put("z1", prop("integer", "Corner B Z"))
                        .put("slot", prop("integer", "Palette slot (1..255)"))
                        .put("filled", prop("boolean", "true = solid (default), false = one-voxel shell")),
                    listOf("x0", "y0", "z0", "x1", "y1", "z1")
                )
            )
            tools.put(
                toolDef(
                    "voxel_line",
                    "Draws a one-voxel-thick 3D line between two cells in one Undo step.",
                    JSONObject()
                        .put("x0", prop("integer", "Start X"))
                        .put("y0", prop("integer", "Start Y"))
                        .put("z0", prop("integer", "Start Z"))
                        .put("x1", prop("integer", "End X"))
                        .put("y1", prop("integer", "End Y"))
                        .put("z1", prop("integer", "End Z"))
                        .put("slot", prop("integer", "Palette slot (1..255)")),
                    listOf("x0", "y0", "z0", "x1", "y1", "z1")
                )
            )
            tools.put(
                toolDef(
                    "voxel_carve",
                    "Clears a batch of voxels or a box range as one Undo step.",
                    JSONObject()
                        .put(
                            "voxels",
                            JSONObject()
                                .put("type", "array")
                                .put("description", "Array of {x, y, z} objects (max 64^3)")
                        )
                        .put("x0", prop("integer", "Optional box corner A X"))
                        .put("y0", prop("integer", "Optional box corner A Y"))
                        .put("z0", prop("integer", "Optional box corner A Z"))
                        .put("x1", prop("integer", "Optional box corner B X"))
                        .put("y1", prop("integer", "Optional box corner B Y"))
                        .put("z1", prop("integer", "Optional box corner B Z")),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_fill",
                    "Flood-fills the 6-connected region sharing the seed's slot with a new slot.",
                    JSONObject()
                        .put("x", prop("integer", "Seed X"))
                        .put("y", prop("integer", "Seed Y"))
                        .put("z", prop("integer", "Seed Z"))
                        .put("slot", prop("integer", "Replacement palette slot (1..255)")),
                    listOf("x", "y", "z", "slot")
                )
            )
            tools.put(
                toolDef(
                    "voxel_set_material",
                    "Sets a palette slot's PBR material: colour, family, roughness, metallic, emission, opacity, and IOR.",
                    JSONObject()
                        .put("slot", prop("integer", "Palette slot (1..255)"))
                        .put("color", prop("string", "#RRGGBB or #AARRGGBB"))
                        .put("type", prop("string", "matte | metal | glass | water | emissive"))
                        .put("roughness", prop("number", "0..1"))
                        .put("metallic", prop("number", "0..1"))
                        .put("emission", prop("number", "0..8"))
                        .put("opacity", prop("number", "0..1"))
                        .put("ior", prop("number", "1..3")),
                    listOf("slot")
                )
            )
            tools.put(
                toolDef(
                    "voxel_set_shader",
                    "Applies a ShaderMod preset and per-pass overrides to the live 3D viewport.",
                    JSONObject()
                        .put("preset", prop("string", "vanilla | bsl_warm | night_emissive | toy_clay | unlit_fast"))
                        .put("shadows", prop("string", "off | med | high"))
                        .put("ao", prop("boolean", "Voxel ambient occlusion"))
                        .put("bloom", prop("boolean", "HDR bloom"))
                        .put("water_fx", prop("boolean", "Animated water/glass distortion"))
                        .put("sky_fog", prop("boolean", "Sky gradient and height fog"))
                        .put("sun_elevation", prop("number", "Sun elevation in degrees (-15..90)"))
                        .put("sun_azimuth", prop("number", "Sun azimuth in degrees"))
                        .put("exposure", prop("number", "Exposure in EV (-3..3)"))
                        .put("projection", prop("string", "persp | ortho")),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_from_2d",
                    "Imports the active 2D sprite into the voxel volume (extrude or layer stack).",
                    JSONObject()
                        .put("mode", prop("string", "\"extrude\" (default) or \"layer_stack\""))
                        .put("depth", prop("integer", "Extrude depth in voxels (1..16, default 4)"))
                        .put("upright", prop("boolean", "true = upright on Y (default), false = flat relief")),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_export_vox",
                    "Exports the volume as a MagicaVoxel .vox file and returns base64 bytes + size.",
                    JSONObject(),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_export_glb",
                    "Exports the greedy-meshed volume as glTF 2.0 binary and returns base64 bytes + triangle/material counts.",
                    JSONObject(),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_render_png",
                    "Renders the live 3D viewport offscreen to a PNG image block.",
                    JSONObject()
                        .put("width", prop("integer", "Render width (64..2048, default 720)"))
                        .put("height", prop("integer", "Render height (64..2048, default 720)"))
                        .put("transparent", prop("boolean", "Transparent background (default false)"))
                        .put("yaw", prop("number", "Optional yaw override in degrees"))
                        .put("pitch", prop("number", "Optional pitch override in degrees")),
                    emptyList()
                )
            )
            tools.put(
                toolDef(
                    "voxel_render_turntable_gif",
                    "Renders a 360 degree turntable of the live viewport and returns an animated GIF image block.",
                    JSONObject()
                        .put("frames", prop("integer", "Frame count (2..120, default 24)"))
                        .put("fps", prop("integer", "Frames per second (1..60, default 12)"))
                        .put("size", prop("integer", "Square frame size (64..1024, default 360)")),
                    emptyList()
                )
            )
        }
    }
}

/** Reads an optional JSON float, keeping [fallback] when the key is absent. */
private fun JSONObject.optFloatOr(key: String, fallback: Float): Float =
    if (has(key) && !isNull(key)) optDouble(key, fallback.toDouble()).toFloat() else fallback
