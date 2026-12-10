package com.bitnib.studio.canvas

import kotlin.math.abs

object ShapePreviewRasterizer {

    fun rasterize(
        tool: CanvasTool,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        brushSize: Int,
        spriteW: Int,
        spriteH: Int,
        symH: Boolean = false,
        symV: Boolean = false,
        tiled: Boolean = false
    ): List<Pair<Int, Int>> {
        if (spriteW <= 0 || spriteH <= 0) return emptyList()
        val seen = LinkedHashSet<Long>()
        val size = brushSize.coerceIn(1, 16)
        val r0 = -(size - 1) / 2
        val r1 = size / 2

        fun putPixel(px: Int, py: Int) {
            val fx = if (tiled) Math.floorMod(px, spriteW) else px
            val fy = if (tiled) Math.floorMod(py, spriteH) else py
            if (fx in 0 until spriteW && fy in 0 until spriteH) {
                seen.add((fx.toLong() shl 32) or (fy.toLong() and 0xFFFFFFFFL))
            }
        }

        fun emitBrush(bx: Int, by: Int) {
            for (dy in r0..r1) {
                for (dx in r0..r1) {
                    putPixel(bx + dx, by + dy)
                }
            }
        }

        fun stampWithSymmetry(cx: Int, cy: Int) {
            emitBrush(cx, cy)
            if (symH) emitBrush(spriteW - 1 - cx, cy)
            if (symV) emitBrush(cx, spriteH - 1 - cy)
            if (symH && symV) emitBrush(spriteW - 1 - cx, spriteH - 1 - cy)
        }

        when (tool) {
            CanvasTool.LINE -> {
                var cx = x0
                var cy = y0
                val dx = abs(x1 - x0)
                val sx = if (x0 < x1) 1 else -1
                val dy = -abs(y1 - y0)
                val sy = if (y0 < y1) 1 else -1
                var err = dx + dy
                while (true) {
                    stampWithSymmetry(cx, cy)
                    if (cx == x1 && cy == y1) break
                    val e2 = 2 * err
                    if (e2 >= dy) {
                        err += dy
                        cx += sx
                    }
                    if (e2 <= dx) {
                        err += dx
                        cy += sy
                    }
                }
            }
            CanvasTool.RECT -> {
                val minX = minOf(x0, x1)
                val maxX = maxOf(x0, x1)
                val minY = minOf(y0, y1)
                val maxY = maxOf(y0, y1)
                for (y in minY..maxY) {
                    for (x in minX..maxX) {
                        if (x == minX || x == maxX || y == minY || y == maxY) {
                            stampWithSymmetry(x, y)
                        }
                    }
                }
            }
            CanvasTool.ELLIPSE -> {
                val minX = minOf(x0, x1)
                val maxX = maxOf(x0, x1)
                val minY = minOf(y0, y1)
                val maxY = maxOf(y0, y1)
                val cx = (minX + maxX) * 0.5
                val cy = (minY + maxY) * 0.5
                val rx = maxOf(0.5, (maxX - minX) * 0.5 + 0.5)
                val ry = maxOf(0.5, (maxY - minY) * 0.5 + 0.5)

                fun inside(tx: Int, ty: Int): Boolean {
                    val tnx = (tx - cx) / rx
                    val tny = (ty - cy) / ry
                    return tnx * tnx + tny * tny <= 1.0
                }

                for (y in minY..maxY) {
                    for (x in minX..maxX) {
                        if (inside(x, y)) {
                            if (!inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1)) {
                                stampWithSymmetry(x, y)
                            }
                        }
                    }
                }
            }
            else -> return emptyList()
        }

        return seen.map { packed ->
            val x = (packed shr 32).toInt()
            val y = packed.toInt()
            x to y
        }
    }
}
