package com.bitnib.studio.voxel.render

/**
 * Pixel conversions between the buffer `glReadPixels` hands back and the two
 * consumers in Bitnib:
 *
 * - Android bitmaps want top-down `0xAARRGGBB` ints,
 * - [com.bitnib.studio.storage.GifEncoder] wants top-down `0xAABBGGRR` ints
 *   (byte 0 = red, the little-endian RGBA order the engine also uses).
 *
 * Kept free of Android types so the row flip and the channel packing are unit
 * testable on the JVM.
 */
object VoxelPixelCodec {

    fun packArgb(r: Int, g: Int, b: Int, a: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun packAbgr(r: Int, g: Int, b: Int, a: Int): Int =
        ((a and 0xFF) shl 24) or ((b and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (r and 0xFF)

    /**
     * Converts a bottom-up RGBA8 readback into top-down ARGB ints. [opaque]
     * forces alpha to 255, which is what a PNG with a solid background wants.
     */
    fun rgbaBottomUpToArgb(bytes: ByteArray, width: Int, height: Int, opaque: Boolean): IntArray {
        val out = IntArray(width * height)
        for (row in 0 until height) {
            val srcRow = (height - 1 - row) * width * 4
            val dstRow = row * width
            for (column in 0 until width) {
                val index = srcRow + column * 4
                val r = bytes[index].toInt() and 0xFF
                val g = bytes[index + 1].toInt() and 0xFF
                val b = bytes[index + 2].toInt() and 0xFF
                val a = if (opaque) 0xFF else bytes[index + 3].toInt() and 0xFF
                out[dstRow + column] = packArgb(r, g, b, a)
            }
        }
        return out
    }

    /** Converts a bottom-up RGBA8 readback into top-down ABGR ints for the GIF encoder. */
    fun rgbaBottomUpToAbgr(bytes: ByteArray, width: Int, height: Int): IntArray {
        val out = IntArray(width * height)
        for (row in 0 until height) {
            val srcRow = (height - 1 - row) * width * 4
            val dstRow = row * width
            for (column in 0 until width) {
                val index = srcRow + column * 4
                val r = bytes[index].toInt() and 0xFF
                val g = bytes[index + 1].toInt() and 0xFF
                val b = bytes[index + 2].toInt() and 0xFF
                val a = bytes[index + 3].toInt() and 0xFF
                out[dstRow + column] = packAbgr(r, g, b, a)
            }
        }
        return out
    }

    /** sRGB -> linear decode, matching the `pow(c, 2.2)` the shaders apply. */
    fun toLinear(srgb: Float): Float = Math.pow(srgb.coerceAtLeast(0f).toDouble(), 2.2).toFloat()
}
