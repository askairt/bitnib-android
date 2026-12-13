package com.bitnib.studio.voxel.render

import android.content.Context
import android.opengl.EGLExt
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.VoxelBox
import com.bitnib.studio.voxel.VoxelCell
import com.bitnib.studio.voxel.VoxelColor
import com.bitnib.studio.voxel.VoxelCursorMode
import com.bitnib.studio.voxel.VoxelRaycastHit
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.ui.VoxelViewModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * GLES 3.0 viewport for the voxel document.
 *
 * Rendering is dirty-driven: the native revision counter decides when chunk
 * meshes and the palette LUT are re-synced, so orbiting costs no uploads.
 * Touches run on the UI thread, which lets the Smart Cursor raycast immediately
 * and feed the HUD without a GL round trip.
 */
class VoxelCanvasView(
    context: Context,
    private val vm: VoxelViewModel
) : GLSurfaceView(context) {

    private val renderer = VoxelRenderer()

    @Volatile
    private var backgroundArgb: Int = 0xFF0E1014.toInt()

    @Volatile
    private var accentArgb: Int = 0xFFFF6B4A.toInt()

    @Volatile
    private var viewportWidthPx: Int = 0

    @Volatile
    private var viewportHeightPx: Int = 0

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

    fun onHostResume() {
        onResume()
    }

    fun onHostPause() {
        onPause()
    }

    fun detachFromViewModel() {
        vm.onRenderRequest = null
    }

    fun setViewportBackgroundArgb(argb: Int) {
        backgroundArgb = argb
        requestRender()
    }

    /** Colour of the Smart Cursor ghost, face highlight and Y-Slice grid. */
    fun setAccentArgb(argb: Int) {
        accentArgb = argb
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
                    if (vm.cursorMode == VoxelCursorMode.ORBIT) {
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
                when (event.pointerCount) {
                    1 -> {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        gestureTravelPx += hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        lastTouchX = event.x
                        lastTouchY = event.y
                        if (vm.cursorMode == VoxelCursorMode.SMART_CURSOR) {
                            dragReticleBy(dx, dy)
                        } else {
                            vm.orbitCamera(dx, dy, viewportHeightPx)
                            refreshReticle()
                        }
                    }

                    2 -> {
                        computeCentroid(event)
                        val span = computeSpan(event)
                        val centroidDx = centroid[0] - lastCentroidX
                        val centroidDy = centroid[1] - lastCentroidY
                        gestureTravelPx += hypot(centroidDx.toDouble(), centroidDy.toDouble()).toFloat()
                        val zoomFactor = VoxelGestures.pinchZoomFactor(lastSpanPx, span)
                        if (abs(zoomFactor - 1f) > 0.004f) vm.zoomCamera(zoomFactor)
                        if (hypot(centroidDx.toDouble(), centroidDy.toDouble()) > 1.0) {
                            val degrees = VoxelGestures.orbitDeltaDegrees(
                                centroidDx, centroidDy, viewportHeightPx
                            )
                            vm.camera.orbit(degrees[0], degrees[1])
                        }
                        lastCentroidX = centroid[0]
                        lastCentroidY = centroid[1]
                        lastSpanPx = span
                        refreshReticle()
                    }

                    else -> {
                        computeCentroid(event)
                        val dx = centroid[0] - lastCentroidX
                        val dy = centroid[1] - lastCentroidY
                        gestureTravelPx += hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        vm.panCamera(dx, dy, viewportHeightPx)
                        lastCentroidX = centroid[0]
                        lastCentroidY = centroid[1]
                        refreshReticle()
                    }
                }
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

    private fun handleRelease(event: MotionEvent) {
        val duration = event.eventTime - gestureDownTimeMs
        val isTap = duration <= VoxelGestures.TAP_MAX_DURATION_MS &&
            gestureTravelPx <= VoxelGestures.TAP_MAX_TRAVEL_PX
        when (VoxelGestures.classifyTap(maxPointers, duration, gestureTravelPx)) {
            VoxelTapAction.UNDO -> vm.undo()
            VoxelTapAction.REDO -> vm.redo()
            VoxelTapAction.NONE -> {
                if (isTap && maxPointers == 1) {
                    if (vm.cursorMode == VoxelCursorMode.ORBIT) moveReticleDirectTo(event.x, event.y)
                    performPrimaryAction()
                }
            }
        }
        maxPointers = 0
    }

    private fun onViewportChanged(width: Int, height: Int) {
        viewportWidthPx = width
        viewportHeightPx = height
        if (!reticlePlaced && width > 0 && height > 0) {
            reticleNdcX = 0f
            reticleNdcY = 0f
            reticlePlaced = true
        }
        post { refreshReticle() }
    }

    private inner class VoxelRenderer : Renderer {
        private val chunks = HashMap<ChunkKey, ChunkBuffers>()
        // A 5-wide sphere brush mirrored on all three axes is ~1000 ghost cubes,
        // so the overlay sinks are sized for that worst case and never truncate.
        private val lineBatch = LineBatch(262_144)
        private val faceBatch = FaceBatch(131_072)

        private var voxelProgram = 0
        private var lineProgram = 0
        private var flatProgram = 0
        private var paletteTexture = 0
        private var lineVbo = 0
        private var faceVbo = 0

        private var syncedRevision = -1L
        private var meshedRevision = -1L
        private var syncedWidth = -1
        private var syncedHeight = -1
        private var syncedDepth = -1

        private var uViewProjVoxel = 0
        private var uCameraPosVoxel = 0
        private var uSunDirVoxel = 0
        private var uSunColorVoxel = 0
        private var uSkyColorVoxel = 0
        private var uGroundColorVoxel = 0
        private var uAoEnabledVoxel = 0
        private var uUnlitVoxel = 0
        private var uPaletteVoxel = 0
        private var uViewProjLine = 0
        private var uViewProjFlat = 0
        private var uColorFlat = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            voxelProgram = buildProgram(VOXEL_VERTEX_SHADER, VOXEL_FRAGMENT_SHADER)
            lineProgram = buildProgram(LINE_VERTEX_SHADER, LINE_FRAGMENT_SHADER)
            flatProgram = buildProgram(FLAT_VERTEX_SHADER, FLAT_FRAGMENT_SHADER)
            cacheUniforms()
            createPaletteTexture()

            val buffers = IntArray(2)
            GLES30.glGenBuffers(2, buffers, 0)
            lineVbo = buffers[0]
            faceVbo = buffers[1]

            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)
            GLES30.glFrontFace(GLES30.GL_CCW)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

            releaseChunks()
            // A lost context took every VBO with it, so ask the engine for a full remesh.
            VoxelNativeEngine.markAllChunksDirty()
            syncedRevision = -1L
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES30.glViewport(0, 0, width, height)
            onViewportChanged(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val bg = VoxelColor.argbFloats(backgroundArgb)
            GLES30.glClearColor(bg[0], bg[1], bg[2], 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            val width = viewportWidthPx
            val height = viewportHeightPx
            if (width <= 0 || height <= 0) return
            syncIfNeeded()

            val aspect = width.toFloat() / height.toFloat()
            val viewProj = vm.camera.viewProjection(aspect)
            val eye = vm.camera.eye()

            drawChunks(viewProj, eye, translucentPass = false)
            drawOverlays(viewProj)
            drawChunks(viewProj, eye, translucentPass = true)
        }

        private fun syncIfNeeded() {
            val liveRevision = VoxelNativeEngine.revision.value
            if (liveRevision == syncedRevision) return
            syncedRevision = liveRevision
            uploadPaletteLut(VoxelNativeEngine.paletteLut())
        }

        private fun drawChunks(viewProj: FloatArray, eye: Vec3, translucentPass: Boolean) {
            val info = vm.info
            if (info.width != syncedWidth || info.height != syncedHeight || info.depth != syncedDepth) {
                syncedWidth = info.width
                syncedHeight = info.height
                syncedDepth = info.depth
                releaseChunks()
            }
            val liveRevision = VoxelNativeEngine.revision.value
            if (liveRevision != meshedRevision) {
                meshedRevision = liveRevision
                for (chunk in VoxelNativeEngine.meshDirtyChunks()) uploadChunk(chunk)
            }
            if (chunks.isEmpty()) return

            GLES30.glUseProgram(voxelProgram)
            GLES30.glUniformMatrix4fv(uViewProjVoxel, 1, false, viewProj, 0)
            GLES30.glUniform3f(uCameraPosVoxel, eye.x, eye.y, eye.z)
            GLES30.glUniform3f(uSunDirVoxel, SUN_DIRECTION[0], SUN_DIRECTION[1], SUN_DIRECTION[2])
            GLES30.glUniform3f(uSunColorVoxel, SUN_COLOR[0], SUN_COLOR[1], SUN_COLOR[2])
            GLES30.glUniform3f(uSkyColorVoxel, SKY_COLOR[0], SKY_COLOR[1], SKY_COLOR[2])
            GLES30.glUniform3f(uGroundColorVoxel, GROUND_COLOR[0], GROUND_COLOR[1], GROUND_COLOR[2])
            GLES30.glUniform1f(uAoEnabledVoxel, if (vm.aoEnabled) 1f else 0f)
            GLES30.glUniform1f(uUnlitVoxel, if (vm.unlitFast) 1f else 0f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
            GLES30.glUniform1i(uPaletteVoxel, 0)

            if (translucentPass) {
                GLES30.glDepthMask(false)
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            }

            for (buffers in chunks.values) {
                val mesh = if (translucentPass) buffers.translucent else buffers.opaque
                if (mesh.indexCount <= 0 || mesh.vbo == 0) continue
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vbo)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VERTEX_STRIDE, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, VERTEX_STRIDE, 12)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
                GLES30.glDisableVertexAttribArray(0)
                GLES30.glDisableVertexAttribArray(1)
            }

            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

            if (translucentPass) {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glDepthMask(true)
            }
        }

        private fun drawOverlays(viewProj: FloatArray) {
            val info = vm.info
            val gridStep = if (max(info.width, info.depth) > 32) 16 else 8
            val inkArgb = VoxelColor.badgeTextArgb(backgroundArgb)
            val accent = accentArgb

            lineBatch.reset()
            lineBatch.grid(gridStep, -0.012f, info.width, info.depth, VoxelColor.withAlpha(inkArgb, 0.2f), 4)
            lineBatch.box(
                0f, 0f, 0f,
                info.width.toFloat(), info.height.toFloat(), info.depth.toFloat(),
                VoxelColor.withAlpha(inkArgb, 0.36f)
            )
            if (vm.ySliceEnabled) {
                lineBatch.grid(
                    gridStep, vm.ySliceLevel + 0.008f, info.width, info.depth,
                    VoxelColor.withAlpha(accent, 0.5f), 4
                )
            }

            for (axis in vm.symmetryPlanes()) {
                lineBatch.mirrorOutline(
                    axis,
                    symmetryPlaneCoordinate(axis, info.width, info.height, info.depth),
                    info.width,
                    info.height,
                    info.depth,
                    VoxelColor.withAlpha(accent, 0.42f)
                )
            }

            val reticle = vm.reticleCells
            reticle.forEachIndexed { index, cell ->
                val inset = if (index == 0) 0.04f else 0.16f
                val alpha = if (index == 0) 0.95f else 0.4f
                lineBatch.box(
                    cell.x + inset, cell.y + inset, cell.z + inset,
                    cell.x + 1f - inset, cell.y + 1f - inset, cell.z + 1f - inset,
                    VoxelColor.withAlpha(accent, alpha)
                )
            }

            // Anchored Box/Line ghosts are outlines first: they stay readable even
            // when the selection is far larger than the ghost-face budget.
            val linePreview = vm.previewLineCells
            for (cell in linePreview) {
                lineBatch.box(
                    cell.x + 0.14f, cell.y + 0.14f, cell.z + 0.14f,
                    cell.x + 0.86f, cell.y + 0.86f, cell.z + 0.86f,
                    VoxelColor.withAlpha(accent, 0.75f)
                )
            }
            val previewVolume = vm.previewBox
            if (previewVolume != null) {
                lineBatch.box(
                    previewVolume.min.x.toFloat(), previewVolume.min.y.toFloat(), previewVolume.min.z.toFloat(),
                    previewVolume.max.x + 1f, previewVolume.max.y + 1f, previewVolume.max.z + 1f,
                    VoxelColor.withAlpha(accent, 0.95f)
                )
                val cavity = hollowCavity(previewVolume)
                if (cavity != null) {
                    lineBatch.box(
                        cavity.min.x.toFloat(), cavity.min.y.toFloat(), cavity.min.z.toFloat(),
                        cavity.max.x + 1f, cavity.max.y + 1f, cavity.max.z + 1f,
                        VoxelColor.withAlpha(accent, 0.45f)
                    )
                }
            }

            val hit = vm.hit
            if (hit != null && hit.hit) {
                if (!hit.isGroundPlane) lineBatch.faceHighlight(hit, VoxelColor.withAlpha(accent, 0.9f))
                lineBatch.normalIndicator(hit, VoxelColor.withAlpha(accent, 0.85f))
            }
            drawLines(viewProj)

            drawFacePass(viewProj, VoxelColor.ghostArgb(accent, 0.24f)) {
                for (cell in reticle) {
                    faceBatch.cube(
                        cell.x + 0.07f, cell.y + 0.07f, cell.z + 0.07f,
                        cell.x + 0.93f, cell.y + 0.93f, cell.z + 0.93f
                    )
                }
                for (cell in linePreview) {
                    faceBatch.cube(
                        cell.x + 0.18f, cell.y + 0.18f, cell.z + 0.18f,
                        cell.x + 0.82f, cell.y + 0.82f, cell.z + 0.82f
                    )
                }
                if (previewVolume != null) {
                    faceBatch.cube(
                        previewVolume.min.x + 0.02f, previewVolume.min.y + 0.02f, previewVolume.min.z + 0.02f,
                        previewVolume.max.x + 0.98f, previewVolume.max.y + 0.98f, previewVolume.max.z + 0.98f
                    )
                    val cavity = hollowCavity(previewVolume)
                    if (cavity != null) {
                        faceBatch.cube(
                            cavity.min.x + 0.02f, cavity.min.y + 0.02f, cavity.min.z + 0.02f,
                            cavity.max.x + 0.98f, cavity.max.y + 0.98f, cavity.max.z + 0.98f
                        )
                    }
                }
            }

            drawFacePass(viewProj, VoxelColor.ghostArgb(accent, 0.10f)) {
                for (axis in vm.symmetryPlanes()) {
                    faceBatch.mirrorPlane(
                        axis,
                        symmetryPlaneCoordinate(axis, info.width, info.height, info.depth),
                        info.width,
                        info.height,
                        info.depth
                    )
                }
            }
        }

        /** Runs one translucent geometry pass with a single flat colour. */
        private fun drawFacePass(viewProj: FloatArray, argb: Int, emit: () -> Unit) {
            faceBatch.reset()
            emit()
            if (faceBatch.vertexCount == 0) return
            drawFaces(viewProj, VoxelColor.argbFloats(argb))
        }

        /** Inner wall outline for a hollow Box preview; null when it is solid. */
        private fun hollowCavity(box: VoxelBox): VoxelBox? {
            if (!vm.boxHollow) return null
            if (box.sizeX < 3 || box.sizeY < 3 || box.sizeZ < 3) return null
            return VoxelBox(
                VoxelCell(box.min.x + 1, box.min.y + 1, box.min.z + 1),
                VoxelCell(box.max.x - 1, box.max.y - 1, box.max.z - 1)
            )
        }

        private fun drawLines(viewProj: FloatArray) {
            if (lineBatch.vertexCount == 0) return
            GLES30.glUseProgram(lineProgram)
            GLES30.glUniformMatrix4fv(uViewProjLine, 1, false, viewProj, 0)
            GLES30.glDepthMask(false)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, lineBatch.byteCount, lineBatch.prepare(), GLES30.GL_STREAM_DRAW
            )
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, LINE_STRIDE, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, LINE_STRIDE, 12)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, lineBatch.vertexCount)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glDepthMask(true)
        }

        private fun drawFaces(viewProj: FloatArray, rgba: FloatArray) {
            if (faceBatch.vertexCount == 0) return
            GLES30.glUseProgram(flatProgram)
            GLES30.glUniformMatrix4fv(uViewProjFlat, 1, false, viewProj, 0)
            GLES30.glUniform4f(uColorFlat, rgba[0], rgba[1], rgba[2], rgba[3])
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, faceVbo)
            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, faceBatch.byteCount, faceBatch.prepare(), GLES30.GL_STREAM_DRAW
            )
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, faceBatch.vertexCount)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glDepthMask(true)
        }

        private fun uploadChunk(data: ChunkMeshData) {
            val buffers = chunks.getOrPut(ChunkKey(data.cx, data.cy, data.cz)) { ChunkBuffers() }
            uploadMesh(buffers.opaque, data.opaqueVertices, data.opaqueIndices)
            uploadMesh(buffers.translucent, data.translucentVertices, data.translucentIndices)
        }

        private fun uploadMesh(target: MeshBuffers, vertices: FloatArray, indices: IntArray) {
            if (indices.isEmpty() || vertices.isEmpty()) {
                if (target.vbo != 0 || target.ibo != 0) {
                    val ids = intArrayOf(target.vbo, target.ibo)
                    GLES30.glDeleteBuffers(2, ids, 0)
                    target.vbo = 0
                    target.ibo = 0
                }
                target.indexCount = 0
                return
            }
            if (target.vbo == 0 || target.ibo == 0) {
                val ids = IntArray(2)
                GLES30.glGenBuffers(2, ids, 0)
                target.vbo = ids[0]
                target.ibo = ids[1]
            }
            val vertexBuffer = ByteBuffer
                .allocateDirect(vertices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            vertexBuffer.put(vertices)
            vertexBuffer.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, target.vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vertexBuffer, GLES30.GL_STATIC_DRAW)

            val indexBuffer = ByteBuffer
                .allocateDirect(indices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asIntBuffer()
            indexBuffer.put(indices)
            indexBuffer.position(0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, target.ibo)
            GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, indexBuffer, GLES30.GL_STATIC_DRAW
            )

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            target.indexCount = indices.size
        }

        private fun releaseChunks() {
            for (buffers in chunks.values) {
                for (mesh in listOf(buffers.opaque, buffers.translucent)) {
                    if (mesh.vbo == 0 && mesh.ibo == 0) continue
                    val ids = intArrayOf(mesh.vbo, mesh.ibo)
                    GLES30.glDeleteBuffers(2, ids, 0)
                    mesh.vbo = 0
                    mesh.ibo = 0
                    mesh.indexCount = 0
                }
            }
            chunks.clear()
            meshedRevision = -1L
        }

        private fun createPaletteTexture() {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            paletteTexture = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            uploadPaletteLut(VoxelNativeEngine.paletteLut())
        }

        private fun uploadPaletteLut(lut: ByteArray) {
            if (paletteTexture == 0) return
            val expected = VoxelNativeEngine.LUT_BYTES
            val bytes = if (lut.size == expected) lut else ByteArray(expected)
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buffer.put(bytes)
            buffer.position(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
                VoxelNativeEngine.LUT_WIDTH, VoxelNativeEngine.LUT_HEIGHT, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer
            )
        }

        private fun cacheUniforms() {
            uViewProjVoxel = GLES30.glGetUniformLocation(voxelProgram, "uViewProj")
            uCameraPosVoxel = GLES30.glGetUniformLocation(voxelProgram, "uCameraPos")
            uSunDirVoxel = GLES30.glGetUniformLocation(voxelProgram, "uSunDir")
            uSunColorVoxel = GLES30.glGetUniformLocation(voxelProgram, "uSunColor")
            uSkyColorVoxel = GLES30.glGetUniformLocation(voxelProgram, "uSkyColor")
            uGroundColorVoxel = GLES30.glGetUniformLocation(voxelProgram, "uGroundColor")
            uAoEnabledVoxel = GLES30.glGetUniformLocation(voxelProgram, "uAoEnabled")
            uUnlitVoxel = GLES30.glGetUniformLocation(voxelProgram, "uUnlit")
            uPaletteVoxel = GLES30.glGetUniformLocation(voxelProgram, "uPalette")
            uViewProjLine = GLES30.glGetUniformLocation(lineProgram, "uViewProj")
            uViewProjFlat = GLES30.glGetUniformLocation(flatProgram, "uViewProj")
            uColorFlat = GLES30.glGetUniformLocation(flatProgram, "uColor")
        }

        private fun buildProgram(vertexSource: String, fragmentSource: String): Int {
            val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
            val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vertexShader)
            GLES30.glAttachShader(program, fragmentShader)
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw IllegalStateException("Voxel shader link failed: $log")
            }
            GLES30.glDeleteShader(vertexShader)
            GLES30.glDeleteShader(fragmentShader)
            return program
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("Voxel shader compile failed: $log")
            }
            return shader
        }
    }

    /**
     * Prefers 24-bit depth for a 128-unit volume and degrades instead of failing,
     * because GLSurfaceView's fixed-size chooser throws when no config matches.
     */
    private class DepthAwareConfigChooser : GLSurfaceView.EGLConfigChooser {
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

    private data class ChunkKey(val cx: Int, val cy: Int, val cz: Int)

    private class MeshBuffers {
        var vbo = 0
        var ibo = 0
        var indexCount = 0
    }

    private class ChunkBuffers {
        val opaque = MeshBuffers()
        val translucent = MeshBuffers()
    }

    /**
     * Reusable vertex sink for overlay geometry. Direct buffers keep the
     * per-frame cost at zero allocations.
     */
    private class LineBatch(capacityFloats: Int) {
        private val buffer: FloatBuffer = ByteBuffer
            .allocateDirect(capacityFloats * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private var count = 0

        val vertexCount: Int get() = count / LINE_FLOATS

        val byteCount: Int get() = count * 4

        fun reset() {
            count = 0
            buffer.limit(buffer.capacity())
        }

        fun prepare(): FloatBuffer {
            buffer.position(0)
            buffer.limit(count)
            return buffer
        }

        private fun put(value: Float) {
            if (count >= buffer.capacity()) return
            buffer.put(count++, value)
        }

        private fun add(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
            if (count + LINE_FLOATS > buffer.capacity()) return
            put(x)
            put(y)
            put(z)
            put(r)
            put(g)
            put(b)
            put(a)
        }

        fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, argb: Int) {
            val color = VoxelColor.argbFloats(argb)
            add(x0, y0, z0, color[0], color[1], color[2], color[3])
            add(x1, y1, z1, color[0], color[1], color[2], color[3])
        }

        fun box(minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float, argb: Int) {
            line(minX, minY, minZ, maxX, minY, minZ, argb)
            line(maxX, minY, minZ, maxX, minY, maxZ, argb)
            line(maxX, minY, maxZ, minX, minY, maxZ, argb)
            line(minX, minY, maxZ, minX, minY, minZ, argb)
            line(minX, maxY, minZ, maxX, maxY, minZ, argb)
            line(maxX, maxY, minZ, maxX, maxY, maxZ, argb)
            line(maxX, maxY, maxZ, minX, maxY, maxZ, argb)
            line(minX, maxY, maxZ, minX, maxY, minZ, argb)
            line(minX, minY, minZ, minX, maxY, minZ, argb)
            line(maxX, minY, minZ, maxX, maxY, minZ, argb)
            line(maxX, minY, maxZ, maxX, maxY, maxZ, argb)
            line(minX, minY, maxZ, minX, maxY, maxZ, argb)
        }

        /** Every `majorEvery`-th line stays at full strength; the rest fade back. */
        fun grid(step: Int, planeY: Float, width: Int, depth: Int, argb: Int, majorEvery: Int) {
            val safeStep = step.coerceAtLeast(1)
            val minorArgb = VoxelColor.withAlpha(argb, VoxelColor.alpha(argb) / 255f * 0.4f)
            var index = 0
            var x = 0
            while (x <= width) {
                val color = if (index % majorEvery == 0) argb else minorArgb
                line(x.toFloat(), planeY, 0f, x.toFloat(), planeY, depth.toFloat(), color)
                x += safeStep
                index++
            }
            index = 0
            var z = 0
            while (z <= depth) {
                val color = if (index % majorEvery == 0) argb else minorArgb
                line(0f, planeY, z.toFloat(), width.toFloat(), planeY, z.toFloat(), color)
                z += safeStep
                index++
            }
        }

        /** Outline of the exact voxel face the hit normal points through. */
        fun faceHighlight(hit: VoxelRaycastHit, argb: Int) {
            val minX = hit.voxelX.toFloat()
            val minY = hit.voxelY.toFloat()
            val minZ = hit.voxelZ.toFloat()
            val maxX = minX + 1f
            val maxY = minY + 1f
            val maxZ = minZ + 1f
            val epsilon = 0.004f
            val axis: Int
            val plane: Float
            if (hit.normalX != 0) {
                axis = 0
                plane = if (hit.normalX > 0) maxX + epsilon else minX - epsilon
            } else if (hit.normalY != 0) {
                axis = 1
                plane = if (hit.normalY > 0) maxY + epsilon else minY - epsilon
            } else {
                axis = 2
                plane = if (hit.normalZ > 0) maxZ + epsilon else minZ - epsilon
            }
            when (axis) {
                0 -> {
                    line(plane, minY, minZ, plane, maxY, minZ, argb)
                    line(plane, maxY, minZ, plane, maxY, maxZ, argb)
                    line(plane, maxY, maxZ, plane, minY, maxZ, argb)
                    line(plane, minY, maxZ, plane, minY, minZ, argb)
                }
                1 -> {
                    line(minX, plane, minZ, maxX, plane, minZ, argb)
                    line(maxX, plane, minZ, maxX, plane, maxZ, argb)
                    line(maxX, plane, maxZ, minX, plane, maxZ, argb)
                    line(minX, plane, maxZ, minX, plane, minZ, argb)
                }
                else -> {
                    line(minX, minY, plane, maxX, minY, plane, argb)
                    line(maxX, minY, plane, maxX, maxY, plane, argb)
                    line(maxX, maxY, plane, minX, maxY, plane, argb)
                    line(minX, maxY, plane, minX, minY, plane, argb)
                }
            }
        }

        fun normalIndicator(hit: VoxelRaycastHit, argb: Int) {
            val centerX = hit.voxelX + 0.5f
            val centerY = hit.voxelY + 0.5f
            val centerZ = hit.voxelZ + 0.5f
            line(
                centerX, centerY, centerZ,
                centerX + hit.normalX * 0.85f,
                centerY + hit.normalY * 0.85f,
                centerZ + hit.normalZ * 0.85f,
                argb
            )
        }

        /** Border of the symmetry mirror plane, so an active mirror is legible. */
        fun mirrorOutline(
            axis: AxisLock,
            coordinate: Float,
            width: Int,
            height: Int,
            depth: Int,
            argb: Int
        ) {
            val maxX = width.toFloat()
            val maxY = height.toFloat()
            val maxZ = depth.toFloat()
            when (axis) {
                AxisLock.X -> {
                    line(coordinate, 0f, 0f, coordinate, maxY, 0f, argb)
                    line(coordinate, maxY, 0f, coordinate, maxY, maxZ, argb)
                    line(coordinate, maxY, maxZ, coordinate, 0f, maxZ, argb)
                    line(coordinate, 0f, maxZ, coordinate, 0f, 0f, argb)
                }
                AxisLock.Y -> {
                    line(0f, coordinate, 0f, maxX, coordinate, 0f, argb)
                    line(maxX, coordinate, 0f, maxX, coordinate, maxZ, argb)
                    line(maxX, coordinate, maxZ, 0f, coordinate, maxZ, argb)
                    line(0f, coordinate, maxZ, 0f, coordinate, 0f, argb)
                }
                AxisLock.Z -> {
                    line(0f, 0f, coordinate, maxX, 0f, coordinate, argb)
                    line(maxX, 0f, coordinate, maxX, maxY, coordinate, argb)
                    line(maxX, maxY, coordinate, 0f, maxY, coordinate, argb)
                    line(0f, maxY, coordinate, 0f, 0f, coordinate, argb)
                }
                AxisLock.NONE -> Unit
            }
        }
    }

    /** Triangle sink for the translucent ghost voxels; 3 floats per vertex. */
    private class FaceBatch(capacityFloats: Int) {
        private val buffer: FloatBuffer = ByteBuffer
            .allocateDirect(capacityFloats * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private var count = 0

        val vertexCount: Int get() = count / 3

        val byteCount: Int get() = count * 4

        fun reset() {
            count = 0
            buffer.limit(buffer.capacity())
        }

        fun prepare(): FloatBuffer {
            buffer.position(0)
            buffer.limit(count)
            return buffer
        }

        private fun add(x: Float, y: Float, z: Float) {
            if (count + 3 > buffer.capacity()) return
            buffer.put(count++, x)
            buffer.put(count++, y)
            buffer.put(count++, z)
        }

        private fun quad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float
        ) {
            add(x0, y0, z0)
            add(x1, y1, z1)
            add(x2, y2, z2)
            add(x0, y0, z0)
            add(x2, y2, z2)
            add(x3, y3, z3)
        }

        fun cube(
            minX: Float, minY: Float, minZ: Float,
            maxX: Float, maxY: Float, maxZ: Float
        ) {
            quad(minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ)
            quad(maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ)
            quad(maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ)
            quad(minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ)
            quad(minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ)
            quad(minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ)
        }

        /** One translucent quad spanning the volume at a symmetry mirror plane. */
        fun mirrorPlane(
            axis: AxisLock,
            coordinate: Float,
            width: Int,
            height: Int,
            depth: Int
        ) {
            val maxX = width.toFloat()
            val maxY = height.toFloat()
            val maxZ = depth.toFloat()
            when (axis) {
                AxisLock.X -> quad(
                    coordinate, 0f, 0f,
                    coordinate, maxY, 0f,
                    coordinate, maxY, maxZ,
                    coordinate, 0f, maxZ
                )
                AxisLock.Y -> quad(
                    0f, coordinate, 0f,
                    maxX, coordinate, 0f,
                    maxX, coordinate, maxZ,
                    0f, coordinate, maxZ
                )
                AxisLock.Z -> quad(
                    0f, 0f, coordinate,
                    maxX, 0f, coordinate,
                    maxX, maxY, coordinate,
                    0f, maxY, coordinate
                )
                AxisLock.NONE -> Unit
            }
        }
    }

    private companion object {
        const val VERTEX_STRIDE = 16
        const val LINE_STRIDE = 28
        const val LINE_FLOATS = 7

        val SUN_DIRECTION = floatArrayOf(0.42f, 0.78f, 0.46f)
        val SUN_COLOR = floatArrayOf(1.05f, 0.98f, 0.88f)
        val SKY_COLOR = floatArrayOf(0.42f, 0.48f, 0.60f)
        val GROUND_COLOR = floatArrayOf(0.16f, 0.14f, 0.13f)

        /**
         * Mirror plane sits between the two mirrored cells, which is the volume
         * midpoint for both even and odd dimensions.
         */
        fun symmetryPlaneCoordinate(axis: AxisLock, width: Int, height: Int, depth: Int): Float =
            when (axis) {
                AxisLock.X -> width / 2f
                AxisLock.Y -> height / 2f
                AxisLock.Z -> depth / 2f
                AxisLock.NONE -> 0f
            }
    }
}

private const val VOXEL_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in float aAttr;
uniform mat4 uViewProj;
out vec3 vWorldPos;
out vec3 vNormal;
out float vAo;
flat out int vSlot;
void main() {
    int attr = floatBitsToInt(aAttr);
    int slot = attr & 0xFF;
    int ao = (attr >> 8) & 0x3;
    int face = (attr >> 10) & 0x7;
    vec3 n = vec3(0.0, 1.0, 0.0);
    if (face == 0) n = vec3(1.0, 0.0, 0.0);
    else if (face == 1) n = vec3(-1.0, 0.0, 0.0);
    else if (face == 2) n = vec3(0.0, 1.0, 0.0);
    else if (face == 3) n = vec3(0.0, -1.0, 0.0);
    else if (face == 4) n = vec3(0.0, 0.0, 1.0);
    else if (face == 5) n = vec3(0.0, 0.0, -1.0);
    vNormal = n;
    vAo = float(ao) / 3.0;
    vSlot = slot;
    vWorldPos = aPos;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

private const val VOXEL_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in highp vec3 vWorldPos;
in vec3 vNormal;
in float vAo;
flat in int vSlot;
uniform sampler2D uPalette;
uniform highp vec3 uCameraPos;
uniform highp vec3 uSunDir;
uniform highp vec3 uSunColor;
uniform highp vec3 uSkyColor;
uniform highp vec3 uGroundColor;
uniform float uAoEnabled;
uniform float uUnlit;
out vec4 fragColor;
void main() {
    float u = (float(vSlot) + 0.5) / 256.0;
    vec4 base = texture(uPalette, vec2(u, 0.25));
    vec4 params = texture(uPalette, vec2(u, 0.75));
    float roughness = clamp(params.r, 0.04, 1.0);
    float metallic = params.g;
    float emission = params.b;
    float opacity = params.a;
    if (opacity < 0.01) discard;

    float ao = mix(1.0, mix(0.42, 1.0, vAo), uAoEnabled);
    vec3 N = normalize(vNormal);
    vec3 result;
    if (uUnlit > 0.5) {
        result = base.rgb * ao;
    } else {
        vec3 L = normalize(uSunDir);
        vec3 V = normalize(uCameraPos - vWorldPos);
        vec3 H = normalize(L + V);
        float ndl = max(dot(N, L), 0.0);
        vec3 ambient = mix(uGroundColor, uSkyColor, N.y * 0.5 + 0.5) * ao;
        vec3 diffuse = base.rgb * (ambient + uSunColor * ndl) * mix(1.0, 0.12, metallic);
        float shininess = mix(4.0, 96.0, 1.0 - roughness);
        float spec = pow(max(dot(N, H), 0.0), shininess) * mix(0.04, 1.0, metallic) * (1.0 - roughness * 0.6);
        result = diffuse + uSunColor * spec + base.rgb * emission;
    }
    fragColor = vec4(result, opacity);
}
"""

private const val LINE_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
uniform mat4 uViewProj;
out vec4 vColor;
void main() {
    vColor = aColor;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

private const val LINE_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec4 vColor;
out vec4 fragColor;
void main() {
    fragColor = vColor;
}
"""

private const val FLAT_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
void main() {
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

private const val FLAT_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
uniform vec4 uColor;
out vec4 fragColor;
void main() {
    fragColor = uColor;
}
"""
