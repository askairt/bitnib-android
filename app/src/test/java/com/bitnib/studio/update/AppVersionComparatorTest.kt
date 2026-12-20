package com.bitnib.studio.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionComparatorTest {

    @Test
    fun comparesSemanticVersionsNumerically() {
        assertEquals(AppVersionComparator.SemVer(0, 9, 1), AppVersionComparator.parse("v0.9.1"))
        assertEquals(AppVersionComparator.SemVer(0, 10, 0), AppVersionComparator.parse("0.10.0"))
        assertEquals(AppVersionComparator.SemVer(1, 2, 3), AppVersionComparator.parse("V1.2.3"))
        assertEquals(AppVersionComparator.SemVer(0, 9, 1, "beta.1"), AppVersionComparator.parse("0.9.1-beta.1"))
        assertNull(AppVersionComparator.parse(""))
        assertNull(AppVersionComparator.parse("not-a-version"))
        assertNull(AppVersionComparator.parse(null))

        // v0.10.0 is newer than v0.9.1 (numeric, not string compare)
        assertTrue(AppVersionComparator.isNewerVersion("v0.10.0", "0.9.1"))
        assertFalse(AppVersionComparator.isNewerVersion("v0.9.1", "0.9.1"))
        assertFalse(AppVersionComparator.isNewerVersion("v0.9.0", "0.9.1"))
        assertTrue(AppVersionComparator.isNewerVersion("v1.0.0", "0.9.1"))
        assertTrue(AppVersionComparator.isNewerVersion("0.9.1", "0.9.0"))
        assertTrue(AppVersionComparator.isNewerVersion("v0.9.2", "0.9.1"))
        assertFalse(AppVersionComparator.isNewerVersion("garbage", "0.9.1"))
        assertFalse(AppVersionComparator.isNewerVersion("v0.10.0", null))
    }

    @Test
    fun prereleaseVersionsSortBeforeTheirRelease() {
        assertFalse(AppVersionComparator.isNewerVersion("v0.9.1-beta.1", "0.9.1"))
        assertTrue(AppVersionComparator.isNewerVersion("v0.9.1", "0.9.1-beta.1"))
        assertTrue(AppVersionComparator.isNewerVersion("v0.10.0-beta.1", "0.9.1"))
        assertTrue(AppVersionComparator.isNewerVersion("v0.9.1-beta.2", "0.9.1-beta.1"))
        assertFalse(AppVersionComparator.isNewerVersion("v0.9.1-beta.1", "0.9.1-beta.2"))
        assertTrue(AppVersionComparator.isNewerVersion("v0.9.1-rc.1", "0.9.1-beta.9"))

        val alpha = AppVersionComparator.parse("1.0.0-alpha")!!
        val alpha1 = AppVersionComparator.parse("1.0.0-alpha.1")!!
        val beta = AppVersionComparator.parse("1.0.0-beta")!!
        val release = AppVersionComparator.parse("1.0.0")!!
        assertTrue(alpha < alpha1)
        assertTrue(alpha1 < beta)
        assertTrue(beta < release)
        assertEquals(0, AppVersionComparator.compare(release, AppVersionComparator.parse("v1.0.0")!!))
    }

    @Test
    fun selectsBestApkAsset() {
        val assets = listOf(
            AppVersionComparator.ReleaseAsset("bitnib-v0.10.0-source.zip", "https://example.com/src.zip", 100),
            AppVersionComparator.ReleaseAsset("bitnib-v0.10.0.tar.gz", "https://example.com/src.tar.gz", 100),
            AppVersionComparator.ReleaseAsset("bitnib-arm64-v0.10.0.apk", "https://example.com/arm64.apk", 30_000_000),
            AppVersionComparator.ReleaseAsset("bitnib-universal-v0.10.0.apk", "https://example.com/universal.apk", 35_000_000)
        )
        val chosen = AppVersionComparator.selectApkAsset(assets)
        assertNotNull(chosen)
        assertEquals("bitnib-universal-v0.10.0.apk", chosen!!.name)

        // arm64 preferred when no universal exists
        val armOnly = assets.filter { !it.name.contains("universal") }
        assertEquals("bitnib-arm64-v0.10.0.apk", AppVersionComparator.selectApkAsset(armOnly)!!.name)

        // No APK at all -> null
        val noApk = listOf(
            AppVersionComparator.ReleaseAsset("bitnib-v0.10.0.zip", "https://example.com/a.zip", 1),
            AppVersionComparator.ReleaseAsset("source.apk", "https://example.com/source.apk", 1)
        )
        assertNull(AppVersionComparator.selectApkAsset(noApk))
        assertNull(AppVersionComparator.selectApkAsset(emptyList()))

        // Single APK is chosen even without universal/arm64 markers
        val single = listOf(AppVersionComparator.ReleaseAsset("bitnib-v0.10.0.apk", "https://example.com/x.apk", 12))
        assertEquals("bitnib-v0.10.0.apk", AppVersionComparator.selectApkAsset(single)!!.name)
    }

    @Test
    fun parsesGitHubReleaseJson() {
        val json = """
            {
              "tag_name": "v0.10.0",
              "name": "Bitnib v0.10.0 — AI Chat & Auto Update",
              "body": "## Highlights\n- In-app AI chat\n- 1-tap update install",
              "published_at": "2026-02-01T10:15:00Z",
              "html_url": "https://github.com/askairt/bitnib-android/releases/tag/v0.10.0",
              "assets": [
                {
                  "name": "bitnib-v0.10.0-source.zip",
                  "browser_download_url": "https://github.com/askairt/bitnib-android/archive/v0.10.0.zip",
                  "size": 1200000,
                  "content_type": "application/zip"
                },
                {
                  "name": "bitnib-v0.10.0.apk",
                  "browser_download_url": "https://github.com/askairt/bitnib-android/releases/download/v0.10.0/bitnib-v0.10.0.apk",
                  "size": 36700160,
                  "content_type": "application/vnd.android.package-archive"
                }
              ]
            }
        """.trimIndent()

        val info = AppVersionComparator.parseReleaseJson(json)
        assertNotNull(info)
        info!!
        assertEquals("v0.10.0", info.tagName)
        assertEquals("0.10.0", info.versionName)
        assertEquals("Bitnib v0.10.0 — AI Chat & Auto Update", info.title)
        assertTrue(info.changelogMarkdown.contains("In-app AI chat"))
        assertEquals("2026-02-01T10:15:00Z", info.publishedAt)
        assertEquals("https://github.com/askairt/bitnib-android/releases/tag/v0.10.0", info.releaseUrl)
        assertEquals(
            "https://github.com/askairt/bitnib-android/releases/download/v0.10.0/bitnib-v0.10.0.apk",
            info.apkUrl
        )
        assertEquals("bitnib-v0.10.0.apk", info.apkName)
        assertEquals(36700160L, info.apkSizeBytes)
        assertTrue(info.hasApk)

        // Parsed release is correctly detected as newer than the current version
        assertTrue(AppVersionComparator.isNewerVersion(info.tagName, "0.9.1"))
    }

    @Test
    fun handlesReleaseJsonWithoutApkOrTagAndInvalidPayloads() {
        val noApkJson = """
            {
              "tag_name": "v0.10.0",
              "name": "",
              "body": "",
              "published_at": "2026-02-01T10:15:00Z",
              "html_url": "https://github.com/askairt/bitnib-android/releases/tag/v0.10.0",
              "assets": []
            }
        """.trimIndent()
        val info = AppVersionComparator.parseReleaseJson(noApkJson)
        assertNotNull(info)
        assertEquals("0.10.0", info!!.versionName)
        assertEquals("Bitnib 0.10.0", info.title)
        assertNull(info.apkUrl)
        assertFalse(info.hasApk)

        assertNull(AppVersionComparator.parseReleaseJson("not json"))
        assertNull(AppVersionComparator.parseReleaseJson("{}"))
    }

    @Test
    fun updateStateModelsExposeExpectedVariants() {
        val info = UpdateInfo(
            tagName = "v0.10.0",
            versionName = "0.10.0",
            title = "Bitnib v0.10.0",
            changelogMarkdown = "- item",
            publishedAt = "2026-02-01T10:15:00Z",
            releaseUrl = "https://example.com",
            apkUrl = "https://example.com/app.apk",
            apkName = "app.apk",
            apkSizeBytes = 1024
        )
        val states: List<UpdateCheckState> = listOf(
            UpdateCheckState.Idle,
            UpdateCheckState.Checking,
            UpdateCheckState.UpToDate,
            UpdateCheckState.Available(info),
            UpdateCheckState.Downloading(0.5f, 512, 1024),
            UpdateCheckState.ReadyToInstall(java.io.File("app.apk"), info),
            UpdateCheckState.Error("boom")
        )
        assertEquals(7, states.size)
        assertTrue(states[5] is UpdateCheckState.ReadyToInstall)
        assertTrue(states[6] is UpdateCheckState.Error)
    }
}
