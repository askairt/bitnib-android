package com.bitnib.studio.storage

import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Zero-dependency, pure-Kotlin GIF89a animated GIF encoder for pixel art.
 * Expects engine-format pixels (little-endian 0xAABBGGRR: byte0=R, byte1=G, byte2=B, byte3=A).
 */
object GifEncoder {

    data class FramePixels(
        val abgrPixels: IntArray,
        val durationMs: Int
    )

    fun encode(
        width: Int,
        height: Int,
        frames: List<FramePixels>,
        scale: Int = 1
    ): ByteArray {
        require(frames.isNotEmpty()) { "At least one frame is required" }
        return encodeStreaming(
            width = width,
            height = height,
            frameCount = frames.size,
            scale = scale,
            durationAt = { frames[it].durationMs },
            pixelsAt = { frames[it].abgrPixels }
        )
    }

    fun encodeStreaming(
        width: Int,
        height: Int,
        frameCount: Int,
        scale: Int = 1,
        durationAt: (Int) -> Int,
        pixelsAt: (Int) -> IntArray
    ): ByteArray {
        require(width > 0 && height > 0) { "Invalid GIF dimensions" }
        require(frameCount > 0) { "At least one frame is required" }

        val s = scale.coerceIn(1, 8)
        val outW = width * s
        val outH = height * s

        // Build global 256-color table: index 0 reserved for transparency (1 frame in memory at a time)
        val paletteRgb = IntArray(256) // 0x00RRGGBB
        val colorToIndex = HashMap<Int, Int>(256)
        var nextPaletteIdx = 1

        for (fi in 0 until frameCount) {
            val abgrPixels = pixelsAt(fi)
            for (abgr in abgrPixels) {
                val a = (abgr ushr 24) and 0xFF
                if (a < 128) continue
                val rgb = abgrToRgb24(abgr)
                if (!colorToIndex.containsKey(rgb) && nextPaletteIdx < 256) {
                    paletteRgb[nextPaletteIdx] = rgb
                    colorToIndex[rgb] = nextPaletteIdx
                    nextPaletteIdx++
                }
            }
            if (nextPaletteIdx >= 256) break
        }

        val out = ByteArrayOutputStream()

        // Header: GIF89a
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // Logical Screen Descriptor (7 bytes)
        writeShortLE(out, outW)
        writeShortLE(out, outH)
        // Global Color Table Flag (1) | Color Res (7) | Sort (0) | Size of GCT (7 -> 2^(7+1)=256)
        out.write(0xF7)
        out.write(0) // Background color index
        out.write(0) // Pixel aspect ratio

        // Global Color Table (256 * 3 bytes)
        for (i in 0 until 256) {
            val rgb = paletteRgb[i]
            out.write((rgb ushr 16) and 0xFF)
            out.write((rgb ushr 8) and 0xFF)
            out.write(rgb and 0xFF)
        }

        // NETSCAPE2.0 infinite loop extension when animated
        if (frameCount > 1) {
            out.write(0x21)
            out.write(0xFF)
            out.write(11)
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3)
            out.write(1)
            writeShortLE(out, 0) // 0 = loop forever
            out.write(0)
        }

        val indexedBuf = ByteArray(outW * outH)

        for (fi in 0 until frameCount) {
            val abgrPixels = pixelsAt(fi)
            // Map & nearest-neighbor scale frame to indexedBuf
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val abgr = abgrPixels[y * width + x]
                    val idx = mapPixelIndex(abgr, colorToIndex, paletteRgb, nextPaletteIdx)
                    val baseY = y * s
                    val baseX = x * s
                    for (sy in 0 until s) {
                        val rowOff = (baseY + sy) * outW + baseX
                        for (sx in 0 until s) {
                            indexedBuf[rowOff + sx] = idx
                        }
                    }
                }
            }

            // Graphic Control Extension (8 bytes)
            val delayCs = (durationAt(fi) / 10).coerceAtLeast(2)
            out.write(0x21)
            out.write(0xF9)
            out.write(4)
            // Disposal method 2 (restore to background) + transparent color flag (1) -> 0x09
            out.write(0x09)
            writeShortLE(out, delayCs)
            out.write(0) // Transparent color index = 0
            out.write(0)

            // Image Descriptor (10 bytes)
            out.write(0x2C)
            writeShortLE(out, 0)
            writeShortLE(out, 0)
            writeShortLE(out, outW)
            writeShortLE(out, outH)
            out.write(0) // No local color table

            // LZW Compressed Image Data
            writeLzwImage(out, indexedBuf, minCodeSize = 8)
        }

        // GIF Trailer
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun abgrToRgb24(abgr: Int): Int {
        val r = abgr and 0xFF
        val g = (abgr ushr 8) and 0xFF
        val b = (abgr ushr 16) and 0xFF
        return (r shl 16) or (g shl 8) or b
    }

    private fun mapPixelIndex(
        abgr: Int,
        exactMap: HashMap<Int, Int>,
        paletteRgb: IntArray,
        usedColors: Int
    ): Byte {
        val a = (abgr ushr 24) and 0xFF
        if (a < 128) return 0
        val rgb = abgrToRgb24(abgr)
        exactMap[rgb]?.let { return it.toByte() }
        if (usedColors <= 1) return 1

        // Nearest RGB fallback when sprite has >255 unique opaque colors
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        var bestIdx = 1
        var bestDist = Int.MAX_VALUE
        for (i in 1 until usedColors) {
            val p = paletteRgb[i]
            val dr = r - ((p ushr 16) and 0xFF)
            val dg = g - ((p ushr 8) and 0xFF)
            val db = b - (p and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
                if (dist == 0) break
            }
        }
        return bestIdx.toByte()
    }

    private fun writeLzwImage(out: ByteArrayOutputStream, pixels: ByteArray, minCodeSize: Int) {
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        val maxTableSize = 4096

        val subBlock = ByteArray(255)
        var subBlockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushSubBlock() {
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }

        fun emitBits(code: Int, width: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += width
            while (bitCount >= 8) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
                if (subBlockLen == 255) flushSubBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        // Open-addressing hash table for (prefix << 8 | suffix) -> code
        val dictKeys = IntArray(8192) { -1 }
        val dictVals = IntArray(8192)
        var nextCode = eoiCode + 1
        var codeBits = minCodeSize + 1

        fun resetDict() {
            dictKeys.fill(-1)
            nextCode = eoiCode + 1
            codeBits = minCodeSize + 1
        }

        fun lookup(prefix: Int, suffix: Int): Int {
            val key = (prefix shl 8) or suffix
            var slot = (key * 0x9E37) and 8191
            while (dictKeys[slot] != -1) {
                if (dictKeys[slot] == key) return dictVals[slot]
                slot = (slot + 1) and 8191
            }
            return -1
        }

        fun insert(prefix: Int, suffix: Int, code: Int) {
            val key = (prefix shl 8) or suffix
            var slot = (key * 0x9E37) and 8191
            while (dictKeys[slot] != -1) {
                slot = (slot + 1) and 8191
            }
            dictKeys[slot] = key
            dictVals[slot] = code
        }

        emitBits(clearCode, codeBits)
        var curPrefix = pixels[0].toInt() and 0xFF

        for (i in 1 until pixels.size) {
            val sym = pixels[i].toInt() and 0xFF
            val existing = lookup(curPrefix, sym)
            if (existing != -1) {
                curPrefix = existing
            } else {
                emitBits(curPrefix, codeBits)
                if (nextCode < maxTableSize) {
                    insert(curPrefix, sym, nextCode)
                    if (nextCode == (1 shl codeBits) && codeBits < 12) {
                        codeBits++
                    }
                    nextCode++
                } else {
                    emitBits(clearCode, codeBits)
                    resetDict()
                }
                curPrefix = sym
            }
        }

        emitBits(curPrefix, codeBits)
        emitBits(eoiCode, codeBits)

        if (bitCount > 0) {
            subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
        }
        flushSubBlock()
        out.write(0) // Block terminator
    }

    private fun writeShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
