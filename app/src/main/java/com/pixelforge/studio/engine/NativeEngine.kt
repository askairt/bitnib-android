package com.pixelforge.studio.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object NativeEngine : SpriteCommandTarget {
    init {
        System.loadLibrary("pixelforge_engine")
    }

    private val _revision = MutableStateFlow(1L)
    override val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun syncRevision() {
        _revision.value = nativeGetRevision()
    }

    override fun newSprite(width: Int, height: Int, colorMode: Int) {
        nativeNewSprite(width, height, colorMode)
        syncRevision()
    }

    override fun loadAseprite(bytes: ByteArray): Boolean {
        val ok = nativeLoadAseprite(bytes)
        if (ok) syncRevision()
        return ok
    }

    override fun saveAseprite(): ByteArray = nativeSaveAseprite()

    override fun getSpriteInfoJson(): String = nativeGetSpriteInfoJson()

    override fun getSpriteInfo(): SpriteInfo = parseSpriteInfoJson(nativeGetSpriteInfoJson())

    override fun getCompositeRgba(frameIndex: Int, onionSkin: Boolean): IntArray =
        nativeGetCompositeRgba(frameIndex, onionSkin)

    override fun getPixelArgb(x: Int, y: Int): Int = nativeGetPixelArgb(x, y)

    fun beginStroke(
        x: Int,
        y: Int,
        mode: StrokeToolMode,
        argbColor: Int,
        opts: DrawOptions
    ) {
        nativeBeginStroke(
            x, y, mode.nativeId, argbColor,
            opts.brushSize, opts.pixelPerfect, opts.symmetryH, opts.symmetryV, opts.tiled
        )
        syncRevision()
    }

    fun moveStroke(x: Int, y: Int) {
        nativeMoveStroke(x, y)
        syncRevision()
    }

    fun endStroke() {
        nativeEndStroke()
        syncRevision()
    }

    override fun drawPixels(
        xs: IntArray,
        ys: IntArray,
        argbColors: IntArray,
        symH: Boolean,
        symV: Boolean,
        tiled: Boolean
    ) {
        nativeDrawPixels(xs, ys, argbColors, symH, symV, tiled)
        syncRevision()
    }

    override fun drawLine(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        erase: Boolean,
        opts: DrawOptions
    ) {
        nativeDrawLine(
            x0, y0, x1, y1, argbColor, erase,
            opts.brushSize, opts.symmetryH, opts.symmetryV, opts.tiled
        )
        syncRevision()
    }

    override fun drawRect(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        filled: Boolean,
        erase: Boolean,
        opts: DrawOptions
    ) {
        nativeDrawRect(
            x0, y0, x1, y1, argbColor, filled, erase,
            opts.brushSize, opts.symmetryH, opts.symmetryV, opts.tiled
        )
        syncRevision()
    }

    override fun drawEllipse(
        x0: Int, y0: Int, x1: Int, y1: Int,
        argbColor: Int,
        filled: Boolean,
        erase: Boolean,
        opts: DrawOptions
    ) {
        nativeDrawEllipse(
            x0, y0, x1, y1, argbColor, filled, erase,
            opts.brushSize, opts.symmetryH, opts.symmetryV, opts.tiled
        )
        syncRevision()
    }

    override fun floodFill(
        x: Int,
        y: Int,
        argbColor: Int,
        contiguous: Boolean,
        tiled: Boolean
    ) {
        nativeFloodFill(x, y, argbColor, contiguous, tiled)
        syncRevision()
    }

    override fun applyOutline(argbColor: Int, eightWay: Boolean) {
        nativeApplyOutline(argbColor, eightWay)
        syncRevision()
    }

    override fun rotSpriteCel(angleDegrees: Float) {
        nativeRotSpriteCel(angleDegrees)
        syncRevision()
    }

    override fun addLayer(name: String): Int {
        val idx = nativeAddLayer(name)
        syncRevision()
        return idx
    }

    override fun removeLayer(layerIndex: Int): Boolean {
        val ok = nativeRemoveLayer(layerIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun setLayerVisibility(layerIndex: Int, visible: Boolean) {
        nativeSetLayerVisibility(layerIndex, visible)
        syncRevision()
    }

    override fun setLayerOpacity(layerIndex: Int, opacity: Int) {
        nativeSetLayerOpacity(layerIndex, opacity)
        syncRevision()
    }

    override fun addFrame(durationMs: Int, copyActive: Boolean): Int {
        val idx = nativeAddFrame(durationMs, copyActive)
        syncRevision()
        return idx
    }

    override fun deleteFrame(frameIndex: Int): Boolean {
        val ok = nativeDeleteFrame(frameIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int) {
        nativeSetActiveLayerFrame(layerIndex, frameIndex)
        syncRevision()
    }

    override fun setPalette(argbColors: IntArray) {
        nativeSetPalette(argbColors)
        syncRevision()
    }

    override fun undo(): Boolean {
        val ok = nativeUndo()
        if (ok) syncRevision()
        return ok
    }

    override fun redo(): Boolean {
        val ok = nativeRedo()
        if (ok) syncRevision()
        return ok
    }

    override fun canUndo(): Boolean = nativeCanUndo()
    override fun canRedo(): Boolean = nativeCanRedo()

    private external fun nativeGetRevision(): Long
    private external fun nativeNewSprite(width: Int, height: Int, colorMode: Int)
    private external fun nativeLoadAseprite(bytes: ByteArray): Boolean
    private external fun nativeSaveAseprite(): ByteArray
    private external fun nativeGetSpriteInfoJson(): String
    private external fun nativeGetCompositeRgba(frameIndex: Int, onionSkin: Boolean): IntArray
    private external fun nativeGetPixelArgb(x: Int, y: Int): Int

    private external fun nativeBeginStroke(
        x: Int, y: Int, toolMode: Int, argbColor: Int,
        brushSize: Int, pixelPerfect: Boolean, symH: Boolean, symV: Boolean, tiled: Boolean
    )
    private external fun nativeMoveStroke(x: Int, y: Int)
    private external fun nativeEndStroke()
    private external fun nativeDrawPixels(
        xs: IntArray, ys: IntArray, argbColors: IntArray,
        symH: Boolean, symV: Boolean, tiled: Boolean
    )
    private external fun nativeDrawLine(
        x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, erase: Boolean,
        brushSize: Int, symH: Boolean, symV: Boolean, tiled: Boolean
    )
    private external fun nativeDrawRect(
        x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean,
        brushSize: Int, symH: Boolean, symV: Boolean, tiled: Boolean
    )
    private external fun nativeDrawEllipse(
        x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean,
        brushSize: Int, symH: Boolean, symV: Boolean, tiled: Boolean
    )
    private external fun nativeFloodFill(
        x: Int, y: Int, argbColor: Int, contiguous: Boolean, tiled: Boolean
    )
    private external fun nativeApplyOutline(argbColor: Int, eightWay: Boolean)
    private external fun nativeRotSpriteCel(angleDegrees: Float)

    private external fun nativeAddLayer(name: String): Int
    private external fun nativeRemoveLayer(layerIndex: Int): Boolean
    private external fun nativeSetLayerVisibility(layerIndex: Int, visible: Boolean)
    private external fun nativeSetLayerOpacity(layerIndex: Int, opacity: Int)
    private external fun nativeAddFrame(durationMs: Int, copyActive: Boolean): Int
    private external fun nativeDeleteFrame(frameIndex: Int): Boolean
    private external fun nativeSetActiveLayerFrame(layerIndex: Int, frameIndex: Int)
    private external fun nativeSetPalette(argbColors: IntArray)
    private external fun nativeUndo(): Boolean
    private external fun nativeRedo(): Boolean
    private external fun nativeCanUndo(): Boolean
    private external fun nativeCanRedo(): Boolean
}
