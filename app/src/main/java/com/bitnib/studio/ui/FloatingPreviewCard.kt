package com.bitnib.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.engine.NativeEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.nio.IntBuffer

@Composable
fun FloatingPreviewCard(
    revision: Long,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var previewFrame by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var zoomLevel by remember { mutableIntStateOf(2) }
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    val info = remember(revision) { NativeEngine.getSpriteInfo() }

    LaunchedEffect(playing, info.frameCount) {
        while (isActive && playing && info.frameCount > 1) {
            val dur = info.frames.getOrNull(previewFrame)?.durationMs?.toLong() ?: 100L
            delay(dur.coerceAtLeast(35L))
            previewFrame = (previewFrame + 1) % info.frameCount
        }
    }

    LaunchedEffect(revision, previewFrame, info.width, info.height) {
        val f = previewFrame.coerceIn(0, (info.frameCount - 1).coerceAtLeast(0))
        val pixels = NativeEngine.getCompositeRgba(f, onionSkin = false)
        if (pixels.size == info.width * info.height) {
            val bmp = Bitmap.createBitmap(info.width, info.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(IntBuffer.wrap(pixels))
            imageBitmap = bmp.asImageBitmap()
        }
    }

    val boxDp = when (zoomLevel) {
        1 -> 64.dp
        2 -> 88.dp
        else -> 112.dp
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.92f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.width(boxDp)
        ) {
            Text(
                "${zoomLevel}x",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.AccentMcp,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { zoomLevel = (zoomLevel % 3) + 1 }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Preview Play/Pause",
                    tint = StudioColors.TextPrimary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { playing = !playing }
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close Preview",
                    tint = StudioColors.TextMuted,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable { onClose() }
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(boxDp)
                .padding(top = 4.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(StudioColors.Bg)
                .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
        ) {
            val bmp = imageBitmap
            if (bmp != null) {
                Canvas(modifier = Modifier.size(boxDp - 8.dp)) {
                    val scale = minOf(size.width / bmp.width, size.height / bmp.height)
                    val dw = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val dh = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val ox = ((size.width - dw) * 0.5f).toInt()
                    val oy = ((size.height - dh) * 0.5f).toInt()
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(ox, oy),
                        dstSize = IntSize(dw, dh),
                        filterQuality = FilterQuality.None
                    )
                }
            }
        }
    }
}
