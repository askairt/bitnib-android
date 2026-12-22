package com.bitnib.studio.ui

import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** A display-cutout bounding rect in window pixels. */
data class CutoutRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * How the top bar should split around a display cutout.
 *
 * - [leftSafeWidthPx]: width from the left edge that stays clear of a centered cutout.
 * - [rightSafeStartPx]: x coordinate from which right-aligned controls stay clear of it.
 * - [hasCenterCutout]: true when a camera punch-hole / notch intrudes into the middle of the bar.
 * - [leftInsetPx] / [rightInsetPx]: padding for edge cutouts (landscape rotation), where the
 *   cutout hugs the left or right edge instead of splitting the bar.
 */
data class TopCutoutGap(
    val leftSafeWidthPx: Int,
    val rightSafeStartPx: Int,
    val hasCenterCutout: Boolean,
    val leftInsetPx: Int = 0,
    val rightInsetPx: Int = 0
)

/** Window cutout metrics consumed by the top bar and the body below it. */
data class CutoutMetrics(
    val hasCutout: Boolean = false,
    val topInsetPx: Int = 0,
    val leftInsetPx: Int = 0,
    val rightInsetPx: Int = 0,
    val barWidthPx: Int = 0,
    val topBarGap: TopCutoutGap = TopCutoutGap(0, 0, false),
    /** Vertical band (window pixels) covered by a left-edge cutout in landscape, or 0 when none. */
    val leftCutoutTopPx: Int = 0,
    val leftCutoutBottomPx: Int = 0
)

/**
 * Pure geometry: decides how the top bar splits around the cutout rects that overlap the bar
 * band (`[barTopPx, barBottomPx)`).
 *
 * Rect classification uses a side zone of `barWidthPx / 6`:
 * - rect hugging the left edge -> [TopCutoutGap.leftInsetPx]
 * - rect hugging the right edge -> [TopCutoutGap.rightInsetPx]
 * - rect in the middle -> center cutout, splitting the bar into
 *   `[0, leftSafeWidthPx)` and `[rightSafeStartPx, barWidthPx)`
 *
 * With no relevant cutout the full width is available: `leftSafeWidthPx == barWidthPx`,
 * `rightSafeStartPx == 0`, `hasCenterCutout == false`.
 */
fun computeTopCutoutGap(
    barWidthPx: Int,
    cutoutRects: List<CutoutRect>,
    barTopPx: Int = 0,
    barBottomPx: Int = Int.MAX_VALUE
): TopCutoutGap {
    if (barWidthPx <= 0) return TopCutoutGap(barWidthPx.coerceAtLeast(0), 0, false)
    val edgeZone = (barWidthPx / 6).coerceAtLeast(1)
    var leftInset = 0
    var rightInset = 0
    var centerLeft = Int.MAX_VALUE
    var centerRight = Int.MIN_VALUE
    var hasCenter = false

    for (rect in cutoutRects) {
        if (rect.right <= 0 || rect.left >= barWidthPx) continue
        if (rect.bottom <= barTopPx || rect.top >= barBottomPx) continue
        val left = rect.left.coerceIn(0, barWidthPx)
        val right = rect.right.coerceIn(0, barWidthPx)
        if (right <= left) continue
        when {
            left <= edgeZone -> leftInset = maxOf(leftInset, right)
            barWidthPx - right <= edgeZone -> rightInset = maxOf(rightInset, barWidthPx - left)
            else -> {
                hasCenter = true
                if (left < centerLeft) centerLeft = left
                if (right > centerRight) centerRight = right
            }
        }
    }

    return if (hasCenter) {
        TopCutoutGap(
            leftSafeWidthPx = centerLeft.coerceIn(0, barWidthPx),
            rightSafeStartPx = centerRight.coerceIn(0, barWidthPx),
            hasCenterCutout = true,
            leftInsetPx = leftInset,
            rightInsetPx = rightInset
        )
    } else {
        TopCutoutGap(
            leftSafeWidthPx = barWidthPx,
            rightSafeStartPx = 0,
            hasCenterCutout = false,
            leftInsetPx = leftInset,
            rightInsetPx = rightInset
        )
    }
}

/**
 * Reads the root window display-cutout metrics for [this] view. Safe on API < 28 and on devices
 * with no cutout (returns empty metrics).
 */
fun View.readCutoutMetrics(topBarContentHeightPx: Int): CutoutMetrics {
    val rootInsets = ViewCompat.getRootWindowInsets(this)
    val fallbackWidth = rootView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    if (rootInsets == null) {
        return CutoutMetrics(barWidthPx = fallbackWidth)
    }
    val cutoutInsets = rootInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
    var rects: List<CutoutRect> = emptyList()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val displayCutout = rootInsets.displayCutout
        if (displayCutout != null) {
            rects = displayCutout.boundingRects.map {
                CutoutRect(it.left, it.top, it.right, it.bottom)
            }
        }
    }
    // Vertical span of a side cutout hugging the left edge (landscape camera punch-hole), used
    // by the vertical tool rail to route its buttons around the lens instead of behind it.
    val edgeZone = (fallbackWidth / 6).coerceAtLeast(1)
    var leftTop = Int.MAX_VALUE
    var leftBottom = Int.MIN_VALUE
    rects.filter { it.left <= edgeZone && it.bottom > it.top }.forEach {
        if (it.top < leftTop) leftTop = it.top
        if (it.bottom > leftBottom) leftBottom = it.bottom
    }
    val barWidth = fallbackWidth
    val bandBottom = topBarContentHeightPx.coerceAtLeast(1) + cutoutInsets.top
    val gap = computeTopCutoutGap(barWidth, rects, barTopPx = 0, barBottomPx = bandBottom)
    val hasCutout = rects.isNotEmpty() ||
        cutoutInsets.top > 0 || cutoutInsets.left > 0 ||
        cutoutInsets.right > 0 || cutoutInsets.bottom > 0
    return CutoutMetrics(
        hasCutout = hasCutout,
        topInsetPx = cutoutInsets.top,
        leftInsetPx = cutoutInsets.left,
        rightInsetPx = cutoutInsets.right,
        barWidthPx = barWidth,
        topBarGap = gap,
        leftCutoutTopPx = if (leftTop == Int.MAX_VALUE) 0 else leftTop,
        leftCutoutBottomPx = if (leftBottom == Int.MIN_VALUE) 0 else leftBottom
    )
}

/** Base height of the landscape studio top bar; grows when a top cutout is taller than that. */
val StudioTopBarBaseHeight: Dp = 44.dp

fun topBarHeight(
    topInsetPx: Int,
    density: Density,
    baseHeight: Dp = StudioTopBarBaseHeight
): Dp =
    maxOf(baseHeight, with(density) { topInsetPx.toDp() } + 12.dp)

/**
 * Compose-friendly observable wrapper around [readCutoutMetrics]: refreshes on first layout,
 * configuration changes (rotation) and global layout passes (insets dispatched).
 */
@Composable
fun rememberCutoutMetrics(topBarContentHeightPx: Int): CutoutMetrics {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    var metrics by remember { mutableStateOf(CutoutMetrics()) }

    DisposableEffect(
        view,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.orientation,
        topBarContentHeightPx
    ) {
        fun refresh() {
            val next = runCatching { view.readCutoutMetrics(topBarContentHeightPx) }.getOrNull() ?: return
            if (next != metrics) metrics = next
        }
        refresh()
        view.post { refresh() }
        val globalListener = ViewTreeObserver.OnGlobalLayoutListener { refresh() }
        view.viewTreeObserver.addOnGlobalLayoutListener(globalListener)
        val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (l != ol || t != ot || r != or || b != ob) refresh()
        }
        view.addOnLayoutChangeListener(layoutListener)
        onDispose {
            runCatching { view.viewTreeObserver.removeOnGlobalLayoutListener(globalListener) }
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }
    return metrics
}
