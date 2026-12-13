package com.bitnib.studio.voxel.render

import android.opengl.GLES30
import java.nio.ByteBuffer

/**
 * Framebuffer plumbing for the HDR scene pass and for offscreen capture.
 *
 * Two targets are managed:
 * - **scene**: colour (RGBA16F when the driver can render to it, RGBA8 otherwise)
 *   plus a depth renderbuffer. The whole PBR pipeline renders here in linear
 *   space, so emissive voxels can exceed 1.0 and reach the bloom pass.
 * - **target**: plain RGBA8 colour, used to composite a final tone-mapped frame
 *   that can be read back for PNG snapshots and turntable frames.
 *
 * The RGBA16F attempt is validated with `glCheckFramebufferStatus` and silently
 * degrades to RGBA8, so no known Adreno/Mali driver can fail the surface.
 */
internal class VoxelOffscreenRenderer {

    private var sceneFbo = 0
    private var sceneColor = 0
    private var sceneDepth = 0
    private var sceneDepthFormat = GLES30.GL_DEPTH_COMPONENT24

    var sceneWidth = 0
        private set
    var sceneHeight = 0
        private set
    var hdrScene = false
        private set

    private var targetFbo = 0
    private var targetColor = 0
    var targetWidth = 0
        private set
    var targetHeight = 0
        private set

    private var hdrAttempted = false
    private var hdrUsable = false

    val sceneReady: Boolean get() = sceneFbo != 0

    /** (Re)creates the scene target when the requested size changes. */
    fun ensureScene(width: Int, height: Int): Boolean {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        if (sceneFbo != 0 && sceneWidth == safeWidth && sceneHeight == safeHeight) return true
        return createScene(safeWidth, safeHeight)
    }

    fun bindScene() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, sceneWidth, sceneHeight)
    }

    fun clearScene(color: FloatArray, alpha: Float) {
        GLES30.glClearColor(color[0], color[1], color[2], alpha)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun sceneTexture(): Int = sceneColor

    fun unbind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun ensureTarget(width: Int, height: Int): Boolean {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        if (targetFbo != 0 && targetWidth == safeWidth && targetHeight == safeHeight) return true
        deleteTarget()
        val fbos = IntArray(1)
        val textures = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, textures, 0)
        targetFbo = fbos[0]
        targetColor = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, targetColor)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, safeWidth, safeHeight, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, targetColor, 0
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        VoxelGl.check("capture target fbo")
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            VoxelGl.logError("capture-target-failed", "Capture target FBO incomplete (0x${Integer.toHexString(status)})")
            deleteTarget()
            return false
        }
        targetWidth = safeWidth
        targetHeight = safeHeight
        return true
    }

    fun bindTarget() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, targetWidth, targetHeight)
    }

    fun targetTexture(): Int = targetColor

    /** Reads the bound target back as tightly packed RGBA8, bottom-up like GL. */
    fun readTarget(into: ByteBuffer) {
        if (targetFbo == 0) return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        into.clear()
        GLES30.glReadPixels(0, 0, targetWidth, targetHeight, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, into)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        VoxelGl.check("readback")
    }

    fun release() {
        deleteScene()
        deleteTarget()
    }

    private fun createScene(width: Int, height: Int): Boolean {
        deleteScene()
        val formats = buildList {
            if (!hdrAttempted || hdrUsable) add(GLES30.GL_RGBA16F)
            add(GLES30.GL_RGBA8)
        }
        for (format in formats) {
            if (tryCreateScene(width, height, format)) {
                hdrScene = format == GLES30.GL_RGBA16F
                hdrUsable = hdrScene
                hdrAttempted = true
                sceneWidth = width
                sceneHeight = height
                VoxelGl.logOnce(
                    "scene-format-${if (hdrScene) "hdr" else "ldr"}",
                    "Scene buffer ${width}x${height} using ${if (hdrScene) "GL_RGBA16F (HDR)" else "GL_RGBA8 (fallback)"}"
                )
                return true
            }
        }
        hdrAttempted = true
        hdrUsable = false
        VoxelGl.logError("scene-fbo-failed", "Scene FBO incomplete at ${width}x$height")
        return false
    }

    private fun tryCreateScene(width: Int, height: Int, colorFormat: Int): Boolean {
        val fbos = IntArray(1)
        val textures = IntArray(1)
        val renderbuffers = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, textures, 0)
        GLES30.glGenRenderbuffers(1, renderbuffers, 0)
        val fbo = fbos[0]
        val color = textures[0]
        val depth = renderbuffers[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, color)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, colorFormat, width, height, 0,
            GLES30.GL_RGBA,
            if (colorFormat == GLES30.GL_RGBA16F) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        var depthFormat = GLES30.GL_DEPTH_COMPONENT24
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depth)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, depthFormat, width, height)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, color, 0
        )
        GLES30.glFramebufferRenderbuffer(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depth
        )
        var status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            depthFormat = GLES30.GL_DEPTH_COMPONENT16
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, depthFormat, width, height)
            status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        }
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        VoxelGl.check("scene fbo 0x${Integer.toHexString(colorFormat)}")

        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glDeleteRenderbuffers(1, renderbuffers, 0)
            GLES30.glDeleteTextures(1, textures, 0)
            GLES30.glDeleteFramebuffers(1, fbos, 0)
            return false
        }
        sceneFbo = fbo
        sceneColor = color
        sceneDepth = depth
        sceneDepthFormat = depthFormat
        return true
    }

    private fun deleteScene() {
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            sceneFbo = 0
        }
        if (sceneColor != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(sceneColor), 0)
            sceneColor = 0
        }
        if (sceneDepth != 0) {
            GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepth), 0)
            sceneDepth = 0
        }
        sceneWidth = 0
        sceneHeight = 0
    }

    private fun deleteTarget() {
        if (targetFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(targetFbo), 0)
            targetFbo = 0
        }
        if (targetColor != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(targetColor), 0)
            targetColor = 0
        }
        targetWidth = 0
        targetHeight = 0
    }

    @Suppress("unused")
    fun depthFormatId(): Int = sceneDepthFormat
}
