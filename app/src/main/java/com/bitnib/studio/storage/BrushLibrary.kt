package com.bitnib.studio.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SavedBrush(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val fileName: String
)

/**
 * Persistent library of custom stamp brushes saved as crisp PNGs under filesDir/brushes/.
 */
object BrushLibrary {
    private const val DIR_NAME = "brushes"
    private const val INDEX_FILE = "brushes.json"

    private fun rootDir(context: Context): File {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun list(context: Context): List<SavedBrush> {
        val index = File(rootDir(context), INDEX_FILE)
        if (!index.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(index.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val fileName = o.optString("fileName")
                    if (fileName.isBlank()) continue
                    val imgFile = File(rootDir(context), fileName)
                    if (!imgFile.exists()) continue
                    add(
                        SavedBrush(
                            id = o.optString("id"),
                            name = o.optString("name", "Brush ${i + 1}"),
                            width = o.optInt("width", 1),
                            height = o.optInt("height", 1),
                            fileName = fileName
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveBrush(
        context: Context,
        name: String,
        width: Int,
        height: Int,
        argbPixels: IntArray
    ): SavedBrush? {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) return null
        val dir = rootDir(context)
        val id = UUID.randomUUID().toString().take(8)
        val fileName = "brush_$id.png"
        val outFile = File(dir, fileName)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(argbPixels, 0, width, 0, 0, width, height)
        outFile.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        val entry = SavedBrush(
            id = id,
            name = name.ifBlank { "Brush (${width}×$height)" },
            width = width,
            height = height,
            fileName = fileName
        )
        val updated = listOf(entry) + list(context)
        writeIndex(context, updated)
        return entry
    }

    fun loadBrushPixels(context: Context, brush: SavedBrush): DecodedImage? {
        val file = File(rootDir(context), brush.fileName)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val argbBmp = if (bmp.config != Bitmap.Config.ARGB_8888) {
            bmp.copy(Bitmap.Config.ARGB_8888, false).also { bmp.recycle() }
        } else {
            bmp
        }
        val w = argbBmp.width
        val h = argbBmp.height
        val pixels = IntArray(w * h)
        argbBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        argbBmp.recycle()
        return DecodedImage(w, h, pixels)
    }

    fun loadPreviewBitmap(context: Context, brush: SavedBrush): Bitmap? {
        val file = File(rootDir(context), brush.fileName)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    fun deleteBrush(context: Context, id: String) {
        val cur = list(context)
        val victim = cur.firstOrNull { it.id == id }
        if (victim != null) {
            File(rootDir(context), victim.fileName).delete()
        }
        writeIndex(context, cur.filterNot { it.id == id })
    }

    private fun writeIndex(context: Context, items: List<SavedBrush>) {
        val arr = JSONArray()
        items.forEach { b ->
            arr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("name", b.name)
                    .put("width", b.width)
                    .put("height", b.height)
                    .put("fileName", b.fileName)
            )
        }
        File(rootDir(context), INDEX_FILE).writeText(arr.toString(2))
    }
}
