package com.bitnib.studio.voxel.render

import android.opengl.GLES30

/**
 * Pass 1: depth-only shadow map rendered from an orthographic sun/moon camera.
 *
 * The frustum itself is fitted and texel-snapped by
 * [ShaderModMath.buildShadowLightSpace]; this class only owns the FBO, the
 * depth texture and the state bracket. The caller supplies the geometry draw
 * because the chunk VBOs live in the scene renderer.
 */
internal class VoxelShadowPass {

    private var program: GlProgram? = null
    private var framebuffer = 0
    private var depthTexture = 0
    private var resolution = 0
    private var depthFormat = GLES30.GL_DEPTH_COMPONENT24

    var ready = false
        private set

    val resolutionPx: Int get() = resolution

    /**
     * Makes sure the depth target and program exist for [quality]. Returns
     * false when shadows are off or the driver refused every depth format.
     */
    fun ensure(quality: ShadowQuality): Boolean {
        if (!quality.isEnabled) {
            ready = false
            return false
        }
        if (program == null) {
            program = GlProgram.build("shadow", VoxelShaders.SHADOW_VERTEX, VoxelShaders.SHADOW_FRAGMENT)
        }
        if (framebuffer == 0 || resolution != quality.resolution) {
            createTarget(quality.resolution)
        }
        return ready
    }

    /**
     * Renders the shadow map. [drawOpaque] must bind attributes and issue the
     * opaque draws; state and framebuffer bindings are restored afterwards.
     */
    fun render(lightViewProj: FloatArray, drawOpaque: () -> Unit): Boolean {
        val active = program ?: return false
        if (!ready) return false

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, resolution, resolution)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        // Slope-scaled depth bias on top of the shader's constant/bias term.
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(2.4f, 4.0f)
        GLES30.glColorMask(false, false, false, false)

        active.use()
        active.uniformMatrix4("uLightViewProj", lightViewProj)
        drawOpaque()

        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        VoxelGl.check("shadow pass")
        return true
    }

    fun texture(): Int = depthTexture

    fun release() {
        deleteTarget()
        program?.release()
        program = null
    }

    private fun createTarget(size: Int) {
        deleteTarget()
        val formats = intArrayOf(GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_DEPTH_COMPONENT16)
        for (format in formats) {
            val candidate = tryCreate(size, format)
            if (candidate) {
                depthFormat = format
                resolution = size
                ready = true
                VoxelGl.logOnce(
                    "shadow-format-$format",
                    "Shadow pass $size x $size using depth format 0x${Integer.toHexString(format)}"
                )
                return
            }
        }
        ready = false
        VoxelGl.logError("shadow-fbo-failed", "Shadow map FBO incomplete for every depth format at ${size}px")
    }

    private fun tryCreate(size: Int, format: Int): Boolean {
        val fbos = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        val fbo = fbos[0]
        val texture = textures[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, format, size, size, 0,
            GLES30.GL_DEPTH_COMPONENT,
            if (format == GLES30.GL_DEPTH_COMPONENT24) GLES30.GL_UNSIGNED_INT else GLES30.GL_UNSIGNED_SHORT,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_NONE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, texture, 0
        )
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        VoxelGl.check("shadow fbo $format")
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glDeleteTextures(1, textures, 0)
            GLES30.glDeleteFramebuffers(1, fbos, 0)
            return false
        }
        framebuffer = fbo
        depthTexture = texture
        return true
    }

    private fun deleteTarget() {
        if (depthTexture != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(depthTexture), 0)
            depthTexture = 0
        }
        if (framebuffer != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            framebuffer = 0
        }
        resolution = 0
        ready = false
    }

    @Suppress("unused")
    fun depthFormatId(): Int = depthFormat
}
