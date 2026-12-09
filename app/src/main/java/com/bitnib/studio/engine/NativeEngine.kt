package com.bitnib.studio.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object NativeEngine : SpriteCommandTarget {
    init {
        System.loadLibrary("bitnib_engine")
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

    override fun getCompositeRgba(frameIndex: Int, onionMode: Int): IntArray =
        nativeGetCompositeRgba(frameIndex, onionMode)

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

    override fun setLayerBlendMode(layerIndex: Int, blendMode: Int) {
        nativeSetLayerBlendMode(layerIndex, blendMode)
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

    override fun setFrameDuration(frameIndex: Int, durationMs: Int) {
        nativeSetFrameDuration(frameIndex, durationMs)
        syncRevision()
    }

    override fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int) {
        nativeSetActiveLayerFrame(layerIndex, frameIndex)
        syncRevision()
    }

    override fun setPalette(argbColors: IntArray) {
        nativeSetPalette(argbColors)
        syncRevision()
    }

    override fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int): Int {
        val idx = nativeAddTag(name, fromFrame, toFrame, direction)
        syncRevision()
        return idx
    }

    override fun deleteTag(tagIndex: Int): Boolean {
        val ok = nativeDeleteTag(tagIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean {
        val ok = nativeLinkCel(srcFrame, dstFrame, layerIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun setSelection(x: Int, y: Int, w: Int, h: Int) {
        nativeSetSelection(x, y, w, h)
        syncRevision()
    }

    override fun clearSelection() {
        nativeClearSelection()
        syncRevision()
    }

    override fun getSelection(): SelectionState {
        val a = nativeGetSelection()
        if (a.size < 5) return SelectionState()
        return SelectionState(active = a[0] != 0, x = a[1], y = a[2], w = a[3], h = a[4])
    }

    override fun moveSelection(dx: Int, dy: Int) {
        nativeMoveSelection(dx, dy)
        syncRevision()
    }

    fun isPointInSelection(x: Int, y: Int): Boolean = nativeIsPointInSelection(x, y)

    fun beginSelectionDrag(): Boolean {
        val ok = nativeBeginSelectionDrag()
        if (ok) syncRevision()
        return ok
    }

    fun dragSelectionBy(dx: Int, dy: Int) {
        nativeDragSelectionBy(dx, dy)
        syncRevision()
    }

    fun commitFloatingSelection(): Boolean {
        val committed = nativeCommitFloatingSelection()
        syncRevision()
        return committed
    }

    fun promoteSelectionToLayer(): Int {
        val idx = nativePromoteSelectionToLayer()
        if (idx >= 0) syncRevision()
        return idx
    }

    override fun flipSelection(horizontal: Boolean) {
        nativeFlipSelection(horizontal)
        syncRevision()
    }

    override fun copySelection(): Boolean = nativeCopySelection()

    override fun pasteClipboard(dstX: Int, dstY: Int): Boolean {
        val ok = nativePasteClipboard(dstX, dstY)
        if (ok) syncRevision()
        return ok
    }

    override fun deleteSelection() {
        nativeDeleteSelection()
        syncRevision()
    }

    override fun stampClipboard(
        cx: Int,
        cy: Int,
        symH: Boolean,
        symV: Boolean,
        tiled: Boolean
    ): Boolean {
        val ok = nativeStampClipboard(cx, cy, symH, symV, tiled)
        if (ok) syncRevision()
        return ok
    }

    override fun hasClipboard(): Boolean = nativeHasClipboard()

    override fun blitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray) {
        nativeBlitRgba(dstX, dstY, w, h, argbPixels)
        syncRevision()
    }

    override fun magicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean {
        val ok = nativeMagicWandSelect(x, y, contiguous)
        if (ok) syncRevision()
        return ok
    }

    override fun lassoSelect(xs: IntArray, ys: IntArray): Boolean {
        val ok = nativeLassoSelect(xs, ys)
        if (ok) syncRevision()
        return ok
    }

    override fun moveLayer(layerIndex: Int, delta: Int): Boolean {
        val ok = nativeMoveLayer(layerIndex, delta)
        if (ok) syncRevision()
        return ok
    }

    override fun duplicateLayer(layerIndex: Int): Int {
        val idx = nativeDuplicateLayer(layerIndex)
        if (idx >= 0) syncRevision()
        return idx
    }

    override fun mergeLayerDown(layerIndex: Int): Boolean {
        val ok = nativeMergeLayerDown(layerIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun resizeCanvas(newW: Int, newH: Int, anchorX: Int, anchorY: Int): Boolean {
        val ok = nativeResizeCanvas(newW, newH, anchorX, anchorY)
        if (ok) syncRevision()
        return ok
    }

    override fun cropToSelection(): Boolean {
        val ok = nativeCropToSelection()
        if (ok) syncRevision()
        return ok
    }

    override fun trimCanvas(): Boolean {
        val ok = nativeTrimCanvas()
        if (ok) syncRevision()
        return ok
    }

    override fun upscale2xEpx(): Boolean {
        val ok = nativeUpscale2xEpx()
        if (ok) syncRevision()
        return ok
    }

    override fun clearCel(frameIndex: Int, layerIndex: Int): Boolean {
        val ok = nativeClearCel(frameIndex, layerIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun moveFrame(frameIndex: Int, delta: Int): Boolean {
        val ok = nativeMoveFrame(frameIndex, delta)
        if (ok) syncRevision()
        return ok
    }

    override fun copyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean {
        val ok = nativeCopyCelTo(srcFrame, srcLayer, dstFrame, dstLayer)
        if (ok) syncRevision()
        return ok
    }

    fun copyCel(frameIndex: Int, layerIndex: Int): Boolean = nativeCopyCel(frameIndex, layerIndex)

    fun pasteCel(frameIndex: Int, layerIndex: Int): Boolean {
        val ok = nativePasteCel(frameIndex, layerIndex)
        if (ok) syncRevision()
        return ok
    }

    fun hasCopiedCel(): Boolean = nativeHasCopiedCel()

    override fun unlinkCel(frameIndex: Int, layerIndex: Int): Boolean {
        val ok = nativeUnlinkCel(frameIndex, layerIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun renameLayer(layerIndex: Int, name: String): Boolean {
        val ok = nativeRenameLayer(layerIndex, name)
        if (ok) syncRevision()
        return ok
    }

    override fun setLayerLocked(layerIndex: Int, locked: Boolean): Boolean {
        val ok = nativeSetLayerLocked(layerIndex, locked)
        if (ok) syncRevision()
        return ok
    }

    override fun addGroupLayer(name: String): Int {
        val idx = nativeAddGroupLayer(name)
        syncRevision()
        return idx
    }

    override fun setLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean {
        val ok = nativeSetLayerParent(layerIndex, parentGroupIndex)
        if (ok) syncRevision()
        return ok
    }

    override fun setLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean {
        val ok = nativeSetLayerCollapsed(layerIndex, collapsed)
        if (ok) syncRevision()
        return ok
    }

    override fun convertColorMode(colorMode: Int): Boolean {
        val ok = nativeConvertColorMode(colorMode)
        if (ok) syncRevision()
        return ok
    }

    override fun replaceColor(
        fromArgb: Int,
        toArgb: Int,
        allFrames: Boolean,
        allLayers: Boolean
    ): Int {
        val count = nativeReplaceColor(fromArgb, toArgb, allFrames, allLayers)
        if (count > 0) syncRevision()
        return count
    }

    override fun updatePaletteEntry(index: Int, argbColor: Int): Boolean {
        val ok = nativeUpdatePaletteEntry(index, argbColor)
        if (ok) syncRevision()
        return ok
    }

    override fun extractPaletteFromSprite(maxColors: Int): Int {
        val count = nativeExtractPaletteFromSprite(maxColors)
        if (count > 0) syncRevision()
        return count
    }

    override fun drawText(
        x: Int, y: Int, text: String, argbColor: Int, scale: Int, spacing: Int
    ): Int {
        val count = nativeDrawText(x, y, text, argbColor, scale, spacing)
        if (count > 0) syncRevision()
        return count
    }

    override fun ditherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean {
        val ok = nativeDitherGradient(argbA, argbB, direction, pattern)
        if (ok) syncRevision()
        return ok
    }

    override fun adjustHsb(
        hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean
    ): Int {
        val count = nativeAdjustHsb(hueShiftDeg, satDelta, valDelta, allFrames, allLayers)
        if (count > 0) syncRevision()
        return count
    }

    override fun beginTransaction() {
        nativeBeginTransaction()
    }

    override fun endTransaction() {
        nativeEndTransaction()
        syncRevision()
    }

    data class ClipboardImage(val width: Int, val height: Int, val argbPixels: IntArray)

    fun getClipboardArgb(): ClipboardImage? {
        val raw = nativeGetClipboardRgba() ?: return null
        if (raw.size < 2) return null
        val w = raw[0]
        val h = raw[1]
        if (w <= 0 || h <= 0 || raw.size < 2 + w * h) return null
        return ClipboardImage(w, h, raw.copyOfRange(2, 2 + w * h))
    }

    fun setClipboardArgb(w: Int, h: Int, argbPixels: IntArray) {
        nativeSetClipboardRgba(w, h, argbPixels)
        syncRevision()
    }

    fun getSelectionMask(): ByteArray? = nativeGetSelectionMask()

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
    private external fun nativeGetCompositeRgba(frameIndex: Int, onionMode: Int): IntArray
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
    private external fun nativeSetLayerBlendMode(layerIndex: Int, blendMode: Int)
    private external fun nativeAddFrame(durationMs: Int, copyActive: Boolean): Int
    private external fun nativeDeleteFrame(frameIndex: Int): Boolean
    private external fun nativeSetFrameDuration(frameIndex: Int, durationMs: Int)
    private external fun nativeSetActiveLayerFrame(layerIndex: Int, frameIndex: Int)
    private external fun nativeSetPalette(argbColors: IntArray)
    private external fun nativeAddTag(name: String, fromFrame: Int, toFrame: Int, direction: Int): Int
    private external fun nativeDeleteTag(tagIndex: Int): Boolean
    private external fun nativeLinkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean
    private external fun nativeSetSelection(x: Int, y: Int, w: Int, h: Int)
    private external fun nativeClearSelection()
    private external fun nativeGetSelection(): IntArray
    private external fun nativeGetSelectionMask(): ByteArray?
    private external fun nativeMoveSelection(dx: Int, dy: Int)
    private external fun nativeIsPointInSelection(x: Int, y: Int): Boolean
    private external fun nativeBeginSelectionDrag(): Boolean
    private external fun nativeDragSelectionBy(dx: Int, dy: Int)
    private external fun nativeCommitFloatingSelection(): Boolean
    private external fun nativePromoteSelectionToLayer(): Int
    private external fun nativeFlipSelection(horizontal: Boolean)
    private external fun nativeCopySelection(): Boolean
    private external fun nativePasteClipboard(dstX: Int, dstY: Int): Boolean
    private external fun nativeDeleteSelection()
    private external fun nativeStampClipboard(cx: Int, cy: Int, symH: Boolean, symV: Boolean, tiled: Boolean): Boolean
    private external fun nativeHasClipboard(): Boolean
    private external fun nativeBlitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray)
    private external fun nativeMagicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean
    private external fun nativeLassoSelect(xs: IntArray, ys: IntArray): Boolean
    private external fun nativeMoveLayer(layerIndex: Int, delta: Int): Boolean
    private external fun nativeDuplicateLayer(layerIndex: Int): Int
    private external fun nativeMergeLayerDown(layerIndex: Int): Boolean
    private external fun nativeResizeCanvas(newW: Int, newH: Int, anchorX: Int, anchorY: Int): Boolean
    private external fun nativeCropToSelection(): Boolean
    private external fun nativeTrimCanvas(): Boolean
    private external fun nativeUpscale2xEpx(): Boolean
    private external fun nativeClearCel(frameIndex: Int, layerIndex: Int): Boolean
    private external fun nativeMoveFrame(frameIndex: Int, delta: Int): Boolean
    private external fun nativeCopyCel(frameIndex: Int, layerIndex: Int): Boolean
    private external fun nativePasteCel(frameIndex: Int, layerIndex: Int): Boolean
    private external fun nativeHasCopiedCel(): Boolean
    private external fun nativeCopyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean
    private external fun nativeUnlinkCel(frameIndex: Int, layerIndex: Int): Boolean
    private external fun nativeRenameLayer(layerIndex: Int, name: String): Boolean
    private external fun nativeSetLayerLocked(layerIndex: Int, locked: Boolean): Boolean
    private external fun nativeAddGroupLayer(name: String): Int
    private external fun nativeSetLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean
    private external fun nativeSetLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean
    private external fun nativeConvertColorMode(colorMode: Int): Boolean
    private external fun nativeReplaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean, allLayers: Boolean): Int
    private external fun nativeUpdatePaletteEntry(index: Int, argbColor: Int): Boolean
    private external fun nativeExtractPaletteFromSprite(maxColors: Int): Int
    private external fun nativeDrawText(x: Int, y: Int, text: String, argbColor: Int, scale: Int, spacing: Int): Int
    private external fun nativeDitherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean
    private external fun nativeAdjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean): Int
    private external fun nativeGetClipboardRgba(): IntArray?
    private external fun nativeSetClipboardRgba(w: Int, h: Int, argbPixels: IntArray)
    private external fun nativeBeginTransaction()
    private external fun nativeEndTransaction()
    private external fun nativeUndo(): Boolean
    private external fun nativeRedo(): Boolean
    private external fun nativeCanUndo(): Boolean
    private external fun nativeCanRedo(): Boolean
}
