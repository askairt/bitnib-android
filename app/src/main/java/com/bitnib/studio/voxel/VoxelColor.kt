package com.bitnib.studio.voxel

/**
 * ARGB helpers kept free of Android and Compose types so the palette, the GL
 * clear colour and the ghost preview all agree on one conversion.
 */
object VoxelColor {
    fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF

    fun red(argb: Int): Int = (argb ushr 16) and 0xFF

    fun green(argb: Int): Int = (argb ushr 8) and 0xFF

    fun blue(argb: Int): Int = argb and 0xFF

    /** Channel order the GLES shaders and `glClearColor` expect: r, g, b, a in 0..1. */
    fun argbFloats(argb: Int): FloatArray = floatArrayOf(
        red(argb) / 255f,
        green(argb) / 255f,
        blue(argb) / 255f,
        alpha(argb) / 255f
    )

    fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val clamped = alphaFraction.coerceIn(0f, 1f)
        val scaled = (clamped * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (scaled shl 24) or (argb and 0x00FFFFFF)
    }

    /** Translucent wash used for the Smart Cursor ghost voxel. */
    fun ghostArgb(argb: Int, alphaFraction: Float = 0.35f): Int = withAlpha(argb, alphaFraction)

    fun relativeLuminance(argb: Int): Float {
        fun channel(value: Int): Float {
            val normalized = value / 255f
            return if (normalized <= 0.03928f) normalized / 12.92f
            else Math.pow(((normalized + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * channel(red(argb)) + 0.7152f * channel(green(argb)) +
            0.0722f * channel(blue(argb))
    }

    /** Picks black or white text for a swatch so material badges stay legible. */
    fun badgeTextArgb(backgroundArgb: Int): Int =
        if (relativeLuminance(backgroundArgb) > 0.45f) 0xFF101216.toInt() else 0xFFF4F6FA.toInt()

    fun mix(fromArgb: Int, toArgb: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun lerpChannel(shift: Int): Int {
            val a = (fromArgb ushr shift) and 0xFF
            val b = (toArgb ushr shift) and 0xFF
            return (a + (b - a) * t + 0.5f).toInt().coerceIn(0, 255)
        }
        return (lerpChannel(24) shl 24) or (lerpChannel(16) shl 16) or
            (lerpChannel(8) shl 8) or lerpChannel(0)
    }
}
