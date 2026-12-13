package com.bitnib.studio.voxel.render

import android.content.Context
import android.opengl.EGLExt
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.ui.VoxelViewModel
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * GLES 3.0 viewport for the voxel document.
 *
 * This class owns touch ergonomics, the reticle raycast and the async export
 * entry points; the render pipeline itself lives in [VoxelSceneRenderer].
 *
 * Rendering stays dirty-driven, so orbiting costs no uploads. Touches run on
 * the UI thread, which lets the Smart Cursor raycast immediately and feed the
 * HUD without a GL round trip.
 */
class VoxelCanvasView(
    context: Context,
    private val vm: VoxelViewModel
) : GLSurfaceView(context), VoxelSceneRenderer.Host {

    private val renderer = VoxelSceneRenderer(vm, this)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var backgroundArgbColor: Int = 0xFF0E1014.toInt()

    @Volatile
    private var accentArgbColor: Int = 0xFFFF6B4A.toInt()

    @Volatile
    override var viewportWidthPx: Int = 0
        private set

    @Volatile
    override var viewportHeightPx: Int = 0
        private set

    override val backgroundArgb: Int get() = backgroundArgbColor

    override val accentArgb: Int get() = accentArgbColor

    private var animationTickScheduled = false
    private val animationTick = Runnable {
        animationTickScheduled = false
        requestRender()
    }

    private var reticleNdcX = 0f
    private var reticleNdcY = 0f
    private var reticlePlaced = false

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastCentroidX = 0f
    private var lastCentroidY = 0f
    private var lastSpanPx = 1f
    private var maxPointers = 0
    private var gestureTravelPx = 0f
    private var gestureDownTimeMs = 0L
    private val centroid = FloatArray(2)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(DepthAwareConfigChooser())
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        vm.onRenderRequest = { requestRender() }
    }

    // ---- VoxelSceneRenderer.Host -------------------------------------------

    override fun onViewportChanged(width: Int, height: Int) {
        viewportWidthPx = width
        viewportHeightPx = height
        if (!reticlePlaced && width > 0 && height > 0) {
            reticleNdcX = 0f
            reticleNdcY = 0f
            reticlePlaced = true
        }
        post { refreshReticle() }
    }

    /**
     * Water/glass FX advances one frame at a time. Re-arming only while a
     * translucent surface exists keeps `RENDERMODE_WHEN_DIRTY` intact for every
     * other scene, which is what protects battery life.
     */
    override fun onAnimatedFrame() {
        if (animationTickScheduled) return
        animationTickScheduled = true
        postDelayed(animationTick, WATER_TICK_MS)
    }

    // ---- Lifecycle ---------------------------------------------------------

    fun onHostResume() {
        onResume()
    }

    fun onHostPause() {
        onPause()
    }

    fun detachFromViewModel() {
        vm.onRenderRequest = null
        removeCallbacks(animationTick)
        animationTickScheduled = false
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun setViewportBackgroundArgb(argb: Int) {
        backgroundArgbColor = argb
        requestRender()
    }

    /** Colour of the Smart Cursor ghost, face highlight and Y-Slice grid. */
    fun setAccentArgb(argb: Int) {
        accentArgbColor = argb
        requestRender()
    }

    fun queueSync() {
        requestRender()
    }

    fun performPrimaryAction() {
        vm.performPrimary()
        refreshReticle()
    }

    /**
     * Re-raycasts the reticle at its current screen position. The HUD calls this
     * after any action that changes the volume underneath the cursor, so the
     * `(X, Y, Z)` readout and ghost never describe geometry that is gone.
     */
    fun resyncCursor() {
        refreshReticle()
    }

    /** Re-raycasts the reticle. Geometry, camera and slice level all move the hit. */
    private fun refreshReticle() {
        val width = viewportWidthPx
        val height = viewportHeightPx
        if (width <= 0 || height <= 0) return
        val ray = vm.camera.screenToRay(reticleNdcX, reticleNdcY, width.toFloat() / height.toFloat())
        vm.updateHit(
            VoxelNativeEngine.raycast(
                ray,
                maxDistance = VoxelCamera.MAX_DISTANCE,
                ySliceEnabled = true,
                ySliceLevel = vm.effectiveSliceLevel
            )
        )
        requestRender()
    }

    private fun moveReticleTo(xPx: Float, yPx: Float) {
        val clearance = VoxelGestures.reticleClearancePx(
            viewportHeightPx,
            resources.displayMetrics.density
        )
        val ndc = VoxelGestures.reticleNdc(xPx, yPx, viewportWidthPx, viewportHeightPx, clearance)
        reticleNdcX = ndc[0]
        reticleNdcY = ndc[1]
        reticlePlaced = true
        refreshReticle()
    }

    /** Direct tap-to-place: the reticle lands on the finger with zero offset. */
    private fun moveReticleDirectTo(xPx: Float, yPx: Float) {
        val ndc = VoxelGestures.directTapNdc(xPx, yPx, viewportWidthPx, viewportHeightPx)
        reticleNdcX = ndc[0]
        reticleNdcY = ndc[1]
        reticlePlaced = true
        refreshReticle()
    }

    private fun dragReticleBy(deltaXPx: Float, deltaYPx: Float) {
        val ndc = VoxelGestures.dragReticleNdc(
            reticleNdcX, reticleNdcY, deltaXPx, deltaYPx, viewportWidthPx, viewportHeightPx
        )
        reticleNdcX = ndc[0]
        reticleNdcY = ndc[1]
        refreshReticle()
    }

    // ---- Touch -------------------------------------------------------------

    private fun computeCentroid(event: MotionEvent) {
        var sumX = 0f
        var sumY = 0f
        for (index in 0 until event.pointerCount) {
            sumX += event.getX(index)
            sumY += event.getY(index)
        }
        centroid[0] = sumX / event.pointerCount
        centroid[1] = sumY / event.pointerCount
    }

    private fun computeSpan(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 1f
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return max(hypot(dx.toDouble(), dy.toDouble()).toFloat(), 1f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (viewportWidthPx <= 0 || viewportHeightPx <= 0) return true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                maxPointers = 1
                gestureTravelPx = 0f
                gestureDownTimeMs = event.eventTime
                lastTouchX = event.x
                lastTouchY = event.y
                computeCentroid(event)
                lastCentroidX = centroid[0]
                lastCentroidY = centroid[1]
                lastSpanPx = 1f
                if (!reticlePlaced) {
                    if (VoxelGestures.tapAppliesDirectly(vm.cursorMode)) {
                        moveReticleDirectTo(event.x, event.y)
                    } else {
                        moveReticleTo(event.x, event.y)
                    }
                }
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = max(maxPointers, event.pointerCount)
                computeCentroid(event)
                lastCentroidX = centroid[0]
                lastCentroidY = centroid[1]
                lastSpanPx = computeSpan(event)
            }

            MotionEvent.ACTION_MOVE -> {
                maxPointers = max(maxPointers, event.pointerCount)
                handleDrag(event)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                computeCentroid(event)
                lastCentroidX = centroid[0]
                lastCentroidY = centroid[1]
                lastSpanPx = computeSpan(event)
            }

            MotionEvent.ACTION_UP -> {
                handleRelease(event)
                parent?.requestDisallowInterceptTouchEvent(false)
            }

            MotionEvent.ACTION_CANCEL -> {
                maxPointers = 0
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun handleDrag(event: MotionEvent) {
        val nav = VoxelGestures.dragNav(vm.cursorMode, event.pointerCount)
        if (nav == VoxelDragNav.NONE) return

        if (event.pointerCount == 1) {
            val dx = event.x - lastTouchX
            val dy = event.y - lastTouchY
            gestureTravelPx += hypot(dx.toDouble(), dy.toDouble()).toFloat()
            lastTouchX = event.x
            lastTouchY = event.y
            when (nav) {
                VoxelDragNav.GLIDE_RETICLE -> {
                    dragReticleBy(dx, dy)
                    return
                }
                VoxelDragNav.ORBIT -> vm.orbitCamera(dx, dy, viewportHeightPx)
                VoxelDragNav.PAN -> vm.panCamera(dx, dy, viewportHeightPx)
                VoxelDragNav.NONE -> return
            }
            refreshReticle()
            return
        }

        computeCentroid(event)
        val dx = centroid[0] - lastCentroidX
        val dy = centroid[1] - lastCentroidY
        gestureTravelPx += hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (hypot(dx.toDouble(), dy.toDouble()) > 0.5f) {
            when (nav) {
                VoxelDragNav.ORBIT -> {
                    val degrees = VoxelGestures.orbitDeltaDegrees(dx, dy, viewportHeightPx)
                    vm.orbitCameraByDegrees(degrees[0], degrees[1])
                }
                VoxelDragNav.PAN -> vm.panCamera(dx, dy, viewportHeightPx)
                else -> Unit
            }
        }
        // Pan/orbit and pinch are independent inputs, so both run for a
        // two-finger drag: the centroid translates while the span zooms.
        if (VoxelGestures.pinchZoomApplies(vm.cursorMode, event.pointerCount)) {
            val span = computeSpan(event)
            val zoomFactor = VoxelGestures.pinchZoomFactor(lastSpanPx, span)
            if (abs(zoomFactor - 1f) > 0.004f) vm.zoomCamera(zoomFactor)
            lastSpanPx = span
        }
        lastCentroidX = centroid[0]
        lastCentroidY = centroid[1]
        refreshReticle()
    }

    private fun handleRelease(event: MotionEvent) {
        val duration = event.eventTime - gestureDownTimeMs
        val isTap = duration <= VoxelGestures.TAP_MAX_DURATION_MS &&
            gestureTravelPx <= VoxelGestures.TAP_MAX_TRAVEL_PX
        when (VoxelGestures.classifyTap(maxPointers, duration, gestureTravelPx)) {
            VoxelTapAction.UNDO -> vm.undo()
            VoxelTapAction.REDO -> vm.redo()
            VoxelTapAction.NONE -> {
                if (isTap && maxPointers == 1) {
                    if (VoxelGestures.tapAppliesDirectly(vm.cursorMode)) {
                        moveReticleDirectTo(event.x, event.y)
                    }
                    performPrimaryAction()
                }
            }
        }
        maxPointers = 0
    }

    // ---- Offscreen export --------------------------------------------------

    /**
     * Renders a snapshot through the export pipeline. [onPixels] is delivered on
     * the main thread with top-down ARGB ints at the requested size.
     *
     * [yawDeg]/[pitchDeg] temporarily orient the camera (MCP render tool); pass
     * null to keep the live view.
     */
    fun renderSnapshotArgbAsync(
        width: Int,
        height: Int,
        transparent: Boolean,
        yawDeg: Float? = null,
        pitchDeg: Float? = null,
        onPixels: (pixels: IntArray?, width: Int, height: Int) -> Unit
    ) {
        queueEvent {
            val pixels = runCatching {
                renderer.renderSnapshotArgb(width, height, transparent, yawDeg, pitchDeg)
            }
                .onFailure { VoxelGl.logError("snapshot-failed", "Snapshot render failed: ${it.message}") }
                .getOrNull()
            mainHandler.post { onPixels(pixels, width, height) }
        }
    }

    /**
     * Renders a turntable. [onFrame] receives each frame (top-down ABGR ints for
     * the GIF encoder) on the main thread, so the caller can accumulate frames
     * without a second full copy, and [onDone] reports success.
     */
    fun renderTurntableAsync(
        size: Int,
        frameCount: Int,
        transparent: Boolean,
        onFrame: (index: Int, pixels: IntArray) -> Unit,
        onDone: (success: Boolean) -> Unit
    ) {
        queueEvent {
            val ok = runCatching {
                renderer.renderTurntable(size, frameCount, transparent) { index, pixels ->
                    val copy = pixels
                    mainHandler.post { onFrame(index, copy) }
                }
            }.onFailure {
                VoxelGl.logError("turntable-failed", "Turntable render failed: ${it.message}")
            }.getOrDefault(false)
            mainHandler.post { onDone(ok) }
        }
    }

    /** One-line description of the live pipeline, for the export sheet header. */
    fun pipelineDescription(): String = renderer.describePipeline()

    /**
     * Prefers 24-bit depth for a 128-unit volume and degrades instead of failing,
     * because GLSurfaceView's fixed-size chooser throws when no config matches.
     */
    private class DepthAwareConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig? {
            for (candidate in CANDIDATES) {
                val config = pickConfig(egl, display, candidate)
                if (config != null) return config
            }
            return null
        }

        private fun pickConfig(egl: EGL10, display: EGLDisplay, spec: IntArray): EGLConfig? {
            val attributes = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL10.EGL_RED_SIZE, spec[0],
                EGL10.EGL_GREEN_SIZE, spec[1],
                EGL10.EGL_BLUE_SIZE, spec[2],
                EGL10.EGL_ALPHA_SIZE, spec[3],
                EGL10.EGL_DEPTH_SIZE, spec[4],
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val ok = egl.eglChooseConfig(display, attributes, configs, 1, count)
            if (!ok || count[0] <= 0) return null
            return configs[0]
        }

        private companion object {
            val CANDIDATES = listOf(
                intArrayOf(8, 8, 8, 8, 24),
                intArrayOf(8, 8, 8, 0, 24),
                intArrayOf(8, 8, 8, 8, 16),
                intArrayOf(8, 8, 8, 0, 16),
                intArrayOf(5, 6, 5, 0, 16)
            )
        }
    }

    private companion object {
        /** ~30 fps water ripple ticks, only while a translucent surface exists. */
        const val WATER_TICK_MS = 33L
    }
}
