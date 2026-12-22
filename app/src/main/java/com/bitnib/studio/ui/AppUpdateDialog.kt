package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.update.UpdateCheckState
import com.bitnib.studio.update.UpdateInfo
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateDialog(
    state: UpdateCheckState,
    currentVersion: String,
    autoCheckEnabled: Boolean,
    installPermissionNeeded: Boolean,
    onUpdateNow: () -> Unit,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onSkipVersion: () -> Unit,
    onRetry: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val visible = state is UpdateCheckState.Available ||
        state is UpdateCheckState.Downloading ||
        state is UpdateCheckState.ReadyToInstall ||
        state is UpdateCheckState.Error
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(StudioTokens.DialogWidth)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp)
        ) {
            when (state) {
                is UpdateCheckState.Available -> AvailableContent(
                    info = state.info,
                    currentVersion = currentVersion,
                    onUpdateNow = onUpdateNow,
                    onLater = onLater,
                    onSkipVersion = onSkipVersion
                )

                is UpdateCheckState.Downloading -> DownloadingContent(state, onLater)

                is UpdateCheckState.ReadyToInstall -> ReadyContent(
                    info = state.info,
                    fileName = state.file.name,
                    installPermissionNeeded = installPermissionNeeded,
                    onInstall = onInstall,
                    onLater = onLater
                )

                is UpdateCheckState.Error -> ErrorContent(
                    message = state.message,
                    onRetry = onRetry,
                    onLater = onLater
                )

                else -> Unit
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Auto-check for updates",
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onToggleAutoCheck(!autoCheckEnabled) }) {
                    Text(
                        if (autoCheckEnabled) "On" else "Off",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (autoCheckEnabled) StudioColors.StatusOk else StudioColors.TextMuted
                    )
                }
            }

            // Gesture-bar clearance so the primary buttons are never blocked.
            Spacer(Modifier.height(72.dp))
        }
        }
    }
}

@Composable
private fun AvailableContent(
    info: UpdateInfo,
    currentVersion: String,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit,
    onSkipVersion: () -> Unit
) {
    Text(
        "Update Available",
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        color = StudioColors.TextPrimary
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        VersionPill("v$currentVersion", muted = true)
        Spacer(Modifier.width(8.dp))
        Text("→", fontSize = 14.sp, color = StudioColors.TextMuted)
        Spacer(Modifier.width(8.dp))
        VersionPill("v${info.versionName}", muted = false)
    }

    Text(
        info.title,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = StudioColors.TextPrimary
    )

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val date = info.publishedAt.take(10)
        if (date.isNotBlank()) {
            Text("Published $date", fontSize = 11.sp, color = StudioColors.TextMuted)
        }
        if (info.apkSizeBytes > 0) {
            Text(formatBytes(info.apkSizeBytes), fontSize = 11.sp, color = StudioColors.TextMuted)
        }
    }

    ChangelogBox(info.changelogMarkdown)

    Button(
        onClick = onUpdateNow,
        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Update Now (${formatBytes(info.apkSizeBytes)})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedButton(onClick = onLater, modifier = Modifier.weight(1f)) {
            Text("Later", fontSize = 13.sp)
        }
        OutlinedButton(onClick = onSkipVersion, modifier = Modifier.weight(1f)) {
            Text("Skip this version", fontSize = 13.sp)
        }
    }
}

@Composable
private fun DownloadingContent(
    state: UpdateCheckState.Downloading,
    onCancel: () -> Unit
) {
    Text(
        "Downloading Update…",
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        color = StudioColors.TextPrimary
    )
    val pct = (state.progress.coerceIn(0f, 1f) * 100f).toInt()
    LinearProgressIndicator(
        progress = { state.progress.coerceIn(0f, 1f) },
        color = StudioColors.AccentPrimary,
        trackColor = StudioColors.PanelElevated,
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
    )
    Text(
        "${formatBytes(state.downloaded)} / ${formatBytes(state.total)} ($pct%)",
        fontSize = 12.sp,
        fontFamily = FontFamily.Monospace,
        color = StudioColors.TextMuted
    )
    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
        Text("Cancel", fontSize = 13.sp)
    }
}

@Composable
private fun ReadyContent(
    info: UpdateInfo,
    fileName: String,
    installPermissionNeeded: Boolean,
    onInstall: () -> Unit,
    onLater: () -> Unit
) {
    Text(
        "Ready to Install",
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        color = StudioColors.TextPrimary
    )
    Text(
        "v${info.versionName} downloaded (${fileName}).",
        fontSize = 12.sp,
        color = StudioColors.TextMuted
    )
    if (installPermissionNeeded) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(StudioColors.AccentPrimary.copy(alpha = 0.12f))
                .border(1.dp, StudioColors.AccentPrimary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                "Allow Bitnib to install unknown apps in the settings screen that just opened, then come back and tap Install APK.",
                fontSize = 11.sp,
                color = StudioColors.TextPrimary
            )
        }
    }
    Button(
        onClick = onInstall,
        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Install APK", fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
    OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth()) {
        Text("Later", fontSize = 13.sp)
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
    onLater: () -> Unit
) {
    Text(
        "Update Check Failed",
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        color = StudioColors.StatusErr
    )
    Text(message, fontSize = 12.sp, color = StudioColors.TextPrimary)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedButton(onClick = onLater, modifier = Modifier.weight(1f)) {
            Text("Close", fontSize = 13.sp)
        }
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary),
            modifier = Modifier.weight(1f)
        ) {
            Text("Retry", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun VersionPill(label: String, muted: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (muted) StudioColors.PanelElevated else StudioColors.AccentPrimary.copy(alpha = 0.18f))
            .border(
                1.dp,
                if (muted) StudioColors.Border else StudioColors.AccentPrimary,
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = if (muted) StudioColors.TextMuted else StudioColors.AccentPrimary
        )
    }
}

@Composable
private fun ChangelogBox(markdown: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 240.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.Bg)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
    ) {
        val lines = markdown.replace("\r\n", "\n").split('\n')
        if (markdown.isBlank()) {
            Text("No release notes provided.", fontSize = 11.sp, color = StudioColors.TextMuted)
        }
        lines.forEach { raw ->
            val trimmed = raw.trimEnd()
            if (trimmed.isBlank()) {
                Spacer(Modifier.height(2.dp))
                return@forEach
            }
            when {
                trimmed.startsWith("#") -> {
                    val text = trimmed.trimStart('#').trim()
                    Text(
                        text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = StudioColors.TextPrimary
                    )
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("•", fontSize = 12.sp, color = StudioColors.AccentPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            renderInlineMarkdown(trimmed.drop(2).trim()),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = StudioColors.TextPrimary
                        )
                    }
                }

                else -> {
                    Text(
                        renderInlineMarkdown(trimmed),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = StudioColors.TextPrimary
                    )
                }
            }
        }
    }
}

/** Minimal inline markdown: `**bold**` and backtick code get styled, markers are stripped. */
private fun renderInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        if (text.startsWith("**", i)) {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = StudioColors.TextPrimary)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        color = StudioColors.AccentMcp,
                        background = Color.Transparent
                    )
                ) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
