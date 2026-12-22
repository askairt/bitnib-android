package com.bitnib.studio.canvas

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import com.bitnib.studio.engine.NativeEngine
import com.bitnib.studio.ui.StudioColors
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class CanvasTool {
    PENCIL,
    ERASER,
    EYEDROPPER,
    BUCKET,
    LINE,
    RECT,
    ELLIPSE,
    SHADING,
    DITHER,
    SELECT,
    WAND,
    LASSO,
    STAMP
}

data class CanvasConfig(
    val tool: CanvasTool = CanvasTool.PENCIL,
    val colorArgb: Int = 0xFFFF6B4A.toInt(),
    val brushSize: Int = 1,
    val pixelPerfect: Boolean = true,
    val symmetryH: Boolean = false,
    val symmetryV: Boolean = false,
    val tiled: Boolean = false,
    val virtualCursor: Boolean = true,
    val onionMode: Int = 0, // 0 = off, 1 = prev ghost frame, 2 = prev + next
    val showGrid: Boolean = true,
    val tilePreview3x3: Boolean = false,
    val tileGridSize: Int = 0, // 0 = off, 8, 16, 32
    val refOpacity: Float = 0.4f,
    val refVisible: Boolean = true,
    val bgArgb: Int = 0xFF0E1014.toInt()
)

/**
 * OpenGL ES 2.0 SurfaceView rendering a crisp GL_NEAREST pixel canvas with
 * transparency checkerboard, pixel grid, symmetry guides, virtual crosshair,
 * pinch/pan, 2-finger Undo, and 3-finger Redo.
 */
class PixelCanvasView(
    context: Context,
    private val onPickColor: (Int) -> Unit,
    private val onUndoGesture: () -> Unit,
    private val onRedoGesture: () -> Unit,
    private val onHoverPixelChanged: (Int, Int) -> Unit
) : GLSurfaceView(context) {

    @Volatile
    var config: CanvasConfig = CanvasConfig()
        set(value) {
            val prevTool = field.tool
            field = value
            if (prevTool != value.tool &&
                value.tool != CanvasTool.SELECT &&
                value.tool != CanvasTool.WAND &&
                value.tool != CanvasTool.LASSO
            ) {
                NativeEngine.commitFloatingSelection()
            }
            requestSyncAndRender()
        }

    @Volatile
    private var syncedRevision: Long = -1L

    @Volatile
    private var spriteW: Int = 32

    @Volatile
    private var spriteH: Int = 32

    // Camera state (sprite space -> view space)
    @Volatile
    private var camCenterX: Float = 16f

    @Volatile
    private var camCenterY: Float = 16f

    @Volatile
    private var pixelsPerSpritePx: Float = 16f

    // Virtual cursor position in sprite pixel coordinates
    @Volatile
    var cursorX: Int = 16
        private set

    @Volatile
    var cursorY: Int = 16
        private set

    // Shape & Lasso preview endpoints
    @Volatile
    private var shapeStartX: Int? = null

    @Volatile
    private var shapeStartY: Int? = null

    @Volatile
    private var shapeEndX: Int? = null

    @Volatile
    private var shapeEndY: Int? = null

    private val lassoPoints = ArrayList<Pair<Int, Int>>()

    // Reference trace image overlay
    @Volatile
    private var pendingRefBitmap: Bitmap? = null

    @Volatile
    private var refBitmapDirty: Boolean = false

    @Volatile
    private var hasRefImage: Boolean = false

    // Touch tracking
    private var activePointers = 0
    private var maxPointersInGesture = 0
    private var gestureDownTime = 0L
    private var gestureMoved = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastPinchDist = 0f
    private var lastPinchMidX = 0f
    private var lastPinchMidY = 0f
    private var isStrokeActive = false
    private var isDraggingSelection = false
    private var dragLastX = 0
    private var dragLastY = 0
    private var virtualCursorPressing = false
    private var activeVirtualTool: CanvasTool? = null
    private var virtualAccumX = 0f
    private var virtualAccumY = 0f
    @Volatile
    private var isHovering = false
    private var activeStylusTool: CanvasTool? = null

    private val renderer = CanvasRenderer()

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        fitCanvas()
    }

    fun fitCanvas() {
        val info = NativeEngine.getSpriteInfo()
        spriteW = info.width
        spriteH = info.height
        camCenterX = spriteW * 0.5f
        camCenterY = spriteH * 0.5f
        cursorX = spriteW / 2
        cursorY = spriteH / 2
        if (width > 0 && height > 0) {
            // 0.78 keeps the sprite's left/right border clear of the floating DRAW/ERASE/PICK pad.
            val margin = 0.78f
            pixelsPerSpritePx = minOf(width * margin / spriteW, height * margin / spriteH)
                .coerceIn(2f, 96f)
        }
        requestRender()
    }

    fun requestSyncAndRender() {
        requestRender()
    }

    fun setReferenceBitmap(bitmap: Bitmap?) {
        pendingRefBitmap = bitmap
        hasRefImage = (bitmap != null)
        refBitmapDirty = true
        requestRender()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldw == 0 && oldh == 0 && w > 0 && h > 0) {
            val margin = 0.78f
            pixelsPerSpritePx = minOf(w * margin / spriteW, h * margin / spriteH)
                .coerceIn(2f, 96f)
        }
        requestRender()
    }

    private fun screenToSprite(sx: Float, sy: Float): Pair<Int, Int> {
        val px = camCenterX + (sx - width * 0.5f) / pixelsPerSpritePx
        val py = camCenterY + (sy - height * 0.5f) / pixelsPerSpritePx
        return Pair(kotlin.math.floor(px).toInt(), kotlin.math.floor(py).toInt())
    }

    // Called from Compose Virtual Cursor Thumb Action Pad
    fun onVirtualActionDown(overrideTool: CanvasTool? = null) {
        val effective = overrideTool ?: config.tool
        activeVirtualTool = effective
        virtualCursorPressing = true
        beginToolAt(cursorX, cursorY, effective)
    }

    fun onVirtualActionUp(overrideTool: CanvasTool? = null) {
        val effective = overrideTool ?: activeVirtualTool ?: config.tool
        virtualCursorPressing = false
        activeVirtualTool = null
        endToolAt(cursorX, cursorY, effective)
    }

    fun nudgeCursor(dx: Int, dy: Int) {
        cursorX = (cursorX + dx).coerceIn(0, (spriteW - 1).coerceAtLeast(0))
        cursorY = (cursorY + dy).coerceIn(0, (spriteH - 1).coerceAtLeast(0))
        onHoverPixelChanged(cursorX, cursorY)
        if (virtualCursorPressing) {
            moveToolAt(cursorX, cursorY, activeVirtualTool ?: config.tool)
        }
        requestRender()
    }

    fun dragVirtualCursorBy(dxPx: Float, dyPx: Float) {
        val stepPx = maxOf(pixelsPerSpritePx * 0.7f, 10f)
        virtualAccumX += dxPx
        virtualAccumY += dyPx
        var stepsX = (virtualAccumX / stepPx).toInt()
        var stepsY = (virtualAccumY / stepPx).toInt()
        if (stepsX == 0 && stepsY == 0) return

        virtualAccumX -= stepsX * stepPx
        virtualAccumY -= stepsY * stepPx

        val maxW = (spriteW - 1).coerceAtLeast(0)
        val maxH = (spriteH - 1).coerceAtLeast(0)
        val effective = activeVirtualTool ?: config.tool
        var moved = false

        while (stepsX != 0 || stepsY != 0) {
            val sx = stepsX.coerceIn(-1, 1)
            val sy = stepsY.coerceIn(-1, 1)
            val nx = (cursorX + sx).coerceIn(0, maxW)
            val ny = (cursorY + sy).coerceIn(0, maxH)
            if (nx != cursorX || ny != cursorY) {
                cursorX = nx
                cursorY = ny
                moved = true
                if (virtualCursorPressing) {
                    moveToolAt(cursorX, cursorY, effective)
                }
            }
            stepsX -= sx
            stepsY -= sy
        }

        if (moved) {
            onHoverPixelChanged(cursorX, cursorY)
            requestRender()
        }
    }

    fun resetVirtualDragAccum() {
        virtualAccumX = 0f
        virtualAccumY = 0f
    }

    fun panAndZoomBy(dPanX: Float, dPanY: Float, scaleFactor: Float) {
        camCenterX -= dPanX / pixelsPerSpritePx
        camCenterY -= dPanY / pixelsPerSpritePx
        pixelsPerSpritePx = (pixelsPerSpritePx * scaleFactor).coerceIn(2f, 128f)
        requestRender()
    }

    fun onStylusHover(sx: Float, sy: Float) {
        val (px, py) = screenToSprite(sx, sy)
        cursorX = px.coerceIn(0, (spriteW - 1).coerceAtLeast(0))
        cursorY = py.coerceIn(0, (spriteH - 1).coerceAtLeast(0))
        isHovering = true
        onHoverPixelChanged(cursorX, cursorY)
        requestRender()
    }

    fun onStylusHoverExit() {
        if (isHovering) {
            isHovering = false
            requestRender()
        }
    }

    fun onStylusDown(sx: Float, sy: Float, isEraser: Boolean) {
        val (px, py) = screenToSprite(sx, sy)
        cursorX = px.coerceIn(0, (spriteW - 1).coerceAtLeast(0))
        cursorY = py.coerceIn(0, (spriteH - 1).coerceAtLeast(0))
        val effective = if (isEraser) CanvasTool.ERASER else config.tool
        activeStylusTool = effective
        onHoverPixelChanged(cursorX, cursorY)
        beginToolAt(px, py, effective)
    }

    fun onStylusMove(sx: Float, sy: Float, isEraser: Boolean) {
        val (px, py) = screenToSprite(sx, sy)
        cursorX = px.coerceIn(0, (spriteW - 1).coerceAtLeast(0))
        cursorY = py.coerceIn(0, (spriteH - 1).coerceAtLeast(0))
        val effective = activeStylusTool ?: if (isEraser) CanvasTool.ERASER else config.tool
        onHoverPixelChanged(cursorX, cursorY)
        moveToolAt(px, py, effective)
    }

    fun onStylusUp(sx: Float, sy: Float) {
        val (px, py) = screenToSprite(sx, sy)
        val effective = activeStylusTool ?: config.tool
        activeStylusTool = null
        endToolAt(px, py, effective)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                onStylusHover(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                onStylusHoverExit()
                return true
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val primaryToolType = event.getToolType(0)
        val isStylusEvent = primaryToolType == MotionEvent.TOOL_TYPE_STYLUS ||
            primaryToolType == MotionEvent.TOOL_TYPE_ERASER
        val isStylusEraser = primaryToolType == MotionEvent.TOOL_TYPE_ERASER ||
            (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointers = 1
                maxPointersInGesture = 1
                gestureDownTime = event.eventTime
                gestureMoved = false
                lastTouchX = event.x
                lastTouchY = event.y

                if (isStylusEvent) {
                    onStylusDown(event.x, event.y, isStylusEraser)
                } else if (!config.virtualCursor) {
                    val (px, py) = screenToSprite(event.x, event.y)
                    cursorX = px.coerceIn(0, spriteW - 1)
                    cursorY = py.coerceIn(0, spriteH - 1)
                    onHoverPixelChanged(cursorX, cursorY)
                    beginToolAt(px, py, config.tool)
                }
                requestRender()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                activePointers = event.pointerCount
                maxPointersInGesture = maxOf(maxPointersInGesture, activePointers)
                if (isStrokeActive) {
                    NativeEngine.endStroke()
                    isStrokeActive = false
                }
                activeStylusTool = null
                isDraggingSelection = false
                shapeStartX = null
                shapeStartY = null
                synchronized(lassoPoints) { lassoPoints.clear() }
                if (event.pointerCount >= 2) {
                    val dx = event.getX(1) - event.getX(0)
                    val dy = event.getY(1) - event.getY(0)
                    lastPinchDist = hypot(dx, dy).coerceAtLeast(1f)
                    lastPinchMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    lastPinchMidY = (event.getY(0) + event.getY(1)) * 0.5f
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val dist = hypot(
                        event.getX(1) - event.getX(0),
                        event.getY(1) - event.getY(0)
                    ).coerceAtLeast(1f)

                    val dPanX = midX - lastPinchMidX
                    val dPanY = midY - lastPinchMidY
                    val scaleFactor = dist / lastPinchDist
                    if (hypot(dPanX, dPanY) > 6f || kotlin.math.abs(scaleFactor - 1f) > 0.03f) {
                        gestureMoved = true
                    }

                    camCenterX -= dPanX / pixelsPerSpritePx
                    camCenterY -= dPanY / pixelsPerSpritePx
                    pixelsPerSpritePx = (pixelsPerSpritePx * scaleFactor).coerceIn(2f, 128f)

                    lastPinchDist = dist
                    lastPinchMidX = midX
                    lastPinchMidY = midY
                    requestRender()
                } else if (event.pointerCount == 1 && maxPointersInGesture == 1) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (hypot(dx, dy) > 4f) gestureMoved = true

                    if (isStylusEvent) {
                        onStylusMove(event.x, event.y, isStylusEraser)
                    } else if (config.virtualCursor) {
                        // Track relative drag scaled by pixel zoom so finger never occludes cursor
                        val stepPx = maxOf(pixelsPerSpritePx * 0.7f, 10f)
                        val moveX = (dx / stepPx)
                        val moveY = (dy / stepPx)
                        if (kotlin.math.abs(moveX) >= 1f || kotlin.math.abs(moveY) >= 1f) {
                            val stepX = moveX.toInt()
                            val stepY = moveY.toInt()
                            cursorX = (cursorX + stepX).coerceIn(0, spriteW - 1)
                            cursorY = (cursorY + stepY).coerceIn(0, spriteH - 1)
                            lastTouchX += stepX * stepPx
                            lastTouchY += stepY * stepPx
                            onHoverPixelChanged(cursorX, cursorY)
                            if (virtualCursorPressing) {
                                moveToolAt(cursorX, cursorY, activeVirtualTool ?: config.tool)
                            }
                            requestRender()
                        }
                    } else {
                        val (px, py) = screenToSprite(event.x, event.y)
                        cursorX = px.coerceIn(0, spriteW - 1)
                        cursorY = py.coerceIn(0, spriteH - 1)
                        onHoverPixelChanged(cursorX, cursorY)
                        moveToolAt(px, py, config.tool)
                        lastTouchX = event.x
                        lastTouchY = event.y
                        requestRender()
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                activePointers = event.pointerCount - 1
                if (activePointers == 1) {
                    val remainIdx = if (event.actionIndex == 0) 1 else 0
                    lastTouchX = event.getX(remainIdx)
                    lastTouchY = event.getY(remainIdx)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val elapsed = event.eventTime - gestureDownTime
                if (!gestureMoved && elapsed < 260L) {
                    if (maxPointersInGesture == 2) {
                        onUndoGesture()
                    } else if (maxPointersInGesture >= 3) {
                        onRedoGesture()
                    }
                }

                if ((isStylusEvent || activeStylusTool != null) && maxPointersInGesture == 1) {
                    onStylusUp(event.x, event.y)
                } else if (!config.virtualCursor && maxPointersInGesture == 1) {
                    val (px, py) = screenToSprite(event.x, event.y)
                    endToolAt(px, py, config.tool)
                }
                activeStylusTool = null
                activePointers = 0
                maxPointersInGesture = 0
                requestRender()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun beginToolAt(px: Int, py: Int, tool: CanvasTool) {
        val c = config
        val opts = com.bitnib.studio.engine.DrawOptions(
            brushSize = c.brushSize,
            pixelPerfect = c.pixelPerfect,
            symmetryH = c.symmetryH,
            symmetryV = c.symmetryV,
            tiled = c.tiled
        )
        when (tool) {
            CanvasTool.PENCIL -> {
                NativeEngine.beginStroke(px, py, com.bitnib.studio.engine.StrokeToolMode.PENCIL, c.colorArgb, opts)
                isStrokeActive = true
            }
            CanvasTool.ERASER -> {
                NativeEngine.beginStroke(px, py, com.bitnib.studio.engine.StrokeToolMode.ERASER, 0, opts)
                isStrokeActive = true
            }
            CanvasTool.SHADING -> {
                NativeEngine.beginStroke(px, py, com.bitnib.studio.engine.StrokeToolMode.SHADING, c.colorArgb, opts)
                isStrokeActive = true
            }
            CanvasTool.DITHER -> {
                NativeEngine.beginStroke(px, py, com.bitnib.studio.engine.StrokeToolMode.DITHER, c.colorArgb, opts)
                isStrokeActive = true
            }
            CanvasTool.EYEDROPPER -> {
                val picked = NativeEngine.getPixelArgb(px, py)
                if ((picked ushr 24) > 0) {
                    onPickColor(picked)
                }
            }
            CanvasTool.BUCKET -> {
                NativeEngine.floodFill(px, py, c.colorArgb, contiguous = true, tiled = c.tiled)
            }
            CanvasTool.LINE, CanvasTool.RECT, CanvasTool.ELLIPSE -> {
                shapeStartX = px
                shapeStartY = py
                shapeEndX = px
                shapeEndY = py
            }
            CanvasTool.SELECT -> {
                if (NativeEngine.isPointInSelection(px, py) && NativeEngine.beginSelectionDrag()) {
                    isDraggingSelection = true
                    dragLastX = px
                    dragLastY = py
                } else {
                    NativeEngine.commitFloatingSelection()
                    shapeStartX = px
                    shapeStartY = py
                    shapeEndX = px
                    shapeEndY = py
                }
            }
            CanvasTool.WAND -> {
                if (NativeEngine.isPointInSelection(px, py) && NativeEngine.beginSelectionDrag()) {
                    isDraggingSelection = true
                    dragLastX = px
                    dragLastY = py
                } else {
                    NativeEngine.commitFloatingSelection()
                    NativeEngine.magicWandSelect(px, py, contiguous = true)
                }
            }
            CanvasTool.LASSO -> {
                if (NativeEngine.isPointInSelection(px, py) && NativeEngine.beginSelectionDrag()) {
                    isDraggingSelection = true
                    dragLastX = px
                    dragLastY = py
                } else {
                    NativeEngine.commitFloatingSelection()
                    synchronized(lassoPoints) {
                        lassoPoints.clear()
                        lassoPoints.add(px to py)
                    }
                }
            }
            CanvasTool.STAMP -> {
                NativeEngine.stampClipboard(px, py, c.symmetryH, c.symmetryV, c.tiled)
            }
        }
        requestRender()
    }

    private fun moveToolAt(px: Int, py: Int, tool: CanvasTool) {
        if (isDraggingSelection) {
            val dx = px - dragLastX
            val dy = py - dragLastY
            if (dx != 0 || dy != 0) {
                NativeEngine.dragSelectionBy(dx, dy)
                dragLastX = px
                dragLastY = py
            }
            requestRender()
            return
        }
        when (tool) {
            CanvasTool.PENCIL, CanvasTool.ERASER, CanvasTool.SHADING, CanvasTool.DITHER -> {
                if (isStrokeActive) NativeEngine.moveStroke(px, py)
            }
            CanvasTool.EYEDROPPER -> {
                val picked = NativeEngine.getPixelArgb(px, py)
                if ((picked ushr 24) > 0) onPickColor(picked)
            }
            CanvasTool.LINE, CanvasTool.RECT, CanvasTool.ELLIPSE, CanvasTool.SELECT -> {
                shapeEndX = px
                shapeEndY = py
            }
            CanvasTool.LASSO -> {
                synchronized(lassoPoints) {
                    val last = lassoPoints.lastOrNull()
                    if (last == null || last.first != px || last.second != py) {
                        lassoPoints.add(px to py)
                    }
                }
            }
            CanvasTool.BUCKET, CanvasTool.WAND, CanvasTool.STAMP -> Unit
        }
        requestRender()
    }

    private fun endToolAt(px: Int, py: Int, tool: CanvasTool) {
        if (isDraggingSelection) {
            val dx = px - dragLastX
            val dy = py - dragLastY
            if (dx != 0 || dy != 0) {
                NativeEngine.dragSelectionBy(dx, dy)
            }
            isDraggingSelection = false
            requestRender()
            return
        }
        val c = config
        val opts = com.bitnib.studio.engine.DrawOptions(
            brushSize = c.brushSize,
            pixelPerfect = c.pixelPerfect,
            symmetryH = c.symmetryH,
            symmetryV = c.symmetryV,
            tiled = c.tiled
        )
        when (tool) {
            CanvasTool.PENCIL, CanvasTool.ERASER, CanvasTool.SHADING, CanvasTool.DITHER -> {
                if (isStrokeActive) {
                    NativeEngine.endStroke()
                    isStrokeActive = false
                }
            }
            CanvasTool.LINE -> {
                val sx = shapeStartX
                val sy = shapeStartY
                if (sx != null && sy != null) {
                    NativeEngine.drawLine(sx, sy, px, py, c.colorArgb, false, opts)
                }
                shapeStartX = null
                shapeStartY = null
                synchronized(lassoPoints) { lassoPoints.clear() }
            }
            CanvasTool.RECT -> {
                val sx = shapeStartX
                val sy = shapeStartY
                if (sx != null && sy != null) {
                    NativeEngine.drawRect(sx, sy, px, py, c.colorArgb, false, false, opts)
                }
                shapeStartX = null
                shapeStartY = null
                synchronized(lassoPoints) { lassoPoints.clear() }
            }
            CanvasTool.ELLIPSE -> {
                val sx = shapeStartX
                val sy = shapeStartY
                if (sx != null && sy != null) {
                    NativeEngine.drawEllipse(sx, sy, px, py, c.colorArgb, false, false, opts)
                }
                shapeStartX = null
                shapeStartY = null
                synchronized(lassoPoints) { lassoPoints.clear() }
            }
            CanvasTool.SELECT -> {
                val sx = shapeStartX
                val sy = shapeStartY
                if (sx != null && sy != null) {
                    val minX = minOf(sx, px)
                    val maxX = maxOf(sx, px)
                    val minY = minOf(sy, py)
                    val maxY = maxOf(sy, py)
                    NativeEngine.setSelection(minX, minY, maxX - minX + 1, maxY - minY + 1)
                }
                shapeStartX = null
                shapeStartY = null
                synchronized(lassoPoints) { lassoPoints.clear() }
            }
            CanvasTool.LASSO -> {
                val pts = synchronized(lassoPoints) {
                    val copy = lassoPoints.toList()
                    lassoPoints.clear()
                    copy
                }
                if (pts.size >= 3) {
                    val xs = IntArray(pts.size) { pts[it].first }
                    val ys = IntArray(pts.size) { pts[it].second }
                    NativeEngine.lassoSelect(xs, ys)
                }
            }
            else -> Unit
        }
        requestRender()
    }

    private inner class CanvasRenderer : Renderer {
        private var quadProgram = 0
        private var colorProgram = 0
        private var textureId = 0
        private var refTextureId = 0
        private var texW = 0
        private var texH = 0
        private var lastOnionMode = -1
        private var viewW = 1
        private var viewH = 1

        private val quadVerts: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private val lineVerts: FloatBuffer = ByteBuffer.allocateDirect(64 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private var batchVerts: FloatBuffer = ByteBuffer.allocateDirect(4096 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        private var pixelIntBuffer: IntBuffer = IntBuffer.allocate(32 * 32)

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

            quadProgram = buildProgram(TEX_VS, TEX_FS)
            colorProgram = buildProgram(LINE_VS, LINE_FS)

            val tex = IntArray(2)
            GLES20.glGenTextures(2, tex, 0)
            textureId = tex[0]
            refTextureId = tex[1]

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, refTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            syncedRevision = -1L
            if (hasRefImage) refBitmapDirty = true
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewW = width.coerceAtLeast(1)
            viewH = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewW, viewH)
        }

        override fun onDrawFrame(gl: GL10?) {
            val bg = config.bgArgb
            val bgR = ((bg ushr 16) and 0xFF) / 255f
            val bgG = ((bg ushr 8) and 0xFF) / 255f
            val bgB = (bg and 0xFF) / 255f
            val isLightTheme = (0.299f * bgR + 0.587f * bgG + 0.114f * bgB) > 0.5f
            GLES20.glClearColor(bgR, bgG, bgB, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            if (refBitmapDirty) {
                refBitmapDirty = false
                val refBmp = pendingRefBitmap
                if (refBmp != null && !refBmp.isRecycled) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, refTextureId)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, refBmp, 0)
                }
            }

            val curRev = NativeEngine.revision.value
            val onionMode = config.onionMode
            if (curRev != syncedRevision || onionMode != lastOnionMode) {
                val info = NativeEngine.getSpriteInfo()
                spriteW = info.width
                spriteH = info.height
                cursorX = cursorX.coerceIn(0, (spriteW - 1).coerceAtLeast(0))
                cursorY = cursorY.coerceIn(0, (spriteH - 1).coerceAtLeast(0))
                val pixels = NativeEngine.getCompositeRgba(info.activeFrame, onionMode)
                if (pixelIntBuffer.capacity() < pixels.size) {
                    pixelIntBuffer = ByteBuffer.allocateDirect(pixels.size * 4)
                        .order(ByteOrder.nativeOrder())
                        .asIntBuffer()
                }
                pixelIntBuffer.clear()
                pixelIntBuffer.put(pixels)
                pixelIntBuffer.flip()

                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
                if (texW != spriteW || texH != spriteH) {
                    texW = spriteW
                    texH = spriteH
                    GLES20.glTexImage2D(
                        GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                        texW, texH, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelIntBuffer
                    )
                } else {
                    GLES20.glTexSubImage2D(
                        GLES20.GL_TEXTURE_2D, 0, 0, 0,
                        texW, texH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelIntBuffer
                    )
                }
                syncedRevision = curRev
                lastOnionMode = onionMode
            }

            // Map sprite [0..spriteW, 0..spriteH] to NDC [-1..1]
            fun toNdcX(sx: Float): Float = ((sx - camCenterX) * pixelsPerSpritePx) / (viewW * 0.5f)
            fun toNdcY(sy: Float): Float = -((sy - camCenterY) * pixelsPerSpritePx) / (viewH * 0.5f)

            val x0 = toNdcX(0f)
            val y0 = toNdcY(0f)
            val x1 = toNdcX(spriteW.toFloat())
            val y1 = toNdcY(spriteH.toFloat())

            // Draw sprite quad with procedural checkerboard shader
            quadVerts.clear()
            quadVerts.put(
                floatArrayOf(
                    x0, y0, 0f, 0f,
                    x1, y0, 1f, 0f,
                    x0, y1, 0f, 1f,
                    x1, y1, 1f, 1f
                )
            )
            quadVerts.flip()

            GLES20.glUseProgram(quadProgram)
            val posLoc = GLES20.glGetAttribLocation(quadProgram, "aPos")
            val uvLoc = GLES20.glGetAttribLocation(quadProgram, "aUv")
            quadVerts.position(0)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)
            GLES20.glEnableVertexAttribArray(posLoc)
            quadVerts.position(2)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)
            GLES20.glEnableVertexAttribArray(uvLoc)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(quadProgram, "uTex"), 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, refTextureId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(quadProgram, "uRefTex"), 1)
            val refAlpha = if (hasRefImage && config.refVisible) config.refOpacity else 0f
            val uPosLoc = posLoc
            val uUvLoc = uvLoc
            val uRefAlphaLoc = GLES20.glGetUniformLocation(quadProgram, "uRefAlpha")
            val uQuadAlphaLoc = GLES20.glGetUniformLocation(quadProgram, "uQuadAlpha")
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(quadProgram, "uLightTheme"),
                if (isLightTheme) 1f else 0f
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(quadProgram, "uSize"),
                spriteW.toFloat(),
                spriteH.toFloat()
            )

            fun drawSpriteQuad(sx0: Float, sy0: Float, sx1: Float, sy1: Float, rAlpha: Float, qAlpha: Float) {
                val qx0 = toNdcX(sx0)
                val qy0 = toNdcY(sy0)
                val qx1 = toNdcX(sx1)
                val qy1 = toNdcY(sy1)
                quadVerts.clear()
                quadVerts.put(
                    floatArrayOf(
                        qx0, qy0, 0f, 0f,
                        qx1, qy0, 1f, 0f,
                        qx0, qy1, 0f, 1f,
                        qx1, qy1, 1f, 1f
                    )
                )
                quadVerts.flip()
                GLES20.glUseProgram(quadProgram)
                quadVerts.position(0)
                GLES20.glVertexAttribPointer(uPosLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)
                GLES20.glEnableVertexAttribArray(uPosLoc)
                quadVerts.position(2)
                GLES20.glVertexAttribPointer(uUvLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)
                GLES20.glEnableVertexAttribArray(uUvLoc)
                GLES20.glUniform1f(uRefAlphaLoc, rAlpha)
                GLES20.glUniform1f(uQuadAlphaLoc, qAlpha)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }

            if (config.tilePreview3x3) {
                for (oy in -1..1) {
                    for (ox in -1..1) {
                        if (ox == 0 && oy == 0) continue
                        val oxW = (ox * spriteW).toFloat()
                        val oyH = (oy * spriteH).toFloat()
                        drawSpriteQuad(oxW, oyH, oxW + spriteW, oyH + spriteH, 0f, 0.72f)
                    }
                }
            }

            // Active center sprite quad
            drawSpriteQuad(0f, 0f, spriteW.toFloat(), spriteH.toFloat(), refAlpha, 1.0f)

            // Canvas border (cyan accent when 3x3 seamless wrap is active)
            if (config.tilePreview3x3) {
                drawRectOutline(x0, y0, x1, y1, 0.22f, 0.74f, 0.97f, 0.85f)
            } else {
                drawRectOutline(x0, y0, x1, y1, 0.25f, 0.29f, 0.36f, 1f)
            }

            // Pixel grid when zoomed >= 8x
            if (config.showGrid && pixelsPerSpritePx >= 8f && spriteW <= 128 && spriteH <= 128) {
                val gr = if (isLightTheme) 0f else 1f
                val ga = if (isLightTheme) 0.10f else 0.08f
                for (gx in 1 until spriteW) {
                    val nx = toNdcX(gx.toFloat())
                    drawLine(nx, y0, nx, y1, gr, gr, gr, ga)
                }
                for (gy in 1 until spriteH) {
                    val ny = toNdcY(gy.toFloat())
                    drawLine(x0, ny, x1, ny, gr, gr, gr, ga)
                }
            }

            // Major Tile Grid overlay (8x8 / 16x16 / 32x32)
            val tg = config.tileGridSize
            if (tg > 0) {
                var gx = tg
                while (gx < spriteW) {
                    val nx = toNdcX(gx.toFloat())
                    drawLine(nx, y0, nx, y1, 0.22f, 0.74f, 0.97f, 0.48f)
                    gx += tg
                }
                var gy = tg
                while (gy < spriteH) {
                    val ny = toNdcY(gy.toFloat())
                    drawLine(x0, ny, x1, ny, 0.22f, 0.74f, 0.97f, 0.48f)
                    gy += tg
                }
            }

            // Symmetry axes
            if (config.symmetryH) {
                val mx = toNdcX(spriteW * 0.5f)
                drawLine(mx, y0, mx, y1, 0.22f, 0.74f, 0.97f, 0.75f)
            }
            if (config.symmetryV) {
                val my = toNdcY(spriteH * 0.5f)
                drawLine(x0, my, x1, my, 0.22f, 0.74f, 0.97f, 0.75f)
            }

            // Active selection marquee or contoured Wand/Lasso outline
            val sel = NativeEngine.getSelection()
            if (sel.active && sel.w > 0 && sel.h > 0) {
                val mask = NativeEngine.getSelectionMask()
                if (mask != null && mask.size == sel.w * sel.h) {
                    val verts = ArrayList<Float>(minOf(sel.w * sel.h * 4, 8192))
                    for (ly in 0 until sel.h) {
                        val rowOff = ly * sel.w
                        val wy = sel.y + ly
                        val ny0 = toNdcY(wy.toFloat())
                        val ny1 = toNdcY((wy + 1).toFloat())
                        for (lx in 0 until sel.w) {
                            if (mask[rowOff + lx].toInt() == 0) continue
                            val wx = sel.x + lx
                            val nx0 = toNdcX(wx.toFloat())
                            val nx1 = toNdcX((wx + 1).toFloat())
                            if (lx == 0 || mask[rowOff + lx - 1].toInt() == 0) {
                                verts.add(nx0); verts.add(ny0); verts.add(nx0); verts.add(ny1)
                            }
                            if (lx == sel.w - 1 || mask[rowOff + lx + 1].toInt() == 0) {
                                verts.add(nx1); verts.add(ny0); verts.add(nx1); verts.add(ny1)
                            }
                            if (ly == 0 || mask[rowOff - sel.w + lx].toInt() == 0) {
                                verts.add(nx0); verts.add(ny0); verts.add(nx1); verts.add(ny0)
                            }
                            if (ly == sel.h - 1 || mask[rowOff + sel.w + lx].toInt() == 0) {
                                verts.add(nx0); verts.add(ny1); verts.add(nx1); verts.add(ny1)
                            }
                        }
                    }
                    if (verts.isNotEmpty()) {
                        drawThickLinesBatch(verts, 3.8f, 0.04f, 0.05f, 0.08f, 0.65f)
                        drawThickLinesBatch(verts, 2.2f, 0.22f, 0.74f, 0.97f, 1f)
                    }
                } else {
                    val sx0 = toNdcX(sel.x.toFloat())
                    val sy0 = toNdcY(sel.y.toFloat())
                    val sx1 = toNdcX((sel.x + sel.w).toFloat())
                    val sy1 = toNdcY((sel.y + sel.h).toFloat())
                    drawThickRectBorder(sx0, sy0, sx1, sy1, 3.8f, 0.04f, 0.05f, 0.08f, 0.65f)
                    drawThickRectBorder(sx0, sy0, sx1, sy1, 2.2f, 0.22f, 0.74f, 0.97f, 1f)
                }
            }

            // Virtual cursor / hover pixel crosshair (bold GPU-independent border + dark halo)
            if (config.virtualCursor || isHovering) {
                val cx0 = toNdcX(cursorX.toFloat())
                val cy0 = toNdcY(cursorY.toFloat())
                val cx1 = toNdcX((cursorX + 1).toFloat())
                val cy1 = toNdcY((cursorY + 1).toFloat())
                drawThickRectBorder(cx0, cy0, cx1, cy1, 4.2f, 0.04f, 0.05f, 0.08f, 0.65f)
                drawThickRectBorder(cx0, cy0, cx1, cy1, 2.5f, 1f, 0.42f, 0.29f, 1f)
            }

            // Lasso freehand preview (bold polyline + closing segment back to start)
            val lassoCopy = synchronized(lassoPoints) { lassoPoints.toList() }
            if (lassoCopy.size >= 2) {
                val lassoSegs = ArrayList<Float>((lassoCopy.size - 1) * 4)
                for (i in 0 until lassoCopy.size - 1) {
                    val p0 = lassoCopy[i]
                    val p1 = lassoCopy[i + 1]
                    lassoSegs.add(toNdcX(p0.first + 0.5f))
                    lassoSegs.add(toNdcY(p0.second + 0.5f))
                    lassoSegs.add(toNdcX(p1.first + 0.5f))
                    lassoSegs.add(toNdcY(p1.second + 0.5f))
                }
                drawThickLinesBatch(lassoSegs, 3.8f, 0.04f, 0.05f, 0.08f, 0.65f)
                drawThickLinesBatch(lassoSegs, 2.2f, 0.22f, 0.74f, 0.97f, 1f)
                if (lassoCopy.size >= 3) {
                    val first = lassoCopy.first()
                    val last = lassoCopy.last()
                    val closeSeg = listOf(
                        toNdcX(last.first + 0.5f), toNdcY(last.second + 0.5f),
                        toNdcX(first.first + 0.5f), toNdcY(first.second + 0.5f)
                    )
                    drawThickLinesBatch(closeSeg, 2.0f, 0.22f, 0.74f, 0.97f, 0.55f)
                }
            }

            // Shape tool preview: real rasterized pixels for Line/Rect/Oval, marquee outline for Select
            val sx = shapeStartX
            val sy = shapeStartY
            val ex = shapeEndX
            val ey = shapeEndY
            if (sx != null && sy != null && ex != null && ey != null) {
                val tool = config.tool
                if (tool == CanvasTool.LINE || tool == CanvasTool.RECT || tool == CanvasTool.ELLIPSE) {
                    val previewPts = ShapePreviewRasterizer.rasterize(
                        tool = tool,
                        x0 = sx,
                        y0 = sy,
                        x1 = ex,
                        y1 = ey,
                        brushSize = config.brushSize,
                        spriteW = spriteW,
                        spriteH = spriteH,
                        symH = config.symmetryH,
                        symV = config.symmetryV,
                        tiled = config.tiled
                    )
                    if (previewPts.isNotEmpty()) {
                        val triVerts = ArrayList<Float>(previewPts.size * 12)
                        for ((px, py) in previewPts) {
                            val nx0 = toNdcX(px.toFloat())
                            val ny0 = toNdcY(py.toFloat())
                            val nx1 = toNdcX((px + 1).toFloat())
                            val ny1 = toNdcY((py + 1).toFloat())
                            triVerts.add(nx0); triVerts.add(ny0)
                            triVerts.add(nx1); triVerts.add(ny0)
                            triVerts.add(nx0); triVerts.add(ny1)
                            triVerts.add(nx1); triVerts.add(ny0)
                            triVerts.add(nx1); triVerts.add(ny1)
                            triVerts.add(nx0); triVerts.add(ny1)
                        }
                        val col = config.colorArgb
                        val cr = ((col ushr 16) and 0xFF) / 255f
                        val cg = ((col ushr 8) and 0xFF) / 255f
                        val cb = (col and 0xFF) / 255f
                        drawTrianglesBatch(triVerts, cr, cg, cb, 0.85f)
                    }
                } else {
                    val minX = minOf(sx, ex).toFloat()
                    val maxX = (maxOf(sx, ex) + 1).toFloat()
                    val minY = minOf(sy, ey).toFloat()
                    val maxY = (maxOf(sy, ey) + 1).toFloat()
                    val rx0 = toNdcX(minX)
                    val ry0 = toNdcY(minY)
                    val rx1 = toNdcX(maxX)
                    val ry1 = toNdcY(maxY)
                    drawThickRectBorder(rx0, ry0, rx1, ry1, 3.8f, 0.04f, 0.05f, 0.08f, 0.65f)
                    drawThickRectBorder(rx0, ry0, rx1, ry1, 2.2f, 0.22f, 0.74f, 0.97f, 1f)
                }
            }
        }

        private fun drawTrianglesBatch(coords: List<Float>, r: Float, g: Float, b: Float, a: Float) {
            if (coords.isEmpty()) return
            if (batchVerts.capacity() < coords.size) {
                batchVerts = ByteBuffer.allocateDirect(coords.size * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
            }
            batchVerts.clear()
            for (v in coords) batchVerts.put(v)
            batchVerts.flip()
            GLES20.glUseProgram(colorProgram)
            val posLoc = GLES20.glGetAttribLocation(colorProgram, "aPos")
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 8, batchVerts)
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(colorProgram, "uColor"), r, g, b, a)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, coords.size / 2)
        }

        private fun drawThickRectBorder(
            x0: Float, y0: Float, x1: Float, y1: Float,
            thicknessPx: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val minX = minOf(x0, x1)
            val maxX = maxOf(x0, x1)
            val minY = minOf(y0, y1)
            val maxY = maxOf(y0, y1)
            val tx = (thicknessPx / viewW.coerceAtLeast(1)) * 2f
            val ty = (thicknessPx / viewH.coerceAtLeast(1)) * 2f
            val hTx = tx * 0.5f
            val hTy = ty * 0.5f

            fun addQuad(verts: ArrayList<Float>, qx0: Float, qy0: Float, qx1: Float, qy1: Float) {
                verts.add(qx0); verts.add(qy0)
                verts.add(qx1); verts.add(qy0)
                verts.add(qx0); verts.add(qy1)
                verts.add(qx1); verts.add(qy0)
                verts.add(qx1); verts.add(qy1)
                verts.add(qx0); verts.add(qy1)
            }

            val verts = ArrayList<Float>(48)
            // Top, Bottom, Left, Right border strips
            addQuad(verts, minX - hTx, maxY - hTy, maxX + hTx, maxY + hTy)
            addQuad(verts, minX - hTx, minY - hTy, maxX + hTx, minY + hTy)
            addQuad(verts, minX - hTx, minY - hTy, minX + hTx, maxY + hTy)
            addQuad(verts, maxX - hTx, minY - hTy, maxX + hTx, maxY + hTy)
            drawTrianglesBatch(verts, r, g, b, a)
        }

        private fun drawThickLinesBatch(
            segCoords: List<Float>,
            thicknessPx: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            if (segCoords.size < 4) return
            val vw = viewW.coerceAtLeast(1).toFloat()
            val vh = viewH.coerceAtLeast(1).toFloat()
            val triVerts = ArrayList<Float>((segCoords.size / 4) * 12)
            var i = 0
            while (i + 3 < segCoords.size) {
                val x0 = segCoords[i]
                val y0 = segCoords[i + 1]
                val x1 = segCoords[i + 2]
                val y1 = segCoords[i + 3]
                val dxPx = (x1 - x0) * (vw * 0.5f)
                val dyPx = (y1 - y0) * (vh * 0.5f)
                val len = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
                if (len > 1e-4f) {
                    val nxPx = (-dyPx / len) * (thicknessPx * 0.5f)
                    val nyPx = (dxPx / len) * (thicknessPx * 0.5f)
                    val ox = nxPx / (vw * 0.5f)
                    val oy = nyPx / (vh * 0.5f)

                    val ax = x0 + ox; val ay = y0 + oy
                    val bx = x0 - ox; val by = y0 - oy
                    val cx = x1 + ox; val cy = y1 + oy
                    val dx = x1 - ox; val dy = y1 - oy

                    triVerts.add(ax); triVerts.add(ay)
                    triVerts.add(bx); triVerts.add(by)
                    triVerts.add(cx); triVerts.add(cy)
                    triVerts.add(bx); triVerts.add(by)
                    triVerts.add(dx); triVerts.add(dy)
                    triVerts.add(cx); triVerts.add(cy)
                }
                i += 4
            }
            drawTrianglesBatch(triVerts, r, g, b, a)
        }

        private fun drawLinesBatch(coords: List<Float>, r: Float, g: Float, b: Float, a: Float) {
            if (coords.isEmpty()) return
            if (batchVerts.capacity() < coords.size) {
                batchVerts = ByteBuffer.allocateDirect(coords.size * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
            }
            batchVerts.clear()
            for (v in coords) batchVerts.put(v)
            batchVerts.flip()
            GLES20.glUseProgram(colorProgram)
            val posLoc = GLES20.glGetAttribLocation(colorProgram, "aPos")
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 8, batchVerts)
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(colorProgram, "uColor"), r, g, b, a)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, coords.size / 2)
        }

        private fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, g: Float, b: Float, a: Float) {
            lineVerts.clear()
            lineVerts.put(floatArrayOf(x0, y0, x1, y1))
            lineVerts.flip()
            GLES20.glUseProgram(colorProgram)
            val posLoc = GLES20.glGetAttribLocation(colorProgram, "aPos")
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 8, lineVerts)
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(colorProgram, "uColor"), r, g, b, a)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
        }

        private fun drawRectOutline(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, g: Float, b: Float, a: Float) {
            lineVerts.clear()
            lineVerts.put(floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1))
            lineVerts.flip()
            GLES20.glUseProgram(colorProgram)
            val posLoc = GLES20.glGetAttribLocation(colorProgram, "aPos")
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 8, lineVerts)
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(colorProgram, "uColor"), r, g, b, a)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, 4)
        }

        private fun buildProgram(vs: String, fs: String): Int {
            val v = compileShader(GLES20.GL_VERTEX_SHADER, vs)
            val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, v)
            GLES20.glAttachShader(prog, f)
            GLES20.glLinkProgram(prog)
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
    }

    companion object {
        private const val TEX_VS = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        private const val TEX_FS = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform sampler2D uRefTex;
            uniform float uRefAlpha;
            uniform float uQuadAlpha;
            uniform float uLightTheme;
            uniform vec2 uSize;
            void main() {
                vec2 cell = floor(vUv * uSize);
                float chk = mod(cell.x + cell.y, 2.0);
                vec3 c0 = mix(vec3(0.11, 0.13, 0.16), vec3(0.86, 0.88, 0.90), uLightTheme);
                vec3 c1 = mix(vec3(0.15, 0.17, 0.21), vec3(0.92, 0.94, 0.95), uLightTheme);
                vec3 bg = mix(c0, c1, chk);
                vec4 px = texture2D(uTex, vUv);
                vec3 col = mix(bg, px.rgb, px.a);
                if (uRefAlpha > 0.001) {
                    vec4 rf = texture2D(uRefTex, vUv);
                    col = mix(col, rf.rgb, rf.a * uRefAlpha);
                }
                gl_FragColor = vec4(col, uQuadAlpha);
            }
        """

        private const val LINE_VS = """
            attribute vec2 aPos;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        private const val LINE_FS = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """
    }
}
