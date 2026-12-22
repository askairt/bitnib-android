package com.bitnib.studio.ai

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * One rendered sprite cel produced by [ProceduralPixelEngine]: the pixels of a single layer on a
 * single frame, in Android ARGB_8888 (`0xAARRGGBB`) row-major order.
 */
data class RenderedLayerFrame(
    val layerIndex: Int,
    val layerName: String,
    val frameIndex: Int,
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val linkStatic: Boolean = false
)

data class ProceduralLayerInfo(
    val index: Int,
    val name: String,
    val linkStatic: Boolean
)

/**
 * Full result of rendering a declarative procedural scene.
 */
data class RenderedScene(
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val durationMs: Int,
    val layers: List<ProceduralLayerInfo>,
    val linkedStaticLayers: List<Int>,
    val paletteArgb: IntArray,
    val frames: List<RenderedLayerFrame>,
    val frameDurationsMs: IntArray = IntArray(frameCount) { durationMs }
)

/**
 * Declarative pixel-art scene / animation renderer. Takes a JSON spec and rasterizes every
 * layer/frame to ARGB pixels without touching Android, so it runs identically on device and
 * in JVM unit tests.
 *
 * Spec shape (all coordinates are pixel-space doubles, pixel centers are at `x + 0.5`):
 * ```
 * {
 *   "width": 32, "height": 32, "frameCount": 4, "durationMs": 80,
 *   "palette": {"body": "#2EC44D", "line": "#123D1B"},
 *   "layers": [
 *     {
 *       "name": "Background", "linkStatic": true,
 *       "shapes": [
 *         {"type": "rect", "x": 0, "y": 0, "w": 32, "h": 32, "color": "#102030",
 *          "color2": "#203040", "dither": true}
 *       ]
 *     },
 *     {
 *       "name": "Slime",
 *       "shapes": [
 *         {"type": "ellipse", "x": 6, "y": 10, "w": 20, "h": 18, "color": "body",
 *          "outline": "line", "shadowColor": "#00000055", "mirrorX": false,
 *          "animate": {"bounceAmp": 3, "squashAmp": 0.15,
 *                      "offsetX": [0, 1, 0, -1],
 *                      "offsetY": {"wave": "sin", "amp": 1, "cycles": 1},
 *                      "hideOnFrames": [2], "showOnFrames": [0, 1, 3]}}
 *       ]
 *     }
 *   ]
 * }
 * ```
 *
 * Layer semantics: layers are listed bottom-to-top; `linkStatic` layers only rasterize frame 0
 * and are reported in [RenderedScene.linkedStaticLayers] so the caller can link cels 0 -> N.
 *
 * Per-shape animation semantics (t = frameIndex / frameCount, s = sin(2*PI*t)):
 * - `offsetX` / `offsetY`: number, per-frame array (cycles if shorter) or wave object
 *   `{"wave":"sin"|"cos","amp":a,"cycles":c,"phase":p}`.
 * - `bounceAmp`: adds `-max(0, s) * bounceAmp` to Y (jumps on the first half of the loop).
 * - `squashAmp`: stretch while airborne (`s > 0`: scaleY = 1 + 0.5*squash*s, scaleX = 1 - 0.5*squash*s)
 *   and squash while grounded (`s <= 0`: scaleY = 1 + squash*s, scaleX = 1 - 0.5*squash*s).
 *   Scaling is anchored at the layer's bottom-center (feet stay planted).
 * - `scaleX` / `scaleY`: number, per-frame array or wave (wave value = 1 + amp * wave).
 * - `hideOnFrames` / `showOnFrames`: frame indices where the shape is suppressed / forced visible.
 */
object ProceduralPixelEngine {

    const val MIN_DIMENSION = 1
    const val MAX_DIMENSION = 256
    const val MAX_FRAME_COUNT = 64
    const val MIN_FRAME_DURATION_MS = 17
    const val MAX_FRAME_DURATION_MS = 10_000
    const val DEFAULT_FRAME_DURATION_MS = 80

    private const val SHADOW_SHIFT_X = 1
    private const val SHADOW_SHIFT_Y = 1

    /** Renders every cel of [spec]; see [renderScene] for metadata. */
    fun render(spec: JSONObject): List<RenderedLayerFrame> = renderScene(spec).frames

    fun renderScene(spec: JSONObject): RenderedScene {
        val width = requireInt(spec, "width", MIN_DIMENSION, MAX_DIMENSION)
        val height = requireInt(spec, "height", MIN_DIMENSION, MAX_DIMENSION)
        val frameCount = intInRange(spec, "frameCount", 1, MAX_FRAME_COUNT, 1)
        val durationMs = intInRange(
            spec, "durationMs", MIN_FRAME_DURATION_MS, MAX_FRAME_DURATION_MS, DEFAULT_FRAME_DURATION_MS
        )
        val frameDurationsMs = parseFrameDurations(spec.optJSONArray("durationsMs"), frameCount, durationMs)
        val palette = parsePalette(spec)
        val layersJson = spec.optJSONArray("layers")
            ?: throw IllegalArgumentException("'layers' array is required")
        if (layersJson.length() == 0) throw IllegalArgumentException("'layers' must contain at least one layer")

        val layerInfos = ArrayList<ProceduralLayerInfo>(layersJson.length())
        val layerShapes = ArrayList<List<ShapeSpec>>(layersJson.length())
        for (li in 0 until layersJson.length()) {
            val layerObj = layersJson.optJSONObject(li)
                ?: throw IllegalArgumentException("layers[$li] must be an object")
            val name = layerObj.optString("name", "").trim().ifBlank { "Layer ${li + 1}" }
            val linkStatic = layerObj.optBoolean("linkStatic", false)
            layerInfos.add(ProceduralLayerInfo(index = li, name = name, linkStatic = linkStatic))
            layerShapes.add(parseShapes(layerObj.optJSONArray("shapes"), palette, li))
        }

        val linkedStatic = layerInfos
            .filter { it.linkStatic && frameCount > 1 }
            .map { it.index }

        val out = ArrayList<RenderedLayerFrame>()
        for (li in layerInfos.indices) {
            val info = layerInfos[li]
            val prepared = prepareLayer(layerShapes[li], width, height)
            val framesToRender = if (info.linkStatic) 1 else frameCount
            for (f in 0 until framesToRender) {
                val pixels = renderFrame(prepared, f, frameCount, width, height)
                out.add(
                    RenderedLayerFrame(
                        layerIndex = li,
                        layerName = info.name,
                        frameIndex = f,
                        width = width,
                        height = height,
                        argbPixels = pixels,
                        linkStatic = info.linkStatic
                    )
                )
            }
        }

        return RenderedScene(
            width = width,
            height = height,
            frameCount = frameCount,
            durationMs = frameDurationsMs.firstOrNull() ?: durationMs,
            layers = layerInfos,
            linkedStaticLayers = linkedStatic,
            paletteArgb = palette.values.toIntArray(),
            frames = out,
            frameDurationsMs = frameDurationsMs
        )
    }

    private fun parseFrameDurations(arr: JSONArray?, frameCount: Int, fallbackMs: Int): IntArray {
        if (arr == null || arr.length() == 0) return IntArray(frameCount) { fallbackMs }
        return IntArray(frameCount) { i ->
            val raw = arr.optDouble(i % arr.length(), fallbackMs.toDouble())
            val ms = if (raw.isFinite()) raw.roundToInt() else fallbackMs
            ms.coerceIn(MIN_FRAME_DURATION_MS, MAX_FRAME_DURATION_MS)
        }
    }

    // ---------------------------------------------------------------- parsing

    private enum class ShapeType {
        RECT, ROUNDED_RECT, ELLIPSE, LINE, POLYGON, PIXEL,
        WAVE_CHAIN, PARTICLES, GLOW
    }

    private sealed interface Channel {
        fun valueAt(frame: Int, frameCount: Int, waveBase: Double): Double

        data class Fixed(val value: Double) : Channel {
            override fun valueAt(frame: Int, frameCount: Int, waveBase: Double): Double = value
        }

        data class PerFrame(val values: List<Double>) : Channel {
            override fun valueAt(frame: Int, frameCount: Int, waveBase: Double): Double =
                values[Math.floorMod(frame, values.size)]
        }

        data class Wave(
            val kind: String,
            val amp: Double,
            val cycles: Double,
            val phase: Double
        ) : Channel {
            override fun valueAt(frame: Int, frameCount: Int, waveBase: Double): Double {
                val t = if (frameCount <= 1) 0.0 else frame.toDouble() / frameCount
                val angle = 2.0 * PI * (cycles * t + phase)
                val s = if (kind == "cos") cos(angle) else sin(angle)
                return waveBase + amp * s
            }
        }
    }

    private data class AnimateSpec(
        val offsetX: Channel? = null,
        val offsetY: Channel? = null,
        val bounceAmp: Double = 0.0,
        val squashAmp: Double = 0.0,
        val scaleX: Channel? = null,
        val scaleY: Channel? = null,
        val hideOnFrames: Set<Int> = emptySet(),
        val showOnFrames: Set<Int>? = null
    )

    private data class ShapeSpec(
        val index: Int,
        val type: ShapeType,
        val x: Double,
        val y: Double,
        val w: Double,
        val h: Double,
        val radius: Double,
        val x0: Double,
        val y0: Double,
        val x1: Double,
        val y1: Double,
        val points: List<Pair<Double, Double>>,
        val px: Double,
        val py: Double,
        val thickness: Int,
        val color: Int,
        val color2: Int?,
        val dither: Boolean,
        val horizontalGradient: Boolean,
        val filled: Boolean,
        val mirrorX: Boolean,
        val outline: Int?,
        val shadow: Int?,
        val animate: AnimateSpec,
        // wave_chain params
        val stepDx: Double = 0.0,
        val stepDy: Double = 0.0,
        val segments: Int = 6,
        val waveAmp: Double = 2.0,
        val waveCycles: Double = 1.0,
        val phaseLagDeg: Double = 100.0,
        val thicknessStart: Int = 2,
        val thicknessEnd: Int = 1,
        // particles params
        val particleCount: Int = 8,
        val seed: Long = 1L,
        val vxMin: Double = -2.0,
        val vxMax: Double = 2.0,
        val vyMin: Double = -4.0,
        val vyMax: Double = -1.0,
        val gravity: Double = 4.0,
        val drag: Double = 0.92,
        val lifeFrames: Int = 6,
        val particleSize: Int = 1,
        val ramp: IntArray = IntArray(0)
    )

    private fun parsePalette(spec: JSONObject): LinkedHashMap<String, Int> {
        val out = LinkedHashMap<String, Int>()
        val obj = spec.optJSONObject("palette") ?: return out
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val raw = obj.optString(key, "")
            out[key] = parseHexColor(raw, "palette['$key']")
        }
        return out
    }

    private fun parseShapes(
        shapesJson: JSONArray?,
        palette: Map<String, Int>,
        layerIndex: Int
    ): List<ShapeSpec> {
        if (shapesJson == null) return emptyList()
        val out = ArrayList<ShapeSpec>(shapesJson.length())
        for (i in 0 until shapesJson.length()) {
            val obj = shapesJson.optJSONObject(i)
                ?: throw IllegalArgumentException("layers[$layerIndex].shapes[$i] must be an object")
            out.add(parseShape(obj, i, palette, layerIndex))
        }
        return out
    }

    private fun parseShape(
        obj: JSONObject,
        index: Int,
        palette: Map<String, Int>,
        layerIndex: Int
    ): ShapeSpec {
        val ctx = "layers[$layerIndex].shapes[$index]"
        val typeName = obj.optString("type", "").trim().lowercase()
        val type = when (typeName) {
            "rect" -> ShapeType.RECT
            "rounded_rect" -> ShapeType.ROUNDED_RECT
            "ellipse" -> ShapeType.ELLIPSE
            "line" -> ShapeType.LINE
            "polygon" -> ShapeType.POLYGON
            "pixel" -> ShapeType.PIXEL
            "wave_chain" -> ShapeType.WAVE_CHAIN
            "particles" -> ShapeType.PARTICLES
            "glow" -> ShapeType.GLOW
            else -> throw IllegalArgumentException(
                "$ctx.type must be one of rect|rounded_rect|ellipse|line|polygon|pixel|wave_chain|particles|glow (got '$typeName')"
            )
        }

        val ramp = parseColorRamp(obj.optJSONArray("ramp"), palette, "$ctx.ramp")
        val colorRaw = obj.optString("color", "").trim()
        val color = when {
            colorRaw.isNotEmpty() -> resolveColor(colorRaw, palette, "$ctx.color")
            type == ShapeType.PARTICLES && ramp.isNotEmpty() -> ramp[0]
            else -> throw IllegalArgumentException("$ctx.color is required")
        }
        val color2 = obj.optString("color2", "").trim().takeIf { it.isNotEmpty() }
            ?.let { resolveColor(it, palette, "$ctx.color2") }
        val outline = obj.optString("outline", "").trim().takeIf { it.isNotEmpty() }
            ?.let { resolveColor(it, palette, "$ctx.outline") }
        val shadow = obj.optString("shadowColor", "").trim().takeIf { it.isNotEmpty() }
            ?.let { resolveColor(it, palette, "$ctx.shadowColor") }

        val x = jsonDouble(obj, "x", jsonDouble(obj, "cx", 0.0, "$ctx.cx"), "$ctx.x")
        val y = jsonDouble(obj, "y", jsonDouble(obj, "cy", 0.0, "$ctx.cy"), "$ctx.y")
        val w = jsonDouble(obj, "w", if (type == ShapeType.PIXEL) 1.0 else 0.0, "$ctx.w")
        val h = jsonDouble(obj, "h", if (type == ShapeType.PIXEL) 1.0 else 0.0, "$ctx.h")
        if (type == ShapeType.RECT || type == ShapeType.ROUNDED_RECT || type == ShapeType.ELLIPSE) {
            if (w <= 0.0 || h <= 0.0) throw IllegalArgumentException("$ctx needs w > 0 and h > 0 (got w=$w, h=$h)")
        }
        val radius = jsonDouble(obj, "radius", 0.0, "$ctx.radius")
        val x0 = jsonDouble(obj, "x0", 0.0, "$ctx.x0")
        val y0 = jsonDouble(obj, "y0", 0.0, "$ctx.y0")
        val x1 = jsonDouble(obj, "x1", 0.0, "$ctx.x1")
        val y1 = jsonDouble(obj, "y1", 0.0, "$ctx.y1")
        val px = jsonDouble(obj, "px", x, "$ctx.px")
        val py = jsonDouble(obj, "py", y, "$ctx.py")
        val thickness = intInRange(obj, "thickness", 1, 16, 1)

        val points = parsePoints(obj.optJSONArray("points"), "$ctx.points")
        if (type == ShapeType.POLYGON && points.size < 3) {
            throw IllegalArgumentException("$ctx.points needs at least 3 [x,y] pairs for a polygon")
        }

        val gradientDir = obj.optString("gradientDir", "vertical").trim().lowercase()
        val animate = parseAnimate(obj.optJSONObject("animate"), "$ctx.animate")
        val effectiveRadius = if (type == ShapeType.GLOW && radius <= 0.0) 8.0 else radius

        return ShapeSpec(
            index = index,
            type = type,
            x = x,
            y = y,
            w = w,
            h = h,
            radius = effectiveRadius,
            x0 = x0,
            y0 = y0,
            x1 = x1,
            y1 = y1,
            points = points,
            px = px,
            py = py,
            thickness = thickness,
            color = color,
            color2 = color2,
            dither = obj.optBoolean("dither", type == ShapeType.GLOW),
            horizontalGradient = gradientDir == "horizontal",
            filled = obj.optBoolean("filled", true),
            mirrorX = obj.optBoolean("mirrorX", false),
            outline = outline,
            shadow = shadow,
            animate = animate,
            stepDx = jsonDouble(obj, "dx", -1.5, "$ctx.dx"),
            stepDy = jsonDouble(obj, "dy", 0.4, "$ctx.dy"),
            segments = intInRange(obj, "segments", 2, 32, 6),
            waveAmp = jsonDouble(obj, "amp", 2.0, "$ctx.amp"),
            waveCycles = jsonDouble(obj, "cycles", 1.0, "$ctx.cycles"),
            phaseLagDeg = jsonDouble(obj, "phaseLagDeg", 100.0, "$ctx.phaseLagDeg"),
            thicknessStart = intInRange(obj, "thicknessStart", 1, 12, 2),
            thicknessEnd = intInRange(obj, "thicknessEnd", 1, 12, 1),
            particleCount = intInRange(obj, "count", 1, 128, 12),
            seed = obj.optLong("seed", 1L),
            vxMin = jsonDouble(obj, "vxMin", -2.0, "$ctx.vxMin"),
            vxMax = jsonDouble(obj, "vxMax", 2.0, "$ctx.vxMax"),
            vyMin = jsonDouble(obj, "vyMin", -4.0, "$ctx.vyMin"),
            vyMax = jsonDouble(obj, "vyMax", -1.0, "$ctx.vyMax"),
            gravity = jsonDouble(obj, "gravity", 4.0, "$ctx.gravity"),
            drag = jsonDouble(obj, "drag", 0.92, "$ctx.drag").coerceIn(0.1, 1.0),
            lifeFrames = intInRange(obj, "lifeFrames", 1, 64, 6),
            particleSize = intInRange(obj, "size", 1, 6, 1),
            ramp = if (ramp.isNotEmpty()) ramp else intArrayOf(color)
        )
    }

    private fun parseColorRamp(arr: JSONArray?, palette: Map<String, Int>, ctx: String): IntArray {
        if (arr == null || arr.length() == 0) return IntArray(0)
        return IntArray(arr.length()) { i ->
            resolveColor(arr.optString(i, ""), palette, "$ctx[$i]")
        }
    }

    private fun parsePoints(arr: JSONArray?, ctx: String): List<Pair<Double, Double>> {
        if (arr == null) return emptyList()
        val out = ArrayList<Pair<Double, Double>>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val pair = when (item) {
                is JSONArray -> {
                    if (item.length() < 2) throw IllegalArgumentException("$ctx[$i] must be [x, y]")
                    val a = item.optDouble(0, Double.NaN)
                    val b = item.optDouble(1, Double.NaN)
                    if (!a.isFinite() || !b.isFinite()) {
                        throw IllegalArgumentException("$ctx[$i] must contain numbers")
                    }
                    a to b
                }
                is JSONObject -> {
                    val a = item.optDouble("x", Double.NaN)
                    val b = item.optDouble("y", Double.NaN)
                    if (!a.isFinite() || !b.isFinite()) {
                        throw IllegalArgumentException("$ctx[$i] must contain numbers")
                    }
                    a to b
                }
                else -> throw IllegalArgumentException("$ctx[$i] must be [x, y] or {x, y}")
            }
            out.add(pair)
        }
        return out
    }

    private fun parseAnimate(obj: JSONObject?, ctx: String): AnimateSpec {
        if (obj == null) return AnimateSpec()
        val hide = parseFrameSet(obj.optJSONArray("hideOnFrames"), "$ctx.hideOnFrames")
        val showArr = obj.optJSONArray("showOnFrames")
        val show = if (showArr == null) null else parseFrameSet(showArr, "$ctx.showOnFrames")
        return AnimateSpec(
            offsetX = obj.opt("offsetX")?.takeIf { it != JSONObject.NULL }?.let { parseChannel(it, "$ctx.offsetX") },
            offsetY = obj.opt("offsetY")?.takeIf { it != JSONObject.NULL }?.let { parseChannel(it, "$ctx.offsetY") },
            bounceAmp = jsonDouble(obj, "bounceAmp", 0.0, "$ctx.bounceAmp"),
            squashAmp = jsonDouble(obj, "squashAmp", 0.0, "$ctx.squashAmp"),
            scaleX = obj.opt("scaleX")?.takeIf { it != JSONObject.NULL }?.let { parseChannel(it, "$ctx.scaleX") },
            scaleY = obj.opt("scaleY")?.takeIf { it != JSONObject.NULL }?.let { parseChannel(it, "$ctx.scaleY") },
            hideOnFrames = hide,
            showOnFrames = show
        )
    }

    private fun parseChannel(raw: Any, ctx: String): Channel = when (raw) {
        is Number -> Channel.Fixed(raw.toDouble().also { if (!it.isFinite()) throw IllegalArgumentException("$ctx must be finite") })
        is JSONArray -> {
            if (raw.length() == 0) throw IllegalArgumentException("$ctx must not be an empty array")
            val values = ArrayList<Double>(raw.length())
            for (i in 0 until raw.length()) {
                val v = raw.optDouble(i, Double.NaN)
                if (!v.isFinite()) throw IllegalArgumentException("$ctx[$i] must be a number")
                values.add(v)
            }
            Channel.PerFrame(values)
        }
        is JSONObject -> {
            val kind = raw.optString("wave", "sin").trim().lowercase()
            if (kind != "sin" && kind != "cos") {
                throw IllegalArgumentException("$ctx.wave must be 'sin' or 'cos' (got '$kind')")
            }
            Channel.Wave(
                kind = kind,
                amp = jsonDouble(raw, "amp", 1.0, "$ctx.amp"),
                cycles = jsonDouble(raw, "cycles", 1.0, "$ctx.cycles"),
                phase = jsonDouble(raw, "phase", 0.0, "$ctx.phase")
            )
        }
        is String -> {
            val v = raw.trim().toDoubleOrNull()
                ?: throw IllegalArgumentException("$ctx must be a number, per-frame array, or wave object")
            if (!v.isFinite()) throw IllegalArgumentException("$ctx must be finite")
            Channel.Fixed(v)
        }
        else -> throw IllegalArgumentException("$ctx must be a number, per-frame array, or wave object")
    }

    private fun parseFrameSet(arr: JSONArray?, ctx: String): Set<Int> {
        if (arr == null) return emptySet()
        val out = HashSet<Int>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optInt(i, Int.MIN_VALUE)
            if (v == Int.MIN_VALUE) throw IllegalArgumentException("$ctx[$i] must be an integer frame index")
            out.add(v)
        }
        return out
    }

    private fun intInRange(obj: JSONObject, key: String, minValue: Int, maxValue: Int, fallback: Int): Int {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val v = obj.optInt(key, Int.MIN_VALUE)
        if (v == Int.MIN_VALUE) throw IllegalArgumentException("'$key' must be an integer")
        if (v < minValue || v > maxValue) {
            throw IllegalArgumentException("'$key' must be $minValue..$maxValue (got $v)")
        }
        return v
    }

    private fun requireInt(obj: JSONObject, key: String, minValue: Int, maxValue: Int): Int {
        if (!obj.has(key) || obj.isNull(key)) throw IllegalArgumentException("'$key' is required")
        val v = obj.optInt(key, Int.MIN_VALUE)
        if (v == Int.MIN_VALUE) throw IllegalArgumentException("'$key' must be an integer")
        if (v < minValue || v > maxValue) {
            throw IllegalArgumentException("'$key' must be $minValue..$maxValue (got $v)")
        }
        return v
    }

    private fun jsonDouble(obj: JSONObject, key: String, fallback: Double, ctx: String): Double {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val v = obj.optDouble(key, Double.NaN)
        if (!v.isFinite()) throw IllegalArgumentException("$ctx must be a finite number")
        return v
    }

    private fun resolveColor(raw: String, palette: Map<String, Int>, ctx: String): Int {
        val s = raw.trim()
        if (s.startsWith("#")) return parseHexColor(s, ctx)
        palette[s]?.let { return it }
        palette.entries.firstOrNull { it.key.equals(s, ignoreCase = true) }?.let { return it.value }
        throw IllegalArgumentException("$ctx: unknown color '$raw' (use #RRGGBB/#RRGGBBAA or a palette key)")
    }

    /** Parses `#RRGGBB` (opaque) or `#RRGGBBAA` into Android ARGB (`0xAARRGGBB`). */
    internal fun parseHexColor(raw: String, ctx: String): Int {
        val clean = raw.trim().removePrefix("#")
        if (clean.length != 6 && clean.length != 8) {
            throw IllegalArgumentException("$ctx: '$raw' must be #RRGGBB or #RRGGBBAA")
        }
        val value = clean.toLongOrNull(16)
            ?: throw IllegalArgumentException("$ctx: '$raw' must be #RRGGBB or #RRGGBBAA")
        return if (clean.length == 6) {
            (0xFF shl 24) or (value.toInt() and 0x00FFFFFF)
        } else {
            val r = ((value shr 24) and 0xFF).toInt()
            val g = ((value shr 16) and 0xFF).toInt()
            val b = ((value shr 8) and 0xFF).toInt()
            val a = (value and 0xFF).toInt()
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    // ------------------------------------------------------------ shape raster

    /** A shape rasterized once at its base pose, ready to be transformed per frame. */
    private class PreparedShape(
        val spec: ShapeSpec,
        val base: IntArray,
        val opaqueIndices: IntArray,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    )

    private class PreparedLayer(
        val shapes: List<PreparedShape>,
        val anchorX: Double,
        val anchorY: Double
    )

    private fun prepareLayer(shapes: List<ShapeSpec>, width: Int, height: Int): PreparedLayer {
        val prepared = ArrayList<PreparedShape>(shapes.size)
        var layerMinX = Int.MAX_VALUE
        var layerMinY = Int.MAX_VALUE
        var layerMaxX = -1
        var layerMaxY = -1
        for (shape in shapes) {
            if (shape.type == ShapeType.WAVE_CHAIN || shape.type == ShapeType.PARTICLES) {
                prepared.add(PreparedShape(shape, IntArray(0), IntArray(0), 0, 0, width - 1, height - 1))
                continue
            }
            val base = buildShapeBase(shape, width, height)
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = -1
            var maxY = -1
            val opaque = ArrayList<Int>()
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    val p = base[row + x]
                    if (((p ushr 24) and 0xFF) != 0) {
                        opaque.add(row + x)
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < 0) continue // nothing visible: shape never draws
            prepared.add(PreparedShape(shape, base, opaque.toIntArray(), minX, minY, maxX, maxY))
            if (minX < layerMinX) layerMinX = minX
            if (minY < layerMinY) layerMinY = minY
            if (maxX > layerMaxX) layerMaxX = maxX
            if (maxY > layerMaxY) layerMaxY = maxY
        }
        if (prepared.isEmpty()) {
            return PreparedLayer(emptyList(), 0.0, 0.0)
        }
        // Bottom-center anchor shared by every shape of the layer so squash-and-stretch keeps
        // multi-shape characters coherent.
        val anchorX = (layerMinX + layerMaxX + 1) / 2.0
        val anchorY = (layerMaxY + 1).toDouble()
        return PreparedLayer(prepared, anchorX, anchorY)
    }

    /** Rasterizes one shape at its base pose into a canvas-sized ARGB buffer. */
    private fun buildShapeBase(shape: ShapeSpec, width: Int, height: Int): IntArray {
        val buf = IntArray(width * height)
        when (shape.type) {
            ShapeType.GLOW -> {
                rasterizeGlow(shape, width, height, buf)
                return buf
            }
            ShapeType.WAVE_CHAIN, ShapeType.PARTICLES -> return buf
            ShapeType.RECT, ShapeType.ROUNDED_RECT, ShapeType.ELLIPSE, ShapeType.POLYGON -> {
                val bounds = geometryBounds(shape)
                val bx0 = max(0, floor(bounds[0]).toInt() - 1)
                val by0 = max(0, floor(bounds[1]).toInt() - 1)
                val bx1 = min(width - 1, ceil(bounds[2]).toInt() + 1)
                val by1 = min(height - 1, ceil(bounds[3]).toInt() + 1)
                if (bx0 > bx1 || by0 > by1) return buf
                val inside = BooleanArray(width * height)
                for (py in by0..by1) {
                    for (px in bx0..bx1) {
                        if (shapeContains(shape, px + 0.5, py + 0.5)) {
                            inside[py * width + px] = true
                        }
                    }
                }
                val paint = if (shape.filled) inside else boundaryMask(inside, width, height)
                paintShapePixels(shape, paint, buf, width, bounds)
            }
            ShapeType.LINE -> plotLine(shape, buf, width, height)
            ShapeType.PIXEL -> {
                val cx = shape.px.roundToInt()
                val cy = shape.py.roundToInt()
                if (cx in 0 until width && cy in 0 until height) buf[cy * width + cx] = shape.color
            }
        }

        // 4-neighbor auto outline around the opaque silhouette of this shape.
        if (shape.outline != null) {
            addOutline(buf, width, height, shape.outline)
        }
        // Drop shadow underneath the silhouette (shifted by +1,+1 and never covering fill pixels).
        if (shape.shadow != null) {
            addShadow(buf, width, height, shape.shadow)
        }
        return if (shape.mirrorX) mirrorBuffer(buf, width, height) else buf
    }

    private fun geometryBounds(shape: ShapeSpec): DoubleArray = when (shape.type) {
        ShapeType.POLYGON -> DoubleArray(4).also { b ->
            var minX = Double.MAX_VALUE
            var minY = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE
            var maxY = -Double.MAX_VALUE
            for ((px, py) in shape.points) {
                if (px < minX) minX = px
                if (py < minY) minY = py
                if (px > maxX) maxX = px
                if (py > maxY) maxY = py
            }
            b[0] = minX
            b[1] = minY
            b[2] = maxX
            b[3] = maxY
        }
        else -> doubleArrayOf(shape.x, shape.y, shape.x + shape.w, shape.y + shape.h)
    }

    private fun shapeContains(shape: ShapeSpec, cx: Double, cy: Double): Boolean = when (shape.type) {
        ShapeType.RECT ->
            cx >= shape.x && cx < shape.x + shape.w && cy >= shape.y && cy < shape.y + shape.h

        ShapeType.ROUNDED_RECT -> {
            if (cx < shape.x || cx >= shape.x + shape.w || cy < shape.y || cy >= shape.y + shape.h) {
                false
            } else {
                val r = min(shape.radius, min(shape.w, shape.h) / 2.0)
                if (r <= 0.0) {
                    true
                } else {
                    val left = shape.x + r
                    val right = shape.x + shape.w - r
                    val top = shape.y + r
                    val bottom = shape.y + shape.h - r
                    val dx = when {
                        cx < left -> left - cx
                        cx > right -> cx - right
                        else -> 0.0
                    }
                    val dy = when {
                        cy < top -> top - cy
                        cy > bottom -> cy - bottom
                        else -> 0.0
                    }
                    dx * dx + dy * dy <= r * r + 1e-9
                }
            }
        }

        ShapeType.ELLIPSE -> {
            val rx = shape.w / 2.0
            val ry = shape.h / 2.0
            if (rx <= 0.0 || ry <= 0.0) {
                false
            } else {
                val dx = (cx - (shape.x + rx)) / rx
                val dy = (cy - (shape.y + ry)) / ry
                dx * dx + dy * dy <= 1.0 + 1e-9
            }
        }

        ShapeType.POLYGON -> pointInPolygon(shape.points, cx, cy)
        else -> false
    }

    private fun pointInPolygon(points: List<Pair<Double, Double>>, cx: Double, cy: Double): Boolean {
        var inside = false
        var j = points.size - 1
        for (i in points.indices) {
            val xi = points[i].first
            val yi = points[i].second
            val xj = points[j].first
            val yj = points[j].second
            if ((yi > cy) != (yj > cy)) {
                val xCross = xi + (cy - yi) * (xj - xi) / (yj - yi)
                if (cx < xCross) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** Pixels inside [inside] that touch a 4-neighbor outside the mask (out of canvas = outside). */
    private fun boundaryMask(inside: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = BooleanArray(inside.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                if (!inside[idx]) continue
                val edge = (x == 0 || !inside[idx - 1]) ||
                    (x == width - 1 || !inside[idx + 1]) ||
                    (y == 0 || !inside[idx - width]) ||
                    (y == height - 1 || !inside[idx + width])
                if (edge) out[idx] = true
            }
        }
        return out
    }

    private fun paintShapePixels(
        shape: ShapeSpec,
        mask: BooleanArray,
        buf: IntArray,
        width: Int,
        bounds: DoubleArray
    ) {
        val x0 = bounds[0]
        val y0 = bounds[1]
        val bw = max(bounds[2] - bounds[0], 1e-9)
        val bh = max(bounds[3] - bounds[1], 1e-9)
        val color = shape.color
        val color2 = shape.color2
        val dither = shape.dither
        for (py in 0 until buf.size / width) {
            val row = py * width
            for (px in 0 until width) {
                val idx = row + px
                if (!mask[idx]) continue
                val pixel = when {
                    color2 != null -> {
                        val ratio = if (shape.horizontalGradient) {
                            (1.0 - ((px + 0.5) - x0) / bw).coerceIn(0.0, 1.0)
                        } else {
                            (1.0 - ((py + 0.5) - y0) / bh).coerceIn(0.0, 1.0)
                        }
                        if (dither) {
                            if (ratio > bayer4Threshold(px, py)) color else color2
                        } else {
                            if (ratio >= 0.5) color else color2
                        }
                    }
                    dither -> {
                        // Single-color ordered stipple: 50% diagonal checker keeps the fill.
                        if (bayer2Threshold(px, py) < 0.5) color else 0
                    }
                    else -> color
                }
                if (((pixel ushr 24) and 0xFF) != 0) buf[idx] = pixel
            }
        }
    }

    private fun plotLine(shape: ShapeSpec, buf: IntArray, width: Int, height: Int) {
        var x0 = shape.x0.roundToInt()
        var y0 = shape.y0.roundToInt()
        val x1 = shape.x1.roundToInt()
        val y1 = shape.y1.roundToInt()
        val dx = abs(x1 - x0)
        val dy = -abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        val half0 = (shape.thickness - 1) / 2
        val half1 = shape.thickness / 2
        while (true) {
            for (oy in -half0..half1) {
                for (ox in -half0..half1) {
                    val px = x0 + ox
                    val py = y0 + oy
                    if (px in 0 until width && py in 0 until height) {
                        buf[py * width + px] = shape.color
                    }
                }
            }
            if (x0 == x1 && y0 == y1) break
            val e2 = 2 * err
            if (e2 >= dy) {
                err += dy
                x0 += sx
            }
            if (e2 <= dx) {
                err += dx
                y0 += sy
            }
        }
    }

    private fun addOutline(buf: IntArray, width: Int, height: Int, outlineColor: Int) {
        if (((outlineColor ushr 24) and 0xFF) == 0) return
        val opaque = BooleanArray(buf.size) { ((buf[it] ushr 24) and 0xFF) != 0 }
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                if (opaque[idx]) continue
                val touches = (x > 0 && opaque[idx - 1]) ||
                    (x < width - 1 && opaque[idx + 1]) ||
                    (y > 0 && opaque[idx - width]) ||
                    (y < height - 1 && opaque[idx + width])
                if (touches) buf[idx] = outlineColor
            }
        }
    }

    private fun addShadow(buf: IntArray, width: Int, height: Int, shadowColor: Int) {
        if (((shadowColor ushr 24) and 0xFF) == 0) return
        val result = buf.copyOf()
        for (y in 0 until height) {
            val srcRow = y * width
            val dstY = y + SHADOW_SHIFT_Y
            if (dstY >= height) continue
            val dstRow = dstY * width
            for (x in 0 until width) {
                if (((buf[srcRow + x] ushr 24) and 0xFF) == 0) continue
                val dstX = x + SHADOW_SHIFT_X
                if (dstX >= width) continue
                val dstIdx = dstRow + dstX
                if (((buf[dstIdx] ushr 24) and 0xFF) == 0) {
                    result[dstIdx] = srcOver(result[dstIdx], shadowColor)
                }
            }
        }
        result.copyInto(buf)
    }

    private fun mirrorBuffer(buf: IntArray, width: Int, height: Int): IntArray {
        val out = buf.copyOf()
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val p = buf[row + x]
                if (((p ushr 24) and 0xFF) == 0) continue
                val mx = width - 1 - x
                if (mx == x) continue
                val dst = row + mx
                out[dst] = srcOver(out[dst], p)
            }
        }
        return out
    }

    private fun bayer4Threshold(x: Int, y: Int): Double {
        val m = BAYER_4X4[(y and 3) * 4 + (x and 3)]
        return (m + 0.5) / 16.0
    }

    private fun bayer2Threshold(x: Int, y: Int): Double {
        val m = BAYER_2X2[(y and 1) * 2 + (x and 1)]
        return (m + 0.5) / 4.0
    }

    private val BAYER_4X4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5
    )

    private val BAYER_2X2 = intArrayOf(
        0, 2,
        3, 1
    )

    /** Straight-alpha source-over blend of [src] on top of [dst] (both Android ARGB). */
    private fun srcOver(dst: Int, src: Int): Int {
        val sa = (src ushr 24) and 0xFF
        if (sa == 0) return dst
        if (sa == 255) return src
        val da = (dst ushr 24) and 0xFF
        if (da == 0) return src
        val sw = sa * 255
        val dw = da * (255 - sa)
        val total = sw + dw
        if (total <= 0) return 0
        val outA = total / 255
        val r = (((src ushr 16) and 0xFF) * sw + ((dst ushr 16) and 0xFF) * dw) / total
        val g = (((src ushr 8) and 0xFF) * sw + ((dst ushr 8) and 0xFF) * dw) / total
        val b = ((src and 0xFF) * sw + (dst and 0xFF) * dw) / total
        return (outA shl 24) or (r shl 16) or (g shl 8) or b
    }

    // ------------------------------------------------------------ frame compositing

    private fun isVisible(animate: AnimateSpec, frame: Int): Boolean {
        if (frame in animate.hideOnFrames) return false
        val show = animate.showOnFrames
        if (show != null && frame !in show) return false
        return true
    }

    private fun bounceOffset(animate: AnimateSpec, frame: Int, frameCount: Int): Double {
        if (animate.bounceAmp == 0.0) return 0.0
        val t = if (frameCount <= 1) 0.0 else frame.toDouble() / frameCount
        val lift = max(0.0, sin(2.0 * PI * t))
        return -lift * animate.bounceAmp
    }

    /** Returns (scaleX, scaleY) multipliers for squash-and-stretch. */
    private fun squashScale(squashAmp: Double, frame: Int, frameCount: Int): Pair<Double, Double> {
        if (squashAmp == 0.0) return 1.0 to 1.0
        val t = if (frameCount <= 1) 0.0 else frame.toDouble() / frameCount
        val s = sin(2.0 * PI * t)
        return if (s >= 0.0) {
            (1.0 - 0.5 * squashAmp * s) to (1.0 + 0.5 * squashAmp * s)
        } else {
            (1.0 - 0.5 * squashAmp * s) to (1.0 + squashAmp * s)
        }
    }

    private fun renderFrame(
        layer: PreparedLayer,
        frame: Int,
        frameCount: Int,
        width: Int,
        height: Int
    ): IntArray {
        val out = IntArray(width * height)
        if (layer.shapes.isEmpty()) return out
        val anchorX = layer.anchorX
        val anchorY = layer.anchorY

        for (ps in layer.shapes) {
            val anim = ps.spec.animate
            if (!isVisible(anim, frame)) continue

            val dx = anim.offsetX?.valueAt(frame, frameCount, 0.0) ?: 0.0
            val dy = (anim.offsetY?.valueAt(frame, frameCount, 0.0) ?: 0.0) +
                bounceOffset(anim, frame, frameCount)

            if (ps.spec.type == ShapeType.WAVE_CHAIN) {
                rasterizeWaveChain(ps.spec, frame, frameCount, dx, dy, width, height, out)
                continue
            }
            if (ps.spec.type == ShapeType.PARTICLES) {
                rasterizeParticles(ps.spec, frame, frameCount, dx, dy, width, height, out)
                continue
            }
            val squash = squashScale(anim.squashAmp, frame, frameCount)
            val sx = squash.first * (anim.scaleX?.valueAt(frame, frameCount, 1.0) ?: 1.0)
            val sy = squash.second * (anim.scaleY?.valueAt(frame, frameCount, 1.0) ?: 1.0)
            if (!sx.isFinite() || !sy.isFinite() || sx <= 0.0 || sy <= 0.0) continue

            val pureTranslate = abs(sx - 1.0) < 1e-9 && abs(sy - 1.0) < 1e-9
            if (pureTranslate) {
                val ox = dx.roundToInt()
                val oy = dy.roundToInt()
                if (ox == 0 && oy == 0) {
                    for (idx in ps.opaqueIndices) {
                        out[idx] = srcOver(out[idx], ps.base[idx])
                    }
                } else {
                    for (idx in ps.opaqueIndices) {
                        val dstX = (idx % width) + ox
                        val dstY = (idx / width) + oy
                        if (dstX < 0 || dstY < 0 || dstX >= width || dstY >= height) continue
                        val dst = dstY * width + dstX
                        out[dst] = srcOver(out[dst], ps.base[idx])
                    }
                }
                continue
            }

            // Scaled: inverse-map every destination pixel in the transformed bbox so the result
            // has no holes and is pixel-exact when the scale is 1.
            val ax0 = anchorX + (ps.minX - anchorX) * sx + dx
            val ax1 = anchorX + (ps.maxX + 1 - anchorX) * sx + dx
            val ay0 = anchorY + (ps.minY - anchorY) * sy + dy
            val ay1 = anchorY + (ps.maxY + 1 - anchorY) * sy + dy
            val dstX0 = max(0, floor(min(ax0, ax1)).toInt() - 1)
            val dstX1 = min(width - 1, ceil(max(ax0, ax1)).toInt() + 1)
            val dstY0 = max(0, floor(min(ay0, ay1)).toInt() - 1)
            val dstY1 = min(height - 1, ceil(max(ay0, ay1)).toInt() + 1)
            if (dstX0 > dstX1 || dstY0 > dstY1) continue
            for (yst in dstY0..dstY1) {
                val srcY = floor(anchorY + ((yst + 0.5) - anchorY - dy) / sy).toInt()
                if (srcY < 0 || srcY >= height) continue
                val srcRow = srcY * width
                val dstRow = yst * width
                for (xst in dstX0..dstX1) {
                    val srcX = floor(anchorX + ((xst + 0.5) - anchorX - dx) / sx).toInt()
                    if (srcX < 0 || srcX >= width) continue
                    val p = ps.base[srcRow + srcX]
                    if (((p ushr 24) and 0xFF) == 0) continue
                    val dst = dstRow + xst
                    out[dst] = srcOver(out[dst], p)
                }
            }
        }
        return out
    }

    /** Bayer-dithered radial glow centered at (x, y) with radius. */
    private fun rasterizeGlow(shape: ShapeSpec, width: Int, height: Int, out: IntArray) {
        val r = shape.radius
        if (r <= 0.0) return
        val baseAlpha = (shape.color ushr 24) and 0xFF
        if (baseAlpha == 0) return
        val rgb = shape.color and 0x00FFFFFF
        val minX = max(0, floor(shape.x - r).toInt())
        val maxX = min(width - 1, ceil(shape.x + r).toInt())
        val minY = max(0, floor(shape.y - r).toInt())
        val maxY = min(height - 1, ceil(shape.y + r).toInt())
        for (py in minY..maxY) {
            val dy = (py + 0.5) - shape.y
            val row = py * width
            for (px in minX..maxX) {
                val dx = (px + 0.5) - shape.x
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                if (dist > r) continue
                val falloff = (1.0 - dist / r).let { it * it }
                if (shape.dither) {
                    if (falloff <= bayer4Threshold(px, py)) continue
                    val alpha = max(1, (baseAlpha * falloff).roundToInt().coerceIn(0, 255))
                    out[row + px] = srcOver(out[row + px], (alpha shl 24) or rgb)
                } else {
                    val alpha = (baseAlpha * falloff).roundToInt().coerceIn(0, 255)
                    if (alpha > 0) out[row + px] = srcOver(out[row + px], (alpha shl 24) or rgb)
                }
            }
        }
    }

    /** Traveling-wave cloth/scarf/cape/hair dot-chain with anchored root at segment 0. */
    private fun rasterizeWaveChain(
        shape: ShapeSpec,
        frame: Int,
        frameCount: Int,
        dxAnim: Double,
        dyAnim: Double,
        width: Int,
        height: Int,
        out: IntArray
    ) {
        val segs = shape.segments.coerceAtLeast(2)
        val t = if (frameCount <= 1) 0.0 else frame.toDouble() / frameCount
        val len = kotlin.math.sqrt(shape.stepDx * shape.stepDx + shape.stepDy * shape.stepDy).coerceAtLeast(1e-6)
        // Unit perpendicular vector so the wave oscillates across the chain's travel axis.
        val perpX = -shape.stepDy / len
        val perpY = shape.stepDx / len
        val phaseLagRad = shape.phaseLagDeg * PI / 180.0
        val temp = IntArray(width * height)

        for (i in 0 until segs) {
            val frac = i.toDouble() / (segs - 1)
            val wave = if (i == 0) 0.0 else sin(2.0 * PI * shape.waveCycles * t - i * phaseLagRad) * shape.waveAmp * frac
            val cx = shape.x + dxAnim + shape.stepDx * i + perpX * wave
            val cy = shape.y + dyAnim + shape.stepDy * i + perpY * wave
            val thick = (shape.thicknessStart + (shape.thicknessEnd - shape.thicknessStart) * frac)
                .roundToInt().coerceAtLeast(1)
            val rad = thick / 2.0
            val x0 = max(0, floor(cx - rad).toInt())
            val x1 = min(width - 1, ceil(cx + rad).toInt())
            val y0 = max(0, floor(cy - rad).toInt())
            val y1 = min(height - 1, ceil(cy + rad).toInt())
            for (py in y0..y1) {
                val row = py * width
                for (px in x0..x1) {
                    val ddx = (px + 0.5) - cx
                    val ddy = (py + 0.5) - cy
                    if (ddx * ddx + ddy * ddy <= rad * rad + 0.25) {
                        temp[row + px] = shape.color
                    }
                }
            }
        }

        // Optional 4-neighbor outline around the chain silhouette.
        val outlineColor = shape.outline
        if (outlineColor != null) {
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    if (temp[row + x] != 0) continue
                    val touches = (x > 0 && temp[row + x - 1] != 0) ||
                        (x + 1 < width && temp[row + x + 1] != 0) ||
                        (y > 0 && temp[row - width + x] != 0) ||
                        (y + 1 < height && temp[row + width + x] != 0)
                    if (touches) out[row + x] = srcOver(out[row + x], outlineColor)
                }
            }
        }
        for (idx in temp.indices) {
            if (temp[idx] != 0) out[idx] = srcOver(out[idx], temp[idx])
        }
    }

    /** Deterministic seeded particle emitter (sparks, embers, dust) with gravity, drag & color ramp. */
    private fun rasterizeParticles(
        shape: ShapeSpec,
        frame: Int,
        frameCount: Int,
        dxAnim: Double,
        dyAnim: Double,
        width: Int,
        height: Int,
        out: IntArray
    ) {
        val life = shape.lifeFrames.coerceAtLeast(1)
        val ramp = if (shape.ramp.isNotEmpty()) shape.ramp else intArrayOf(shape.color)
        val dt = 1.0 / max(1, frameCount)
        var rng = shape.seed xor -7046029254386353131L

        fun nextUnit(): Double {
            // SplitMix64 step — 100% deterministic across JVMs and Android.
            rng += -7046029254386353131L
            var z = rng
            z = (z xor (z ushr 30)) * -4658895280553007687L
            z = (z xor (z ushr 27)) * -7723592293110705685L
            z = z xor (z ushr 31)
            return ((z ushr 11).toDouble()) / (1L shl 53).toDouble()
        }

        for (i in 0 until shape.particleCount) {
            val vx0 = shape.vxMin + (shape.vxMax - shape.vxMin) * nextUnit()
            val vy0 = shape.vyMin + (shape.vyMax - shape.vyMin) * nextUnit()
            val spawnOffset = (nextUnit() * life).toInt()
            val jitterX = (nextUnit() - 0.5) * 2.0
            val jitterY = (nextUnit() - 0.5) * 2.0

            val age = (frame + spawnOffset) % life
            var px = shape.x + dxAnim + jitterX
            var py = shape.y + dyAnim + jitterY
            var vx = vx0
            var vy = vy0
            for (step in 0 until age) {
                px += vx
                py += vy
                vx *= shape.drag
                vy = vy * shape.drag + shape.gravity * dt * 2.0
            }

            val progress = age.toDouble() / max(1, life - 1)
            val colorIdx = (progress * (ramp.size - 1)).roundToInt().coerceIn(0, ramp.size - 1)
            val color = ramp[colorIdx]
            val ix = px.roundToInt()
            val iy = py.roundToInt()
            val sz = shape.particleSize
            for (oy in 0 until sz) {
                val yy = iy + oy
                if (yy < 0 || yy >= height) continue
                val row = yy * width
                for (ox in 0 until sz) {
                    val xx = ix + ox
                    if (xx < 0 || xx >= width) continue
                    out[row + xx] = srcOver(out[row + xx], color)
                }
            }
        }
    }
}
