package com.bitnib.studio.storage

enum class QuantizeMode(val label: String) {
    NONE("Original"),
    NEAREST("Nearest"),
    BAYER_4X4("Bayer 4×4")
}

object ImageImporter {
    private val BAYER_4X4_MATRIX = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5
    )

    fun quantizePixels(
        argb: IntArray,
        width: Int,
        height: Int,
        paletteArgb: IntArray,
        mode: QuantizeMode
    ): IntArray {
        if (width <= 0 || height <= 0 || argb.isEmpty()) return IntArray(0)
        if (mode == QuantizeMode.NONE) return argb.copyOf()

        val opaquePalette = paletteArgb.filter { (it ushr 24) >= 128 }
        if (opaquePalette.isEmpty()) return argb.copyOf()

        val out = IntArray(argb.size)
        val spread = 28f

        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val idx = rowOff + x
                if (idx >= argb.size) break
                val px = argb[idx]
                val a = (px ushr 24) and 0xFF
                if (a < 128) {
                    out[idx] = 0
                    continue
                }
                var r = (px ushr 16) and 0xFF
                var g = (px ushr 8) and 0xFF
                var b = px and 0xFF

                if (mode == QuantizeMode.BAYER_4X4) {
                    val threshold = (BAYER_4X4_MATRIX[(y and 3) * 4 + (x and 3)] / 15f) - 0.5f
                    val bias = (threshold * spread * 2f).toInt()
                    r = (r + bias).coerceIn(0, 255)
                    g = (g + bias).coerceIn(0, 255)
                    b = (b + bias).coerceIn(0, 255)
                }

                out[idx] = findNearestOpaque(r, g, b, opaquePalette)
            }
        }
        return out
    }

    private fun findNearestOpaque(r: Int, g: Int, b: Int, palette: List<Int>): Int {
        var best = palette[0]
        var bestDist = Long.MAX_VALUE
        for (c in palette) {
            val dr = r - ((c ushr 16) and 0xFF)
            val dg = g - ((c ushr 8) and 0xFF)
            val db = b - (c and 0xFF)
            val dist = dr.toLong() * dr + dg.toLong() * dg + db.toLong() * db
            if (dist < bestDist) {
                bestDist = dist
                best = c
                if (dist == 0L) break
            }
        }
        return (0xFF shl 24) or (best and 0x00FFFFFF)
    }

    fun scaleNearest(src: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0 || src.isEmpty()) return IntArray(0)
        if (srcW == dstW && srcH == dstH) return src.copyOf()
        val out = IntArray(dstW * dstH)
        for (y in 0 until dstH) {
            val sy = ((y * srcH) / dstH).coerceIn(0, srcH - 1)
            val srcRow = sy * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val sx = ((x * srcW) / dstW).coerceIn(0, srcW - 1)
                val sIdx = srcRow + sx
                out[dstRow + x] = if (sIdx < src.size) src[sIdx] else 0
            }
        }
        return out
    }

    fun sliceSpriteSheetFrames(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        frameW: Int,
        frameH: Int,
        maxFrames: Int = 64,
        skipEmpty: Boolean = true
    ): List<IntArray> {
        if (srcW <= 0 || srcH <= 0 || frameW <= 0 || frameH <= 0 || maxFrames <= 0) return emptyList()
        val cols = srcW / frameW
        val rows = srcH / frameH
        if (cols <= 0 || rows <= 0) return emptyList()

        val frames = mutableListOf<IntArray>()
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                if (frames.size >= maxFrames) return frames
                val cell = IntArray(frameW * frameH)
                var hasOpaque = false
                val startX = col * frameW
                val startY = row * frameH
                for (ly in 0 until frameH) {
                    val sRow = (startY + ly) * srcW + startX
                    val dRow = ly * frameW
                    for (lx in 0 until frameW) {
                        val sIdx = sRow + lx
                        val px = if (sIdx < src.size) src[sIdx] else 0
                        if ((px ushr 24) > 0) hasOpaque = true
                        cell[dRow + lx] = px
                    }
                }
                if (!skipEmpty || hasOpaque) {
                    frames.add(cell)
                }
            }
        }
        return frames
    }
}
