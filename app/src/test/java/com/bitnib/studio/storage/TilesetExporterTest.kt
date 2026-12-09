package com.bitnib.studio.storage

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TilesetExporterTest {

    @Test
    fun slicePixels_deduplicates_identical_tiles_and_builds_tiled_json() {
        // 16x16 sprite sliced into four 8x8 tiles:
        // (0,0)=red solid, (8,0)=transparent, (0,8)=blue solid, (8,8)=red solid (duplicate of tile 1)
        val w = 16
        val h = 16
        val buf = IntArray(w * h)
        val redAbgr = 0xFF0000FF.toInt()
        val blueAbgr = 0xFFFF0000.toInt()
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                buf[y * w + x] = redAbgr
                buf[(y + 8) * w + x] = blueAbgr
                buf[(y + 8) * w + (x + 8)] = redAbgr
            }
        }

        val res = TilesetExporter.slicePixels(buf, w, h, tileW = 8, tileH = 8, skipEmpty = true)
        assertEquals(8, res.tileWidth)
        assertEquals(8, res.tileHeight)
        assertEquals(2, res.mapCols)
        assertEquals(2, res.mapRows)
        assertEquals(2, res.uniqueTiles.size)
        assertArrayEquals(intArrayOf(1, 0, 2, 1), res.tileIds)
        // ARGB check on tile 1 (red -> 0xFFFF0000)
        assertEquals(0xFFFF0000.toInt(), res.uniqueTiles[0].argbPixels[0])

        val tmj = JSONObject(TilesetExporter.buildTiledJson(res, "hero_tiles.png", scale = 2))
        assertEquals("orthogonal", tmj.getString("orientation"))
        assertEquals(16, tmj.getInt("tilewidth"))
        assertEquals(2, tmj.getInt("width"))
        val layerData = tmj.getJSONArray("layers").getJSONObject(0).getJSONArray("data")
        assertEquals(4, layerData.length())
        assertEquals(1, layerData.getInt(0))
        assertEquals(0, layerData.getInt(1))
        assertEquals(2, layerData.getInt(2))
        assertEquals(1, layerData.getInt(3))
        val tileset = tmj.getJSONArray("tilesets").getJSONObject(0)
        assertEquals(1, tileset.getInt("firstgid"))
        assertEquals(2, tileset.getInt("tilecount"))
        assertEquals("hero_tiles.png", tileset.getString("image"))
    }
}
