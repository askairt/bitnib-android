package com.bitnib.studio.storage

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.sqrt

data class SlicedTile(
    val id: Int,
    val width: Int,
    val height: Int,
    val argbPixels: IntArray
)

data class TilesetSliceResult(
    val tileWidth: Int,
    val tileHeight: Int,
    val mapCols: Int,
    val mapRows: Int,
    val uniqueTiles: List<SlicedTile>,
    val tileIds: IntArray,
    val tilesetColumns: Int,
    val tilesetWidth: Int,
    val tilesetHeight: Int,
    val tilesetAbgr: IntArray
)

/**
 * Slices a sprite's composite ABGR buffer into fixed-size tiles, deduplicates identical
 * tiles, packs a clean tileset atlas, and builds Tiled (.tmj) JSON map metadata.
 */
object TilesetExporter {

    private class IntArrayKey(val data: IntArray) {
        private val cachedHash = data.contentHashCode()
        override fun equals(other: Any?): Boolean = other is IntArrayKey && data.contentEquals(other.data)
        override fun hashCode(): Int = cachedHash
    }

    private fun abgrToArgb(abgr: Int): Int =
        (abgr and 0xFF00FF00.toInt()) or
            ((abgr and 0x00FF0000) ushr 16) or
            ((abgr and 0x000000FF) shl 16)

    fun slicePixels(
        abgrPixels: IntArray,
        spriteW: Int,
        spriteH: Int,
        tileW: Int,
        tileH: Int,
        skipEmpty: Boolean = true,
        maxCols: Int = 0
    ): TilesetSliceResult {
        val w = spriteW.coerceAtLeast(1)
        val h = spriteH.coerceAtLeast(1)
        val tw = tileW.coerceIn(1, 256)
        val th = tileH.coerceIn(1, 256)

        val mapCols = ((w + tw - 1) / tw).coerceAtLeast(1)
        val mapRows = ((h + th - 1) / th).coerceAtLeast(1)
        val tileIds = IntArray(mapCols * mapRows)

        val uniqueAbgr = ArrayList<IntArray>()
        val uniqueTiles = ArrayList<SlicedTile>()
        val seen = HashMap<IntArrayKey, Int>()

        for (ty in 0 until mapRows) {
            for (tx in 0 until mapCols) {
                val tileAbgr = IntArray(tw * th)
                var hasOpaque = false
                for (py in 0 until th) {
                    val sy = ty * th + py
                    if (sy >= h) continue
                    for (px in 0 until tw) {
                        val sx = tx * tw + px
                        if (sx >= w) continue
                        val srcIdx = sy * w + sx
                        val c = if (srcIdx < abgrPixels.size) abgrPixels[srcIdx] else 0
                        tileAbgr[py * tw + px] = c
                        if ((c ushr 24) != 0) hasOpaque = true
                    }
                }
                if (skipEmpty && !hasOpaque) {
                    tileIds[ty * mapCols + tx] = 0
                    continue
                }
                val key = IntArrayKey(tileAbgr)
                var id = seen[key]
                if (id == null) {
                    id = uniqueTiles.size + 1 // 1-based Tiled GID
                    seen[key] = id
                    uniqueAbgr.add(tileAbgr)
                    val argb = IntArray(tw * th) { i -> abgrToArgb(tileAbgr[i]) }
                    uniqueTiles.add(SlicedTile(id = id, width = tw, height = th, argbPixels = argb))
                }
                tileIds[ty * mapCols + tx] = id
            }
        }

        val count = uniqueAbgr.size
        if (count == 0) {
            return TilesetSliceResult(
                tileWidth = tw,
                tileHeight = th,
                mapCols = mapCols,
                mapRows = mapRows,
                uniqueTiles = emptyList(),
                tileIds = tileIds,
                tilesetColumns = 1,
                tilesetWidth = tw,
                tilesetHeight = th,
                tilesetAbgr = IntArray(tw * th)
            )
        }

        val cols = if (maxCols > 0) maxCols.coerceAtMost(count) else ceil(sqrt(count.toDouble())).toInt().coerceAtLeast(1)
        val rows = (count + cols - 1) / cols
        val atlasW = cols * tw
        val atlasH = rows * th
        val atlas = IntArray(atlasW * atlasH)

        for (i in 0 until count) {
            val ox = (i % cols) * tw
            val oy = (i / cols) * th
            val tile = uniqueAbgr[i]
            for (py in 0 until th) {
                System.arraycopy(tile, py * tw, atlas, (oy + py) * atlasW + ox, tw)
            }
        }

        return TilesetSliceResult(
            tileWidth = tw,
            tileHeight = th,
            mapCols = mapCols,
            mapRows = mapRows,
            uniqueTiles = uniqueTiles,
            tileIds = tileIds,
            tilesetColumns = cols,
            tilesetWidth = atlasW,
            tilesetHeight = atlasH,
            tilesetAbgr = atlas
        )
    }

    fun encodeTilesetPng(result: TilesetSliceResult, scale: Int = 1): ByteArray =
        StorageExporter.encodePngBytes(
            result.tilesetAbgr,
            result.tilesetWidth,
            result.tilesetHeight,
            scale = scale.coerceIn(1, 8)
        )

    fun buildTiledJson(
        result: TilesetSliceResult,
        tilesetImageName: String = "tileset.png",
        scale: Int = 1
    ): String {
        val s = scale.coerceIn(1, 8)
        val dataArr = JSONArray().apply {
            result.tileIds.forEach { put(it) }
        }
        val layerObj = JSONObject()
            .put("id", 1)
            .put("name", "Tile Layer 1")
            .put("type", "tilelayer")
            .put("visible", true)
            .put("opacity", 1)
            .put("x", 0)
            .put("y", 0)
            .put("width", result.mapCols)
            .put("height", result.mapRows)
            .put("data", dataArr)

        val tilesetObj = JSONObject()
            .put("firstgid", 1)
            .put("name", "bitnib_tileset")
            .put("tilewidth", result.tileWidth * s)
            .put("tileheight", result.tileHeight * s)
            .put("tilecount", result.uniqueTiles.size)
            .put("columns", result.tilesetColumns)
            .put("image", tilesetImageName)
            .put("imagewidth", result.tilesetWidth * s)
            .put("imageheight", result.tilesetHeight * s)

        return JSONObject()
            .put("compressionlevel", -1)
            .put("height", result.mapRows)
            .put("width", result.mapCols)
            .put("infinite", false)
            .put("orientation", "orthogonal")
            .put("renderorder", "right-down")
            .put("tilewidth", result.tileWidth * s)
            .put("tileheight", result.tileHeight * s)
            .put("type", "map")
            .put("version", "1.10")
            .put("layers", JSONArray().put(layerObj))
            .put("tilesets", JSONArray().put(tilesetObj))
            .toString(2)
    }
}
