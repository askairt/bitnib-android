package com.bitnib.studio.mcp

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.storage.StorageExporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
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
    private val pngEncoder: (IntArray, Int, Int, Int) -> ByteArray = { pixels, w, h, scale ->
        StorageExporter.encodePngBytes(pixels, w, h, scale)
    }
) {
    private val _logs = MutableStateFlow<List<McpLogEntry>>(emptyList())
    val logs: StateFlow<List<McpLogEntry>> = _logs.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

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
                            .put("name", "bitnib-android")
                            .put("version", "1.0.0")
                    )
                appendLog("initialize", "Client connected ($clientProto)", true)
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
                    val pixels = engine.getCompositeRgba(frameIdx, onionSkin = false)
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
            put(toolDef("undo", "Undoes the most recent edit."))
            put(toolDef("redo", "Redoes the most recently undone edit."))
        }
    }
}
