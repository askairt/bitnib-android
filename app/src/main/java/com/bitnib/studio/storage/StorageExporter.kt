package com.bitnib.studio.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.bitnib.studio.engine.SpriteCommandTarget
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.IntBuffer

data class DecodedImage(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray
)

object StorageExporter {

    /**
     * Converts engine ABGR pixels (little-endian RGBA byte order) to an Android [Bitmap],
     * optionally nearest-neighbor scaled for crisp previews.
     */
    fun rgbaBufferToBitmap(abgrPixels: IntArray, width: Int, height: Int, scale: Int = 1): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(IntBuffer.wrap(abgrPixels))
        val s = scale.coerceIn(1, 32)
        if (s == 1) return bmp
        val scaled = Bitmap.createScaledBitmap(bmp, width * s, height * s, false)
        bmp.recycle()
        return scaled
    }

    fun encodePngBytes(abgrPixels: IntArray, width: Int, height: Int, scale: Int = 1): ByteArray {
        val bmp = rgbaBufferToBitmap(abgrPixels, width, height, scale)
        return ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            bmp.recycle()
            baos.toByteArray()
        }
    }

    fun encodeWebpBytes(abgrPixels: IntArray, width: Int, height: Int, scale: Int = 1): ByteArray {
        val bmp = rgbaBufferToBitmap(abgrPixels, width, height, scale)
        return ByteArrayOutputStream().use { baos ->
            val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            bmp.compress(fmt, 100, baos)
            bmp.recycle()
            baos.toByteArray()
        }
    }

    data class SpriteSheetResult(
        val pngBytes: ByteArray,
        val jsonMetadata: String,
        val sheetWidth: Int,
        val sheetHeight: Int
    )

    fun buildSpriteSheet(engine: SpriteCommandTarget, columns: Int = 0, scale: Int = 1): SpriteSheetResult {
        val info = engine.getSpriteInfo()
        val s = scale.coerceIn(1, 8)
        val count = info.frameCount.coerceAtLeast(1)
        val cols = if (columns > 0) columns.coerceAtMost(count) else count
        val rows = (count + cols - 1) / cols
        val sheetW = cols * info.width
        val sheetH = rows * info.height

        val sheetPixels = IntArray(sheetW * sheetH)
        val framesJson = JSONObject()

        for (fi in 0 until count) {
            val framePixels = engine.getCompositeRgba(fi, onionMode = 0)
            val col = fi % cols
            val row = fi / cols
            val dstX = col * info.width
            val dstY = row * info.height

            for (y in 0 until info.height) {
                val srcOff = y * info.width
                val dstOff = (dstY + y) * sheetW + dstX
                System.arraycopy(framePixels, srcOff, sheetPixels, dstOff, info.width)
            }

            val dur = info.frames.getOrNull(fi)?.durationMs ?: 100
            framesJson.put(
                "frame_$fi",
                JSONObject()
                    .put(
                        "frame",
                        JSONObject()
                            .put("x", dstX * s)
                            .put("y", dstY * s)
                            .put("w", info.width * s)
                            .put("h", info.height * s)
                    )
                    .put("duration", dur)
            )
        }

        val outW = sheetW * s
        val outH = sheetH * s
        val metaJson = JSONObject()
            .put("app", "Bitnib Android")
            .put("version", "1.0")
            .put("scale", s)
            .put("format", "RGBA8888")
            .put("size", JSONObject().put("w", outW).put("h", outH))
            .put("layers", JSONArray().apply {
                info.layers.forEach { put(JSONObject().put("name", it.name)) }
            })

        val root = JSONObject()
            .put("frames", framesJson)
            .put("meta", metaJson)

        val pngBytes = encodePngBytes(sheetPixels, sheetW, sheetH, scale = s)
        return SpriteSheetResult(
            pngBytes = pngBytes,
            jsonMetadata = root.toString(2),
            sheetWidth = outW,
            sheetHeight = outH
        )
    }

    fun encodeAnimatedGif(engine: SpriteCommandTarget, scale: Int = 1): ByteArray {
        val info = engine.getSpriteInfo()
        val count = info.frameCount.coerceAtLeast(1)
        return GifEncoder.encodeStreaming(
            width = info.width,
            height = info.height,
            frameCount = count,
            scale = scale,
            durationAt = { fi -> info.frames.getOrNull(fi)?.durationMs ?: 100 },
            pixelsAt = { fi -> engine.getCompositeRgba(fi, onionMode = 0) }
        )
    }

    fun writeUriBytes(context: Context, uri: Uri, bytes: ByteArray) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        }
    }

    fun readUriBytes(context: Context, uri: Uri): ByteArray? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }

    fun decodePngToArgb(bytes: ByteArray): DecodedImage? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        return DecodedImage(w, h, pixels)
    }
}
