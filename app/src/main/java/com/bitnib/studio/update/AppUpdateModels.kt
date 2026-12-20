package com.bitnib.studio.update

import java.io.File

data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelogMarkdown: String,
    val publishedAt: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long
) {
    val hasApk: Boolean get() = !apkUrl.isNullOrBlank()
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data object UpToDate : UpdateCheckState
    data class Available(val info: UpdateInfo) : UpdateCheckState
    data class Downloading(
        val progress: Float,
        val downloaded: Long,
        val total: Long
    ) : UpdateCheckState
    data class ReadyToInstall(
        val file: File,
        val info: UpdateInfo
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}
