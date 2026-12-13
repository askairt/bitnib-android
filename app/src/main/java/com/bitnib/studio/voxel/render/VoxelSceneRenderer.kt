package com.bitnib.studio.voxel.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.bitnib.studio.voxel.AxisLock
import com.bitnib.studio.voxel.ChunkMeshData
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.VoxelBox
import com.bitnib.studio.voxel.VoxelCell
import com.bitnib.studio.voxel.VoxelColor
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.ui.VoxelViewModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.pow

/**
 * The Phase 3 render pipeline for the voxel document.
 *
 * A frame is: shadow depth pass -> HDR scene pass (procedural sky, opaque
 * Cook-Torrance GGX, depth-tested overlays, translucent glass/water) ->
 * bright-pass, separable blur and ACES composite into the destination
 * framebuffer. The same scene pass is reused offscreen for PNG snapshots and
 * 360 degree turntable frames.
 *
 * Rendering stays dirty-driven: the native revision decides when chunk meshes
 * and the palette LUT are re-synced, and animated water ticks are requested one
 * frame at a time so `RENDERMODE_WHEN_DIRTY` keeps holding when nothing moves.
 */
internal class VoxelSceneRenderer(
    private val vm: VoxelViewModel,
    private val host: Host
) : GLSurfaceView.Renderer {

    interface Host {
        val viewportWidthPx: Int
        val viewportHeightPx: Int
        val backgroundArgb: Int
        val accentArgb: Int

        fun onViewportChanged(width: Int, height: Int)

        /** Asks the view to schedule one more frame (water/glass animation). */
        fun onAnimatedFrame()
    }

    private val chunks = HashMap<ChunkKey, ChunkBuffers>()

    // A 5-wide sphere brush mirrored on all three axes is ~1000 ghost cubes, so
    // the overlay sinks are sized for that worst case and never truncate.
    private val lineBatch = LineBatch(262_144)
    private val faceBatch = FaceBatch(131_072)

    private var opaqueProgram: GlProgram? = null
    private var translucentProgram: GlProgram? = null
    private var skyProgram: GlProgram? = null
    private var lineProgram: GlProgram? = null
    private var flatProgram: GlProgram? = null

    private val shadowPass = VoxelShadowPass()
    private val bloomPass = VoxelBloomPass()
    private val offscreen = VoxelOffscreenRenderer()

    private var paletteTexture = 0
    private var lineVbo = 0
    private var faceVbo = 0

    private var syncedRevision = -1L
    private var meshedRevision = -1L
    private var syncedWidth = -1
    private var syncedHeight = -1
    private var syncedDepth = -1

    private var hasTranslucentGeometry = false
    private var startNanos = System.nanoTime()
    private var sceneTimeSeconds = 0f
    private var loggedPipeline = ""

    private var readback: ByteBuffer? = null

    private val shadowState = ShadowState()
    private val linearBackground = FloatArray(3)

    // ---- Surface lifecycle -------------------------------------------------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        opaqueProgram = GlProgram.build("pbr-opaque", VoxelShaders.VOXEL_VERTEX, VoxelShaders.VOXEL_FRAGMENT)
        translucentProgram = GlProgram.build(
            "pbr-translucent", VoxelShaders.VOXEL_VERTEX, VoxelShaders.TRANSLUCENT_FRAGMENT
        )
        skyProgram = GlProgram.build("sky", VoxelShaders.POST_VERTEX, VoxelShaders.SKY_FRAGMENT)
        lineProgram = GlProgram.build("overlay-line", VoxelShaders.LINE_VERTEX, VoxelShaders.LINE_FRAGMENT)
        flatProgram = GlProgram.build("overlay-flat", VoxelShaders.FLAT_VERTEX, VoxelShaders.FLAT_FRAGMENT)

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
        VoxelGl.check("surface created")

        startNanos = System.nanoTime()
        releaseChunks()
        // A lost context took every VBO with it, so ask the engine for a full remesh.
        VoxelNativeEngine.markAllChunksDirty()
        syncedRevision = -1L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        host.onViewportChanged(width, height)
    }

    // ---- Frame -------------------------------------------------------------

    override fun onDrawFrame(gl: GL10?) {
        val width = host.viewportWidthPx
        val height = host.viewportHeightPx
        if (width <= 0 || height <= 0) return

        val config = vm.shaderMod
        sceneTimeSeconds = (System.nanoTime() - startNanos) / 1_000_000_000f
        syncPaletteIfNeeded()
        syncMeshes()
        logPipelineIfChanged()

        if (!offscreen.ensureScene(width, height)) {
            GLES30.glViewport(0, 0, width, height)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            return
        }

        val aspect = width.toFloat() / height.toFloat()
        updateBackgroundLinear()

        drawShadowPass(config)

        offscreen.bindScene()
        prepareSceneState()
        offscreen.clearScene(linearBackground, 1f)
        if (config.skyAndFog) drawSky(config, aspect, cameraForward = vm.camera.forward())

        val viewProj = vm.camera.viewProjection(aspect)
        drawChunks(viewProj, config, translucentPass = false)
        drawOverlays(viewProj, config)
        drawChunks(viewProj, config, translucentPass = true)

        offscreen.unbind()
        GLES30.glViewport(0, 0, width, height)
        bloomPass.ensure(width, height, offscreen.hdrScene)
        bloomPass.composite(
            sceneTexture = offscreen.sceneTexture(),
            bloomEnabled = config.bloomActive,
            bloomStrength = config.bloomStrength,
            exposure = config.exposureGain(),
            toneMap = config.toneMapEnabled()
        )

        if (config.waterGlassActive && hasTranslucentGeometry) {
            host.onAnimatedFrame()
        }
    }

    /** Restores the fixed-function state the scene passes assume each frame. */
    private fun prepareSceneState() {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    /**
     * One log line per distinct pipeline state, so `adb logcat` proves which
     * passes ran for each preset during on-device verification.
     */
    private fun logPipelineIfChanged() {
        val description = describePipeline()
        if (description != loggedPipeline) {
            loggedPipeline = description
            VoxelGl.logOnce("pipeline-$description", "Pipeline: $description")
        }
    }

    private fun updateBackgroundLinear() {
        val background = VoxelColor.argbFloats(host.backgroundArgb)
        for (channel in 0 until 3) {
            linearBackground[channel] = background[channel].pow(2.2f)
        }
    }

    // ---- Pass 1: shadows ---------------------------------------------------

    private fun drawShadowPass(config: ShaderModConfig) {
        shadowState.available = false
        if (!config.shadowsEnabled) return
        val info = vm.info
        val resolution = config.shadows.resolution
        if (!shadowPass.ensure(config.shadows)) return

        val center = Vec3(info.width / 2f, info.height / 2f, info.depth / 2f)
        val radius = ShaderModMath.boundingRadius(info.width, info.height, info.depth)
        val light = ShaderModMath.buildShadowLightSpace(center, radius, config.lightDirection(), resolution)

        val rendered = shadowPass.render(light.viewProj) { drawChunkGeometry(castsShadow = true) }
        if (!rendered) return
        shadowState.available = true
        shadowState.viewProj = light.viewProj
        shadowState.texelUv = 1f / resolution.toFloat()
        shadowState.center = light.center
        shadowState.radius = light.radius
    }

    // ---- Sky ---------------------------------------------------------------

    private fun drawSky(config: ShaderModConfig, aspect: Float, cameraForward: Vec3) {
        val program = skyProgram ?: return
        val camera = vm.camera
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        program.use()
        program.uniform3f("uForward", cameraForward.x, cameraForward.y, cameraForward.z)
        val right = camera.right()
        val up = camera.up()
        program.uniform3f("uRight", right.x, right.y, right.z)
        program.uniform3f("uUp", up.x, up.y, up.z)
        program.uniform1f("uTanHalfFov", if (camera.orthographic) 0f else camera.tanHalfFovRadians)
        program.uniform1f("uAspect", aspect)
        program.uniform3f("uZenithColor", ShaderModMath.skyZenith(config.sunElevationDeg))
        program.uniform3f("uHorizonColor", ShaderModMath.skyHorizon(config.sunElevationDeg))
        program.uniform3f("uGroundColor", ShaderModMath.groundColor(config.sunElevationDeg))
        val disc = config.lightDirection()
        program.uniform3f("uDiscDir", disc.x, disc.y, disc.z)
        program.uniform3f("uDiscColor", ShaderModMath.discColor(config.sunElevationDeg))
        program.uniform1f("uDiscSize", ShaderModMath.discSize(config.sunElevationDeg))
        bloomPass.drawFullscreen()
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        VoxelGl.check("sky pass")
    }

    // ---- Mesh sync ---------------------------------------------------------

    private fun syncPaletteIfNeeded() {
        val liveRevision = VoxelNativeEngine.revision.value
        if (liveRevision == syncedRevision) return
        syncedRevision = liveRevision
        uploadPaletteLut(VoxelNativeEngine.paletteLut())
    }

    private fun syncMeshes() {
        val info = vm.info
        if (info.width != syncedWidth || info.height != syncedHeight || info.depth != syncedDepth) {
            syncedWidth = info.width
            syncedHeight = info.height
            syncedDepth = info.depth
            releaseChunks()
        }
        val liveRevision = VoxelNativeEngine.revision.value
        if (liveRevision == meshedRevision) return
        meshedRevision = liveRevision
        for (chunk in VoxelNativeEngine.meshDirtyChunks()) uploadChunk(chunk)
        hasTranslucentGeometry = chunks.values.any { it.translucent.indexCount > 0 }
    }

    // ---- Pass 2/3: opaque and translucent ----------------------------------

    private fun drawChunks(viewProj: FloatArray, config: ShaderModConfig, translucentPass: Boolean) {
        if (chunks.isEmpty()) return
        val program = if (translucentPass) translucentProgram else opaqueProgram
        program ?: return

        program.use()
        program.uniformMatrix4("uViewProj", viewProj)
        program.uniformMatrix4("uLightViewProj", shadowState.viewProj)
        bindMaterialUniforms(program, config)
        program.uniform1f("uShadowEnabled", if (shadowState.available) 1f else 0f)
        program.uniform1f("uShadowTexel", shadowState.texelUv)
        program.uniform1f("uShadowBias", SHADOW_BIAS)
        program.uniform3f("uShadowCenter", shadowState.center.x, shadowState.center.y, shadowState.center.z)
        program.uniform1f("uShadowRadius", shadowState.radius)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
        program.uniform1i("uPalette", 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (shadowState.available) shadowPass.texture() else 0)
        program.uniform1i("uShadowMap", 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        if (translucentPass) {
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }

        drawChunkGeometry(castsShadow = false, translucentPass = translucentPass)

        if (translucentPass) {
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glDepthMask(true)
        }
        VoxelGl.check(if (translucentPass) "translucent pass" else "opaque pass")
    }

    private fun bindMaterialUniforms(program: GlProgram, config: ShaderModConfig) {
        val eye = vm.camera.eye()
        val elevation = config.sunElevationDeg
        program.uniform3f("uCameraPos", eye.x, eye.y, eye.z)
        val light = config.lightDirection()
        program.uniform3f("uSunDir", light.x, light.y, light.z)
        program.uniform3f("uSunColor", ShaderModMath.sunColor(elevation))
        program.uniform3f("uSkyColor", ShaderModMath.skyZenith(elevation))
        program.uniform3f("uGroundColor", ShaderModMath.groundColor(elevation))
        program.uniform3f("uBounceColor", ShaderModMath.bounceColor(elevation))
        val bounce = config.bounceDirection()
        program.uniform3f("uBounceDir", bounce.x, bounce.y, bounce.z)
        program.uniform3f("uFogColor", ShaderModMath.skyHorizon(elevation))
        program.uniform1f("uFogDensity", config.fogDensity)
        program.uniform1f("uAoEnabled", if (config.aoEnabled) 1f else 0f)
        program.uniform1f("uAoStrength", config.aoStrength)
        program.uniform1f("uUnlit", if (config.unlit) 1f else 0f)
        program.uniform1f("uRimStrength", config.rimStrength)
        program.uniform1f("uEmissionBoost", EMISSION_BOOST)
        program.uniform1f("uTime", sceneTimeSeconds)
    }

    /**
     * Binds and draws the chunk meshes. [castsShadow] selects the shadow
     * program, which only needs positions; otherwise both attribute arrays are
     * wired to the PBR layout.
     */
    private fun drawChunkGeometry(castsShadow: Boolean, translucentPass: Boolean = false) {
        for (buffers in chunks.values) {
            val mesh = if (translucentPass) buffers.translucent else buffers.opaque
            if (mesh.indexCount <= 0 || mesh.vbo == 0) continue
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vbo)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VOXEL_VERTEX_STRIDE, 0)
            if (!castsShadow) {
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, VOXEL_VERTEX_STRIDE, 12)
            }
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    // ---- Overlays ----------------------------------------------------------

    private fun drawOverlays(viewProj: FloatArray, config: ShaderModConfig) {
        val info = vm.info
        val gridStep = if (max(info.width, info.depth) > 32) 16 else 8
        val inkArgb = VoxelColor.badgeTextArgb(host.backgroundArgb)
        val accent = host.accentArgb

        lineBatch.reset()
        if (config.gridEnabled) {
            lineBatch.grid(gridStep, -0.012f, info.width, info.depth, VoxelColor.withAlpha(inkArgb, 0.2f), 4)
        }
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
        val program = lineProgram ?: return
        program.use()
        program.uniformMatrix4("uViewProj", viewProj)
        GLES30.glDepthMask(false)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER, lineBatch.byteCount, lineBatch.prepare(), GLES30.GL_STREAM_DRAW
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, VOXEL_LINE_STRIDE, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, VOXEL_LINE_STRIDE, 12)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, lineBatch.vertexCount)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDepthMask(true)
    }

    private fun drawFaces(viewProj: FloatArray, rgba: FloatArray) {
        if (faceBatch.vertexCount == 0) return
        val program = flatProgram ?: return
        program.use()
        program.uniformMatrix4("uViewProj", viewProj)
        program.uniform4f("uColor", rgba)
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

    // ---- Buffers -----------------------------------------------------------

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
        hasTranslucentGeometry = false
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

    // ---- Offscreen export --------------------------------------------------

    /**
     * Renders one full-quality frame through the same pipeline into an RGBA8
     * target and returns it as top-down ARGB ints for a Bitmap. Runs on the GL
     * thread.
     *
     * [yawDeg]/[pitchDeg] temporarily orient the camera for the MCP render tool;
     * null keeps the live view, and the camera is always restored afterwards.
     */
    fun renderSnapshotArgb(
        width: Int,
        height: Int,
        transparent: Boolean,
        yawDeg: Float? = null,
        pitchDeg: Float? = null
    ): IntArray? {
        val camera = vm.camera
        val savedYaw = camera.yawDeg
        val savedPitch = camera.pitchDeg
        if (yawDeg != null) camera.yawDeg = yawDeg
        if (pitchDeg != null) camera.pitchDeg = pitchDeg
        try {
            val config = if (transparent) vm.shaderMod.copy(skyAndFog = false) else vm.shaderMod
            val buffer = renderFrameToTarget(width, height, transparent, config) ?: return null
            return VoxelPixelCodec.rgbaBottomUpToArgb(buffer, width, height, opaque = !transparent)
        } finally {
            camera.yawDeg = savedYaw
            camera.pitchDeg = savedPitch
        }
    }

    /**
     * Renders [frameCount] evenly spaced yaw steps into ABGR frames for the GIF
     * encoder. The live camera is restored afterwards, and [onFrame] receives
     * each frame as soon as it has been read back so nothing else has to hold a
     * second copy.
     */
    fun renderTurntable(
        size: Int,
        frameCount: Int,
        transparent: Boolean,
        onFrame: (index: Int, pixels: IntArray) -> Unit
    ): Boolean {
        if (frameCount <= 0) return false
        val camera = vm.camera
        val savedYaw = camera.yawDeg
        val savedPitch = camera.pitchDeg
        val savedDistance = camera.distance
        val savedTarget = camera.target
        val savedOrtho = camera.orthographic
        val config = if (transparent) vm.shaderMod.copy(skyAndFog = false) else vm.shaderMod
        var ok = true
        try {
            // A square frame needs the fitted orthographic framing, otherwise the
            // narrower horizontal FOV would crop the model at some yaw angles.
            camera.orthographic = true
            camera.distance = camera.fitDistance(vm.info)
            for (frame in 0 until frameCount) {
                camera.yawDeg = ShaderModMath.turntableYawDegrees(savedYaw, frame, frameCount)
                val buffer = renderFrameToTarget(size, size, transparent, config)
                if (buffer == null) {
                    ok = false
                    break
                }
                onFrame(frame, VoxelPixelCodec.rgbaBottomUpToAbgr(buffer, size, size))
            }
        } finally {
            camera.yawDeg = savedYaw
            camera.pitchDeg = savedPitch
            camera.distance = savedDistance
            camera.target = savedTarget
            camera.orthographic = savedOrtho
        }
        return ok
    }

    /**
     * Shared offscreen frame: shadow map, HDR scene, composite into the capture
     * target, then a readback. Returns the reused RGBA buffer, bottom-up.
     */
    private fun renderFrameToTarget(
        width: Int,
        height: Int,
        transparent: Boolean,
        config: ShaderModConfig
    ): ByteArray? {
        syncPaletteIfNeeded()
        syncMeshes()
        if (!offscreen.ensureScene(width, height)) return null
        if (!offscreen.ensureTarget(width, height)) return null
        updateBackgroundLinear()

        drawShadowPass(config)

        val aspect = width.toFloat() / height.toFloat()
        val viewProj = vm.camera.viewProjection(aspect)
        offscreen.bindScene()
        prepareSceneState()
        offscreen.clearScene(linearBackground, if (transparent) 0f else 1f)
        if (!transparent && config.skyAndFog) drawSky(config, aspect, cameraForward = vm.camera.forward())
        drawChunks(viewProj, config, translucentPass = false)
        // No editor overlays in exports: the frame is the artwork, not the HUD.
        drawChunks(viewProj, config, translucentPass = true)

        bloomPass.ensure(width, height, offscreen.hdrScene)
        offscreen.bindTarget()
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        bloomPass.composite(
            sceneTexture = offscreen.sceneTexture(),
            bloomEnabled = config.bloomActive,
            bloomStrength = config.bloomStrength,
            exposure = config.exposureGain(),
            toneMap = config.toneMapEnabled()
        )
        VoxelGl.check("export composite")

        val byteCount = width * height * 4
        val buffer = readback?.takeIf { it.capacity() >= byteCount }
            ?: ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder()).also { readback = it }
        offscreen.readTarget(buffer)
        val bytes = ByteArray(byteCount)
        buffer.position(0)
        buffer.get(bytes)
        offscreen.unbind()
        return bytes
    }

    fun releaseOffscreen() {
        shadowPass.release()
        bloomPass.release()
        offscreen.release()
        opaqueProgram?.release()
        translucentProgram?.release()
        skyProgram?.release()
        lineProgram?.release()
        flatProgram?.release()
    }

    /** Debug snapshot of the live pipeline choices, logged once per state change. */
    fun describePipeline(): String {
        val config = vm.shaderMod
        return "preset=${config.preset} shadows=${config.shadows.label}${if (shadowState.available) "(${shadowPass.resolutionPx})" else ""} " +
            "ao=${config.aoEnabled} bloom=${config.bloomActive} water=${config.waterGlassActive} " +
            "sky=${config.skyAndFog} proj=${if (config.orthographic) "ortho" else "persp"} hdr=${offscreen.hdrScene}"
    }

    private class ShadowState {
        var available = false
        var viewProj: FloatArray = IDENTITY
        var texelUv = 1f / 1024f
        var center = Vec3(0f, 0f, 0f)
        var radius = 1f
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

    private companion object {
        const val SHADOW_BIAS = 0.0028f

        /** Emissive voxels are pushed past 1.0 so the bright pass catches them. */
        const val EMISSION_BOOST = 3.2f

        val IDENTITY = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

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
