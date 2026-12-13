package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.bitnib.studio.storage.VoxelMediaStore
import com.bitnib.studio.ui.ImmersiveDialogEffect
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.render.ShaderModMath
import com.bitnib.studio.voxel.render.VoxelCanvasView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * High-resolution export surface: a 720p/1440p PNG snapshot through the
 * offscreen FBO, and a 360 degree turntable GIF rendered frame by frame with a
 * live progress readout.
 *
 * Both paths render on the GL thread and hand finished pixels back to the main
 * thread, so encoding and the MediaStore write happen off the UI thread.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoxelRenderSheet(
    vm: VoxelViewModel,
    canvasView: VoxelCanvasView?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pngScale by remember { mutableIntStateOf(1) }
    var transparent by remember { mutableStateOf(false) }
    var gifFrames by remember { mutableIntStateOf(24) }
    var gifFps by remember { mutableIntStateOf(12) }
    var gifSize by remember { mutableIntStateOf(360) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf<String?>(null) }

    val width = PNG_BASE_WIDTH * pngScale
    val height = PNG_BASE_HEIGHT * pngScale

    fun savePng() {
        val view = canvasView ?: return
        if (busy) return
        busy = true
        progress = 0f
        status = "Rendering ${width}x$height\u2026"
        view.renderSnapshotArgbAsync(width, height, transparent) { pixels, pixelWidth, pixelHeight ->
            if (pixels == null) {
                busy = false
                status = "Snapshot render failed"
            } else {
                scope.launch {
                    val saved = withContext(Dispatchers.Default) {
                        VoxelMediaStore.savePng(
                            context, pixels, pixelWidth, pixelHeight,
                            VoxelMediaStore.timestampName("bitnib-voxel")
                        )
                    }
                    busy = false
                    status = if (saved == null) {
                        "Could not save the PNG"
                    } else {
                        "Saved ${saved.displayName} \u00B7 ${saved.byteCount / 1024} KB"
                    }
                    saved?.let { vm.setStatus("PNG saved: ${it.displayName}") }
                }
            }
        }
    }

    fun exportGif() {
        val view = canvasView ?: return
        if (busy) return
        busy = true
        progress = 0f
        status = "Rendering 0/$gifFrames frames\u2026"
        val frames = ArrayList<IntArray>(gifFrames)
        view.renderTurntableAsync(
            size = gifSize,
            frameCount = gifFrames,
            transparent = false,
            onFrame = { index, pixels ->
                frames.add(pixels)
                progress = (index + 1).toFloat() / gifFrames.toFloat()
                status = "Rendered ${index + 1}/$gifFrames frames"
            },
            onDone = { ok ->
                if (!ok || frames.size != gifFrames) {
                    frames.clear()
                    busy = false
                    status = "Turntable render failed"
                } else {
                    status = "Encoding GIF\u2026"
                    scope.launch {
                        val saved = withContext(Dispatchers.Default) {
                            VoxelMediaStore.saveGif(
                                context = context,
                                frames = frames,
                                width = gifSize,
                                height = gifSize,
                                frameDurationMs = ShaderModMath.frameDurationMs(gifFps),
                                baseName = VoxelMediaStore.timestampName("bitnib-voxel-turntable")
                            )
                        }
                        frames.clear()
                        progress = 1f
                        busy = false
                        status = if (saved == null) {
                            "Could not save the GIF"
                        } else {
                            "Saved ${saved.displayName} \u00B7 ${saved.byteCount / 1024} KB \u00B7 $gifFrames frames"
                        }
                        saved?.let { vm.setStatus("GIF saved: ${it.displayName}") }
                    }
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Render Export", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        canvasView?.pipelineDescription() ?: "Viewport not attached",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = StudioColors.TextMuted
                    )
                }
                HudButton(
                    label = "Done",
                    active = true,
                    onClick = onDismiss,
                    modifier = Modifier.size(width = 72.dp, height = 44.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            Text("PNG Snapshot", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ExportSize.entries.forEach { size ->
                    HudButton(
                        label = size.label,
                        active = pngScale == size.scale,
                        onClick = { pngScale = size.scale },
                        sublabel = size.detail,
                        modifier = Modifier
                            .height(44.dp)
                            .width(96.dp)
                    )
                }
                HudButton(
                    label = if (transparent) "Transparent" else "Opaque bg",
                    active = transparent,
                    onClick = { transparent = !transparent },
                    modifier = Modifier.height(44.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            HudButton(
                label = if (busy) "Working\u2026" else "Save PNG ${width}x$height",
                active = false,
                onClick = { savePng() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Text("360\u00B0 Turntable GIF", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            OptionRow(
                label = "Frames",
                values = GIF_FRAME_OPTIONS,
                selected = gifFrames,
                valueLabel = { "$it" }
            ) { gifFrames = it }
            Spacer(Modifier.height(4.dp))
            OptionRow(
                label = "FPS",
                values = GIF_FPS_OPTIONS,
                selected = gifFps,
                valueLabel = { "$it" }
            ) { gifFps = it }
            Spacer(Modifier.height(4.dp))
            OptionRow(
                label = "Size",
                values = GIF_SIZE_OPTIONS,
                selected = gifSize,
                valueLabel = { "$it\u00B2" }
            ) { gifSize = it }
            Spacer(Modifier.height(6.dp))
            HudButton(
                label = if (busy) "Working\u2026" else "Export GIF ${gifSize}x$gifSize \u00B7 $gifFrames frames",
                active = false,
                onClick = { exportGif() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Orbits 360\u00B0 with fitted orthographic framing \u00B7 " +
                    "${ShaderModMath.turntableDurationMs(gifFrames, gifFps) / 1000f}s loop",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = StudioColors.TextMuted
            )

            if (busy || status != null) {
                Spacer(Modifier.height(12.dp))
                ProgressBar(progress)
                Spacer(Modifier.height(4.dp))
                Text(
                    status ?: "",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Files land in Pictures/Bitnib and the filename also appears in the HUD status pill.",
                fontSize = 10.sp,
                color = StudioColors.TextMuted
            )

            // Keeps the last control clear of the bottom-edge system gesture strip.
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun <T> OptionRow(
    label: String,
    values: List<T>,
    selected: T,
    valueLabel: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            label,
            fontSize = 12.sp,
            color = StudioColors.TextMuted,
            modifier = Modifier.size(width = 52.dp, height = 20.dp)
        )
        values.forEach { value ->
            HudButton(
                label = valueLabel(value),
                active = selected == value,
                onClick = { onSelect(value) },
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
            )
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(StudioColors.PanelElevated)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(StudioColors.AccentPrimary)
        )
    }
}

private enum class ExportSize(val label: String, val detail: String, val scale: Int) {
    HD("1\u00D7", "720p", 1),
    QHD("2\u00D7", "1440p", 2)
}

/** 1280x720 at 1x, 2560x1440 at 2x. */
private const val PNG_BASE_WIDTH = 1280
private const val PNG_BASE_HEIGHT = 720

private val GIF_FRAME_OPTIONS = listOf(24, 36, 48)
private val GIF_FPS_OPTIONS = listOf(12, 24, 30)
private val GIF_SIZE_OPTIONS = listOf(360, 512)
