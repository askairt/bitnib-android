package com.bitnib.studio.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun SplashOverlay(
    onFinished: () -> Unit
) {
    val enterScale = remember { Animatable(0.86f) }
    val alpha = remember { Animatable(1f) }
    val dropProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        enterScale.animateTo(1f, animationSpec = tween(320, easing = FastOutSlowInEasing))
        dropProgress.animateTo(1f, animationSpec = tween(360, easing = FastOutSlowInEasing))
        delay(420)
        alpha.animateTo(0f, animationSpec = tween(240))
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .background(StudioColors.Bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onFinished()
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                scaleX = enterScale.value
                scaleY = enterScale.value
            }
        ) {
            PixelNibEmblem(
                dropShift = dropProgress.value,
                modifier = Modifier.size(104.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Bitnib",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = StudioColors.TextPrimary,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "PIXEL STUDIO · MCP",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = StudioColors.AccentMcp,
                letterSpacing = 2.sp
            )
        }
    }
}

@Composable
private fun PixelNibEmblem(
    dropShift: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val grid = 16f
        val px = size.width / grid
        fun block(x: Float, y: Float, w: Float, h: Float, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(x * px, y * px),
                size = Size(w * px, h * px)
            )
        }

        // Collar
        block(5f, 1f, 6f, 2f, Color(0xFF8F99AB))
        block(9f, 1f, 2f, 2f, Color(0xFF5A6988))

        // Nib body
        block(4f, 3f, 8f, 3f, Color(0xFFFF6B4A))
        block(3f, 6f, 10f, 2f, Color(0xFFFF6B4A))
        block(4f, 8f, 8f, 2f, Color(0xFFFF6B4A))
        block(5f, 10f, 6f, 1f, Color(0xFFFF6B4A))
        block(6f, 11f, 4f, 1f, Color(0xFFFF6B4A))
        block(7f, 12f, 2f, 1f, Color(0xFFFF6B4A))

        // Highlight & shadow
        block(4f, 3f, 2f, 3f, Color(0xFFFF9A7B))
        block(3f, 6f, 2f, 2f, Color(0xFFFF9A7B))
        block(4f, 8f, 2f, 2f, Color(0xFFFF9A7B))

        block(10f, 3f, 2f, 3f, Color(0xFFC9452B))
        block(11f, 6f, 2f, 2f, Color(0xFFC9452B))
        block(10f, 8f, 2f, 2f, Color(0xFFC9452B))

        // Breather hole & slit
        block(7f, 6f, 2f, 2f, StudioColors.Bg)
        block(7.5f, 8f, 1f, 4f, StudioColors.Bg)

        // Cyan pixel ink drop animating down to y=14
        val dropY = 12.5f + 1.5f * dropShift
        block(7f, dropY, 2f, 2f, StudioColors.AccentMcp)
        block(7f, dropY, 1f, 1f, Color(0xFFBAE6FD))
    }
}
