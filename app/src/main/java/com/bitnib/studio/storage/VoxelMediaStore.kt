package com.bitnib.studio.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * Writes voxel renders (PNG snapshots, turntable GIFs) where the user can find
 * them again.
 *
 * On API 29+ the file goes through MediaStore into `Pictures/Bitnib`, which
 * needs no runtime permission. On older releases it targets the same public
 * directory and falls back to the app-specific external directory when the
 * legacy storage permission has not been granted, so an export never fails
 * outright.
 */
object VoxelMediaStore {

    data class SavedFile(
        val displayName: String,
        val location: String,
        val byteCount: Int
    )

    private const val ALBUM = "Bitnib"

    fun savePng(context: Context, pixels: IntArray, width: Int, height: Int, baseName: String): SavedFile? {
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            bitmap.recycle()
            stream.toByteArray()
        }
        if (bytes.isEmpty()) return null
        return write(context, "$baseName.png", "image/png", bytes)
    }

    /**
     * Encodes the turntable frames with Bitnib's streaming GIF encoder and saves
     * the result. Frames are drained one at a time by the encoder, so only the
     * palette and one indexed buffer are held on top of the caller's frames.
     */
    fun saveGif(
        context: Context,
        frames: List<IntArray>,
        width: Int,
        height: Int,
        frameDurationMs: Int,
        baseName: String
    ): SavedFile? {
        if (frames.isEmpty()) return null
        val bytes = GifEncoder.encodeStreaming(
            width = width,
            height = height,
            frameCount = frames.size,
            scale = 1,
            durationAt = { frameDurationMs },
            pixelsAt = { index -> frames[index] }
        )
        if (bytes.isEmpty()) return null
        return write(context, "$baseName.gif", "image/gif", bytes)
    }

    fun timestampName(prefix: String): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
        return "$prefix-$stamp"
    }

    private fun write(context: Context, displayName: String, mimeType: String, bytes: ByteArray): SavedFile? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeViaMediaStore(context, displayName, mimeType, bytes)
        } else {
            writeViaPublicDirectory(context, displayName, bytes)
        }
    }

    private fun writeViaMediaStore(
        context: Context,
        displayName: String,
        mimeType: String,
        bytes: ByteArray
    ): SavedFile? {
        val relativePath = "${Environment.DIRECTORY_PICTURES}/$ALBUM"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        val stream = runCatching { resolver.openOutputStream(uri) }.getOrNull()
        if (stream == null) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        val written = runCatching {
            stream.use {
                stream.write(bytes)
                stream.flush()
            }
        }.isSuccess
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        runCatching { resolver.update(uri, values, null, null) }
        return SavedFile(displayName, "$relativePath/$displayName", bytes.size)
    }

    private fun writeViaPublicDirectory(context: Context, displayName: String, bytes: ByteArray): SavedFile? {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            ALBUM
        )
        val legacy = runCatching {
            if (!directory.isDirectory && !directory.mkdirs()) return@runCatching null
            val file = File(directory, displayName)
            file.writeBytes(bytes)
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            SavedFile(displayName, file.absolutePath, bytes.size)
        }.getOrNull()
        if (legacy != null) return legacy

        val fallbackRoot = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return null
        val fallbackDirectory = File(fallbackRoot, ALBUM)
        return runCatching {
            if (!fallbackDirectory.isDirectory && !fallbackDirectory.mkdirs()) return@runCatching null
            val file = File(fallbackDirectory, displayName)
            file.writeBytes(bytes)
            SavedFile(displayName, file.absolutePath, bytes.size)
        }.getOrNull()
    }
}
