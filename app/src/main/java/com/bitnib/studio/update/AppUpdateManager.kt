package com.bitnib.studio.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class AppUpdateException(message: String) : Exception(message)

/**
 * Checks GitHub Releases for a newer Bitnib build, streams the APK with progress and launches
 * the Android package installer through a FileProvider URI.
 */
class AppUpdateManager(
    context: Context,
    val currentVersion: String
) {
    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun updatesDir(): File = File(appContext.cacheDir, UPDATES_DIR).apply { if (!exists()) mkdirs() }

    fun lastCheckAt(): Long = prefs.getLong(KEY_LAST_CHECK_AT, 0L)

    fun autoCheckEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_CHECK, true)

    fun skippedVersion(): String? = prefs.getString(KEY_SKIPPED_VERSION, null)

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    fun skipVersion(tagName: String) {
        prefs.edit().putString(KEY_SKIPPED_VERSION, tagName).apply()
    }

    fun markChecked(now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_CHECK_AT, now).apply()
    }

    fun shouldAutoCheck(now: Long = System.currentTimeMillis()): Boolean {
        if (!autoCheckEnabled()) return false
        val last = lastCheckAt()
        if (last <= 0L) return true
        return now - last >= CHECK_INTERVAL_MS
    }

    suspend fun fetchLatestRelease(): UpdateInfo? = withContext(Dispatchers.IO) {
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty(
                "User-Agent",
                "Bitnib-Android/${currentVersion.ifBlank { "unknown" }}"
            )
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw AppUpdateException(friendlyHttpError(code))
            }
            AppVersionComparator.parseReleaseJson(body)
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) throw CancellationException("Cancelled")
            throw AppUpdateException("Network error while checking for updates: ${e.message ?: "unknown"}")
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /**
     * Returns the new state after a check. [manual] checks ignore the "skip this version" flag
     * and the 12h cooldown handled by [shouldAutoCheck].
     */
    suspend fun checkForUpdates(manual: Boolean): UpdateCheckState {
        val info = fetchLatestRelease()
            ?: return UpdateCheckState.Error("GitHub returned an unexpected release payload.")
        markChecked()
        if (!AppVersionComparator.isNewerVersion(info.tagName, currentVersion)) {
            return UpdateCheckState.UpToDate
        }
        if (!manual && info.tagName == skippedVersion()) {
            return UpdateCheckState.Idle
        }
        if (!info.hasApk) {
            return UpdateCheckState.Error("Release ${info.tagName} has no APK asset attached.")
        }
        return UpdateCheckState.Available(info)
    }

    suspend fun downloadApk(
        info: UpdateInfo,
        onProgress: (progress: Float, downloaded: Long, total: Long) -> Unit = { _, _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val url = info.apkUrl?.takeIf { it.isNotBlank() }
            ?: throw AppUpdateException("This release has no downloadable APK.")
        val dir = updatesDir()
        val safeName = sanitizeFileName(info.apkName ?: "bitnib-${info.versionName}.apk")
        val target = File(dir, safeName)
        val part = File(dir, "$safeName.part")
        if (part.exists()) part.delete()
        if (target.exists()) target.delete()

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty(
                "User-Agent",
                "Bitnib-Android/${currentVersion.ifBlank { "unknown" }}"
            )
        }
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw AppUpdateException(friendlyHttpError(code))
            }
            val headerTotal = conn.contentLengthLong.takeIf { it > 0L }
            val expectedTotal = headerTotal ?: info.apkSizeBytes.takeIf { it > 0L } ?: -1L
            var downloaded = 0L
            var lastReported = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= PROGRESS_STEP_BYTES || downloaded == expectedTotal) {
                            lastReported = downloaded
                            val total = if (expectedTotal > 0) expectedTotal else downloaded
                            val progress = if (expectedTotal > 0) {
                                (downloaded.toFloat() / expectedTotal.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            onProgress(progress, downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            if (expectedTotal > 0 && downloaded != expectedTotal) {
                part.delete()
                throw AppUpdateException("Download incomplete (${downloaded} of $expectedTotal bytes).")
            }
            if (part.length() <= 0L) {
                part.delete()
                throw AppUpdateException("Downloaded file is empty.")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(1f, target.length(), target.length())
            cleanupOldApks(keep = target)
            target
        } catch (e: CancellationException) {
            runCatching { part.delete() }
            throw e
        } catch (e: AppUpdateException) {
            runCatching { part.delete() }
            throw e
        } catch (e: IOException) {
            runCatching { part.delete() }
            if (!currentCoroutineContext().isActive) throw CancellationException("Cancelled")
            throw AppUpdateException("Download failed: ${e.message ?: "network error"}")
        } catch (e: SecurityException) {
            runCatching { part.delete() }
            throw AppUpdateException("Could not write the downloaded APK: ${e.message}")
        } finally {
            handle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) true
        else appContext.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun installApk(file: File): Boolean {
        if (!file.isFile) return false
        return try {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun openReleasePage(url: String) {
        if (url.isBlank()) return
        runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun cleanupDownloadedApks() {
        runCatching {
            updatesDir().listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".part")) f.delete()
            }
        }
    }

    private fun cleanupOldApks(keep: File) {
        runCatching {
            updatesDir().listFiles()?.forEach { f ->
                if (f.isFile && f.name != keep.name && f.name != "${keep.name}.part") f.delete()
            }
        }
    }

    private fun sanitizeFileName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (cleaned.lowercase(Locale.US).endsWith(".apk")) cleaned else "$cleaned.apk"
    }


    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/askairt/bitnib-android/releases/latest"
        const val PREFS_NAME = "bitnib_updates"
        const val UPDATES_DIR = "updates"
        const val APK_MIME = "application/vnd.android.package-archive"
        const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
        private const val KEY_LAST_CHECK_AT = "last_check_at"
        private const val KEY_SKIPPED_VERSION = "skipped_version"
        private const val KEY_AUTO_CHECK = "auto_check_enabled"
        private const val PROGRESS_STEP_BYTES = 128L * 1024L

        fun friendlyHttpError(code: Int): String = when (code) {
            403 -> "GitHub rate limit reached (HTTP 403). Try again later."
            404 -> "No published release was found for askairt/bitnib-android."
            in 500..599 -> "GitHub is having trouble right now (HTTP $code). Try again shortly."
            else -> "Update check failed (HTTP $code)."
        }
    }
}
