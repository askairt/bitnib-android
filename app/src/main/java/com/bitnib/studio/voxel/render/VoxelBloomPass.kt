package com.bitnib.studio.voxel.render

import android.opengl.GLES30

/**
 * Pass 4: half-resolution bright-pass extraction, separable Gaussian blur and
 * the ACES filmic composite that writes the final image into whatever
 * framebuffer is bound (the EGL surface, or the capture target for exports).
 */
internal class VoxelBloomPass {

    private var brightProgram: GlProgram? = null
    private var blurProgram: GlProgram? = null
    private var compositeProgram: GlProgram? = null

    private var fboA = 0
    private var fboB = 0
    private var textureA = 0
    private var textureB = 0

    private var width = 0
    private var height = 0
    private var hdr = false

    /** Framebuffer + viewport the caller had bound when composite() was called. */
    private val destinationFbo = IntArray(1)
    private val destinationViewport = IntArray(4)

    var threshold = 1.0f
    var knee = 0.35f

    fun ensure(sourceWidth: Int, sourceHeight: Int, hdrScene: Boolean): Boolean {
        val targetWidth = (sourceWidth / 2).coerceAtLeast(1)
        val targetHeight = (sourceHeight / 2).coerceAtLeast(1)
        if (brightProgram == null) {
            brightProgram = GlProgram.build("bloom-bright", VoxelShaders.POST_VERTEX, VoxelShaders.BRIGHT_FRAGMENT)
            blurProgram = GlProgram.build("bloom-blur", VoxelShaders.POST_VERTEX, VoxelShaders.BLUR_FRAGMENT)
            compositeProgram = GlProgram.build("composite", VoxelShaders.POST_VERTEX, VoxelShaders.COMPOSITE_FRAGMENT)
        }
        if (fboA != 0 && width == targetWidth && height == targetHeight && hdr == hdrScene) return true
        releaseTargets()
        val internalFormat = if (hdrScene) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val type = if (hdrScene) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE
        val textures = IntArray(2)
        val fbos = IntArray(2)
        GLES30.glGenTextures(2, textures, 0)
        GLES30.glGenFramebuffers(2, fbos, 0)
        for (index in 0 until 2) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[index])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, internalFormat, targetWidth, targetHeight, 0,
                GLES30.GL_RGBA, type, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[index])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, textures[index], 0
            )
        }
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        VoxelGl.check("bloom fbo")
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            VoxelGl.logError("bloom-fbo-failed", "Bloom FBO incomplete (0x${Integer.toHexString(status)})")
            deleteTextures(textures)
            deleteFramebuffers(fbos)
            return false
        }
        textureA = textures[0]
        textureB = textures[1]
        fboA = fbos[0]
        fboB = fbos[1]
        width = targetWidth
        height = targetHeight
        hdr = hdrScene
        VoxelGl.logOnce("bloom-${if (hdrScene) "hdr" else "ldr"}", "Bloom targets ${targetWidth}x$targetHeight")
        return true
    }

    /**
     * Composites [sceneTexture] into the currently bound framebuffer. When
     * [bloomEnabled] is false the bloom textures are still bound (they hold the
     * previous frame), but their contribution is zero.
     */
    fun composite(
        sceneTexture: Int,
        bloomEnabled: Boolean,
        bloomStrength: Float,
        exposure: Float,
        toneMap: Boolean
    ) {
        val bright = brightProgram ?: return
        val blur = blurProgram ?: return
        val composite = compositeProgram ?: return
        if (fboA == 0 || fboB == 0) return

        // The bright pass and the two blur steps rebind framebuffers, so the
        // caller's destination (the EGL surface, or a capture target) is saved
        // here and restored for the final composite. Without this the
        // tone-mapped frame lands in the bloom texture and the screen keeps
        // showing the previous frame whenever bloom is on.
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, destinationFbo, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, destinationViewport, 0)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        if (bloomEnabled && bloomStrength > 0.001f) {
            // Bright pass: scene -> A.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboA)
            GLES30.glViewport(0, 0, width, height)
            bright.use()
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTexture)
            bright.uniform1i("uScene", 0)
            bright.uniform1f("uThreshold", threshold)
            bright.uniform1f("uKnee", knee)
            drawFullscreen()

            // Separable blur: A -> B (horizontal), B -> A (vertical).
            blur.use()
            blur.uniform1i("uSource", 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboB)
            GLES30.glViewport(0, 0, width, height)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureA)
            blur.uniform2f("uStep", 1f / width, 0f)
            drawFullscreen()

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboA)
            GLES30.glViewport(0, 0, width, height)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureB)
            blur.uniform2f("uStep", 0f, 1f / height)
            drawFullscreen()
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, destinationFbo[0])
        GLES30.glViewport(
            destinationViewport[0], destinationViewport[1],
            destinationViewport[2], destinationViewport[3]
        )
        composite.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTexture)
        composite.uniform1i("uScene", 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureA)
        composite.uniform1i("uBloom", 1)
        composite.uniform1f("uBloomStrength", if (bloomEnabled) bloomStrength else 0f)
        composite.uniform1f("uExposure", exposure)
        composite.uniform1f("uToneMap", if (toneMap) 1f else 0f)
        drawFullscreen()

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        VoxelGl.check("composite pass")
    }

    /** Fullscreen triangle from `gl_VertexID`; no buffers or attributes needed. */
    fun drawFullscreen() {
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    fun release() {
        releaseTargets()
        brightProgram?.release()
        blurProgram?.release()
        compositeProgram?.release()
        brightProgram = null
        blurProgram = null
        compositeProgram = null
    }

    private fun releaseTargets() {
        if (textureA != 0 || textureB != 0) deleteTextures(intArrayOf(textureA, textureB))
        if (fboA != 0 || fboB != 0) deleteFramebuffers(intArrayOf(fboA, fboB))
        textureA = 0
        textureB = 0
        fboA = 0
        fboB = 0
        width = 0
        height = 0
    }

    private fun deleteTextures(ids: IntArray) {
        val live = ids.filter { it != 0 }.toIntArray()
        if (live.isNotEmpty()) GLES30.glDeleteTextures(live.size, live, 0)
    }

    private fun deleteFramebuffers(ids: IntArray) {
        val live = ids.filter { it != 0 }.toIntArray()
        if (live.isNotEmpty()) GLES30.glDeleteFramebuffers(live.size, live, 0)
    }
}
