package com.bitnib.studio.engine

import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LayerInfo(
    val index: Int,
    val name: String,
    val visible: Boolean,
    val opacity: Int,
    val blendMode: Int,
    val isGroup: Boolean,
    val locked: Boolean = false,
    val childLevel: Int = 0,
    val collapsed: Boolean = false
)

data class CelInfo(
    val layer: Int,
    val frame: Int,
    val linkedFrame: Int = -1,
    val hasPixels: Boolean = false
)

data class FrameInfo(
    val index: Int,
    val durationMs: Int
)

data class TagInfo(
    val name: String,
    val fromFrame: Int,
    val toFrame: Int,
    val direction: Int
)

data class SelectionState(
    val active: Boolean = false,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0
)

data class SpriteInfo(
    val width: Int,
    val height: Int,
    val colorMode: String,
    val activeLayer: Int,
    val activeFrame: Int,
    val frameCount: Int,
    val layerCount: Int,
    val layers: List<LayerInfo>,
    val frames: List<FrameInfo>,
    val tags: List<TagInfo> = emptyList(),
    val paletteHex: List<String>,
    val cels: List<CelInfo> = emptyList()
)

data class DrawOptions(
    val brushSize: Int = 1,
    val pixelPerfect: Boolean = true,
    val symmetryH: Boolean = false,
    val symmetryV: Boolean = false,
    val tiled: Boolean = false
)

enum class StrokeToolMode(val nativeId: Int) {
    PENCIL(0),
    ERASER(1),
    SHADING(2),
    DITHER(3)
}

/**
 * Shared command interface implemented by [NativeEngine] and by test doubles in JVM unit tests.
 */
interface SpriteCommandTarget {
    val revision: StateFlow<Long>

    fun newSprite(width: Int, height: Int, colorMode: Int = 0)
    fun getSpriteInfoJson(): String
    fun getSpriteInfo(): SpriteInfo
    fun getCompositeRgba(frameIndex: Int = -1, onionMode: Int = 0): IntArray
    fun getPixelArgb(x: Int, y: Int): Int

    fun drawPixels(
        xs: IntArray,
        ys: IntArray,
        argbColors: IntArray,
        symH: Boolean = false,
        symV: Boolean = false,
        tiled: Boolean = false
    )

    fun drawLine(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        erase: Boolean = false,
        opts: DrawOptions = DrawOptions()
    )

    fun drawRect(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        filled: Boolean = false,
        erase: Boolean = false,
        opts: DrawOptions = DrawOptions()
    )

    fun drawEllipse(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        filled: Boolean = false,
        erase: Boolean = false,
        opts: DrawOptions = DrawOptions()
    )

    fun floodFill(x: Int, y: Int, argbColor: Int, contiguous: Boolean = true, tiled: Boolean = false)
    fun applyOutline(argbColor: Int, eightWay: Boolean = false)
    fun rotSpriteCel(angleDegrees: Float)

    fun addLayer(name: String): Int
    fun removeLayer(layerIndex: Int): Boolean
    fun setLayerVisibility(layerIndex: Int, visible: Boolean)
    fun setLayerOpacity(layerIndex: Int, opacity: Int)
    fun setLayerBlendMode(layerIndex: Int, blendMode: Int)

    fun addFrame(durationMs: Int = 100, copyActive: Boolean = false): Int
    fun deleteFrame(frameIndex: Int): Boolean
    fun setFrameDuration(frameIndex: Int, durationMs: Int)
    fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int)
    fun setPalette(argbColors: IntArray)

    fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int = 0): Int
    fun deleteTag(tagIndex: Int): Boolean
    fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean

    fun setSelection(x: Int, y: Int, w: Int, h: Int)
    fun clearSelection()
    fun getSelection(): SelectionState
    fun moveSelection(dx: Int, dy: Int)
    fun flipSelection(horizontal: Boolean)
    fun copySelection(): Boolean
    fun pasteClipboard(dstX: Int, dstY: Int): Boolean
    fun deleteSelection()
    fun stampClipboard(cx: Int, cy: Int, symH: Boolean = false, symV: Boolean = false, tiled: Boolean = false): Boolean
    fun hasClipboard(): Boolean
    fun blitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray)

    fun magicWandSelect(x: Int, y: Int, contiguous: Boolean = true): Boolean
    fun lassoSelect(xs: IntArray, ys: IntArray): Boolean
    fun moveLayer(layerIndex: Int, delta: Int): Boolean
    fun duplicateLayer(layerIndex: Int): Int
    fun mergeLayerDown(layerIndex: Int): Boolean
    fun resizeCanvas(newW: Int, newH: Int, anchorX: Int = -1, anchorY: Int = -1): Boolean
    fun cropToSelection(): Boolean
    fun trimCanvas(): Boolean
    fun upscale2xEpx(): Boolean

    fun clearCel(frameIndex: Int, layerIndex: Int): Boolean
    fun unlinkCel(frameIndex: Int, layerIndex: Int): Boolean
    fun moveFrame(frameIndex: Int, delta: Int): Boolean
    fun copyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean
    fun renameLayer(layerIndex: Int, name: String): Boolean
    fun setLayerLocked(layerIndex: Int, locked: Boolean): Boolean
    fun addGroupLayer(name: String = ""): Int
    fun setLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean
    fun setLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean

    fun convertColorMode(colorMode: Int): Boolean
    fun replaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean = false, allLayers: Boolean = false): Int
    fun updatePaletteEntry(index: Int, argbColor: Int): Boolean
    fun extractPaletteFromSprite(maxColors: Int = 256): Int

    fun drawText(x: Int, y: Int, text: String, argbColor: Int, scale: Int = 1, spacing: Int = 1): Int
    fun ditherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean
    fun adjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean = false, allLayers: Boolean = false): Int

    fun beginTransaction() {}
    fun endTransaction() {}

    fun undo(): Boolean
    fun redo(): Boolean
    fun canUndo(): Boolean
    fun canRedo(): Boolean

    fun loadAseprite(bytes: ByteArray): Boolean
    fun saveAseprite(): ByteArray
}

fun parseSpriteInfoJson(jsonStr: String): SpriteInfo {
    val root = JSONObject(jsonStr)
    val layersJson = root.optJSONArray("layers") ?: JSONArray()
    val layers = buildList {
        for (i in 0 until layersJson.length()) {
            val o = layersJson.getJSONObject(i)
            add(
                LayerInfo(
                    index = o.optInt("index", i),
                    name = o.optString("name", "Layer ${i + 1}"),
                    visible = o.optBoolean("visible", true),
                    opacity = o.optInt("opacity", 255),
                    blendMode = o.optInt("blendMode", 0),
                    isGroup = o.optBoolean("isGroup", false),
                    locked = o.optBoolean("locked", false),
                    childLevel = o.optInt("childLevel", 0),
                    collapsed = o.optBoolean("collapsed", false)
                )
            )
        }
    }
    val celsJson = root.optJSONArray("cels") ?: JSONArray()
    val cels = buildList {
        for (i in 0 until celsJson.length()) {
            val o = celsJson.getJSONObject(i)
            add(
                CelInfo(
                    layer = o.optInt("layer", 0),
                    frame = o.optInt("frame", 0),
                    linkedFrame = o.optInt("linkedFrame", -1),
                    hasPixels = o.optBoolean("hasPixels", false)
                )
            )
        }
    }
    val framesJson = root.optJSONArray("frames") ?: JSONArray()
    val frames = buildList {
        for (i in 0 until framesJson.length()) {
            val o = framesJson.getJSONObject(i)
            add(
                FrameInfo(
                    index = o.optInt("index", i),
                    durationMs = o.optInt("durationMs", 100)
                )
            )
        }
    }
    val tagsJson = root.optJSONArray("tags") ?: JSONArray()
    val tags = buildList {
        for (i in 0 until tagsJson.length()) {
            val o = tagsJson.getJSONObject(i)
            add(
                TagInfo(
                    name = o.optString("name", "Tag ${i + 1}"),
                    fromFrame = o.optInt("from", 0),
                    toFrame = o.optInt("to", 0),
                    direction = o.optInt("direction", 0)
                )
            )
        }
    }
    val palJson = root.optJSONArray("palette") ?: JSONArray()
    val paletteHex = buildList {
        for (i in 0 until palJson.length()) {
            add(palJson.optString(i, "#000000FF"))
        }
    }
    return SpriteInfo(
        width = root.optInt("width", 32),
        height = root.optInt("height", 32),
        colorMode = root.optString("colorMode", "rgba"),
        activeLayer = root.optInt("activeLayer", 0),
        activeFrame = root.optInt("activeFrame", 0),
        frameCount = root.optInt("frameCount", frames.size.coerceAtLeast(1)),
        layerCount = root.optInt("layerCount", layers.size.coerceAtLeast(1)),
        layers = layers,
        frames = frames,
        tags = tags,
        paletteHex = paletteHex,
        cels = cels
    )
}
