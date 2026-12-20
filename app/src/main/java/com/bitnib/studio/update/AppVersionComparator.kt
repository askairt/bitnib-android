package com.bitnib.studio.update

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pure Kotlin semantic-version comparison + GitHub Release parsing helpers.
 * No Android APIs, so everything here is JVM unit-testable.
 */
object AppVersionComparator {

    data class SemVer(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val prerelease: String? = null
    ) : Comparable<SemVer> {
        val isPrerelease: Boolean get() = !prerelease.isNullOrBlank()

        override fun compareTo(other: SemVer): Int = compare(this, other)
    }

    data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val contentType: String = ""
    ) {
        fun isApk(): Boolean {
            val lower = name.lowercase(Locale.US)
            if (!lower.endsWith(".apk")) return false
            if (lower.contains("source")) return false
            return true
        }
    }

    fun parse(version: String?): SemVer? {
        val raw = version?.trim()?.removePrefix("v")?.removePrefix("V") ?: return null
        if (raw.isEmpty()) return null
        val withoutBuild = raw.substringBefore('+')
        val mainPart = withoutBuild.substringBefore('-')
        val prePart = withoutBuild.substringAfter('-', "").takeIf { it.isNotBlank() }
        val numbers = mainPart.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull()
        }
        if (numbers.isEmpty() || numbers[0] == null) return null
        val major = numbers[0] ?: return null
        val minor = numbers.getOrNull(1) ?: 0
        val patch = numbers.getOrNull(2) ?: 0
        return SemVer(major, minor, patch, prePart?.let { normalizePrerelease(it) })
    }

    private fun normalizePrerelease(pre: String): String =
        pre.trim().lowercase(Locale.US)

    fun compare(a: SemVer, b: SemVer): Int {
        if (a.major != b.major) return a.major.compareTo(b.major)
        if (a.minor != b.minor) return a.minor.compareTo(b.minor)
        if (a.patch != b.patch) return a.patch.compareTo(b.patch)
        val apre = a.prerelease
        val bpre = b.prerelease
        return when {
            apre.isNullOrBlank() && bpre.isNullOrBlank() -> 0
            // A release without a prerelease suffix is newer than the same core with one.
            apre.isNullOrBlank() -> 1
            bpre.isNullOrBlank() -> -1
            else -> comparePrerelease(apre, bpre)
        }
    }

    private fun comparePrerelease(a: String, b: String): Int {
        val ap = a.split('.')
        val bp = b.split('.')
        val count = minOf(ap.size, bp.size)
        for (i in 0 until count) {
            val x = ap[i]
            val y = bp[i]
            val xn = x.toIntOrNull()
            val yn = y.toIntOrNull()
            val cmp = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null && yn == null -> -1 // numeric identifiers have lower precedence
                xn == null && yn != null -> 1
                else -> x.compareTo(y)
            }
            if (cmp != 0) return cmp
        }
        return ap.size.compareTo(bp.size)
    }

    fun isNewerVersion(remoteTag: String?, currentVersionName: String?): Boolean {
        val remote = parse(remoteTag) ?: return false
        val current = parse(currentVersionName) ?: return false
        return compare(remote, current) > 0
    }

    /**
     * Picks the best `.apk` asset: non-source APK only, preferring `universal`, then `arm64`,
     * then the first APK found.
     */
    fun selectApkAsset(assets: List<ReleaseAsset>): ReleaseAsset? {
        val apks = assets.filter { it.isApk() }
        if (apks.isEmpty()) return null
        if (apks.size == 1) return apks.first()
        return apks.firstOrNull { it.name.lowercase(Locale.US).contains("universal") }
            ?: apks.firstOrNull { it.name.lowercase(Locale.US).contains("arm64") }
            ?: apks.first()
    }

    fun selectApkAssetFromJson(assetsJson: JSONArray?): ReleaseAsset? {
        if (assetsJson == null) return null
        val assets = ArrayList<ReleaseAsset>()
        for (i in 0 until assetsJson.length()) {
            val obj = assetsJson.optJSONObject(i) ?: continue
            val name = obj.optString("name", "")
            val url = obj.optString("browser_download_url", "")
            if (name.isBlank() || url.isBlank()) continue
            assets.add(
                ReleaseAsset(
                    name = name,
                    downloadUrl = url,
                    sizeBytes = obj.optLong("size", 0L),
                    contentType = obj.optString("content_type", "")
                )
            )
        }
        return selectApkAsset(assets)
    }

    fun parseReleaseJson(json: String): UpdateInfo? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val tag = root.optString("tag_name", "").trim()
        val rawTitle = root.optString("name", "").trim()
        val body = root.optString("body", "")
        val publishedAt = root.optString("published_at", "")
        val releaseUrl = root.optString("html_url", "")
        if (tag.isBlank() && rawTitle.isBlank()) return null
        val versionName = tag.removePrefix("v").removePrefix("V").ifBlank {
            rawTitle.removePrefix("v").removePrefix("V")
        }
        val asset = selectApkAssetFromJson(root.optJSONArray("assets"))
        return UpdateInfo(
            tagName = tag.ifBlank { "v$versionName" },
            versionName = versionName,
            title = rawTitle.ifBlank { "Bitnib $versionName" },
            changelogMarkdown = body,
            publishedAt = publishedAt,
            releaseUrl = releaseUrl,
            apkUrl = asset?.downloadUrl,
            apkName = asset?.name,
            apkSizeBytes = asset?.sizeBytes ?: 0L
        )
    }
}
