package com.bitnib.studio.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProceduralPixelEngineTest {

    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val green = 0xFF00FF00.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun scene(json: String): RenderedScene =
        ProceduralPixelEngine.renderScene(JSONObject(json))

    private fun RenderedLayerFrame.at(x: Int, y: Int): Int = argbPixels[y * width + x]

    private fun RenderedLayerFrame.countOpaque(): Int =
        argbPixels.count { ((it ushr 24) and 0xFF) != 0 }

    private fun RenderedLayerFrame.countColor(color: Int): Int =
        argbPixels.count { it == color }

    /** [minX, minY, maxX, maxY] of opaque pixels, or [-1,-1,-1,-1] when empty. */
    private fun RenderedLayerFrame.opaqueBounds(): IntArray {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                val p = argbPixels[y * width + x]
                if (((p ushr 24) and 0xFF) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX < 0) intArrayOf(-1, -1, -1, -1) else intArrayOf(minX, minY, maxX, maxY)
    }

    // -------------------------------------------------------------- primitives

    @Test
    fun rectFilledAndHollow() {
        val filled = scene(
            """{"width":8,"height":8,"layers":[{"shapes":[
                {"type":"rect","x":1,"y":1,"w":2,"h":2,"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(red, filled.at(1, 1))
        assertEquals(red, filled.at(2, 2))
        assertEquals(0, filled.at(0, 0))
        assertEquals(0, filled.at(3, 1))
        assertEquals(4, filled.countOpaque())

        val hollow = scene(
            """{"width":8,"height":8,"layers":[{"shapes":[
                {"type":"rect","x":1,"y":1,"w":3,"h":3,"color":"#FF0000","filled":false}]}]}"""
        ).frames.single()
        assertEquals(red, hollow.at(1, 1))
        assertEquals(red, hollow.at(3, 3))
        assertEquals(0, hollow.at(2, 2))
        assertEquals(8, hollow.countOpaque())
    }

    @Test
    fun ellipseIsRound() {
        val frame = scene(
            """{"width":12,"height":12,"layers":[{"shapes":[
                {"type":"ellipse","x":0,"y":0,"w":12,"h":12,"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(red, frame.at(6, 6))
        assertEquals(0, frame.at(0, 0))
        assertEquals(0, frame.at(11, 0))
        assertEquals(0, frame.at(0, 11))
        assertEquals(0, frame.at(11, 11))
        val area = frame.countOpaque()
        assertTrue("ellipse area $area should be near pi*6*6", area in 95..120)
        // Symmetric left/right around the vertical centre line.
        for (y in 0 until 12) {
            for (x in 0 until 6) {
                assertEquals(frame.at(x, y), frame.at(11 - x, y))
            }
        }
    }

    @Test
    fun roundedRectClipsCornersAndCapsuleWhenRadiusMaxed() {
        val rounded = scene(
            """{"width":10,"height":10,"layers":[{"shapes":[
                {"type":"rounded_rect","x":0,"y":0,"w":10,"h":10,"radius":4,"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(0, rounded.at(0, 0))
        assertEquals(0, rounded.at(9, 9))
        assertEquals(red, rounded.at(5, 0))
        assertEquals(red, rounded.at(0, 5))
        assertEquals(red, rounded.at(5, 5))

        val capsule = scene(
            """{"width":12,"height":8,"layers":[{"shapes":[
                {"type":"rounded_rect","x":0,"y":0,"w":12,"h":8,"radius":999,"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(0, capsule.at(0, 0))
        assertEquals(0, capsule.at(11, 7))
        assertEquals(red, capsule.at(6, 4))
        assertEquals(red, capsule.at(4, 4))

        val square = scene(
            """{"width":10,"height":10,"layers":[{"shapes":[
                {"type":"rounded_rect","x":0,"y":0,"w":10,"h":10,"radius":0,"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(red, square.at(0, 0))
        assertEquals(100, square.countOpaque())
    }

    @Test
    fun lineHorizontalVerticalAndThick() {
        val horizontal = scene(
            """{"width":10,"height":6,"layers":[{"shapes":[
                {"type":"line","x0":1,"y0":2,"x1":6,"y1":2,"color":"#FF0000"}]}]}"""
        ).frames.single()
        for (x in 1..6) assertEquals(red, horizontal.at(x, 2))
        assertEquals(6, horizontal.countOpaque())

        val thick = scene(
            """{"width":10,"height":8,"layers":[{"shapes":[
                {"type":"line","x0":5,"y0":1,"x1":5,"y1":5,"color":"#FF0000","thickness":3}]}]}"""
        ).frames.single()
        assertEquals(red, thick.at(5, 3))
        assertEquals(red, thick.at(4, 3))
        assertEquals(red, thick.at(6, 3))
        assertEquals(0, thick.at(7, 3))
    }

    @Test
    fun polygonFilledAndOutlined() {
        val filled = scene(
            """{"width":16,"height":12,"layers":[{"shapes":[
                {"type":"polygon","points":[[8,1],[14,10],[2,10]],"color":"#FF0000"}]}]}"""
        ).frames.single()
        assertEquals(red, filled.at(8, 4))
        assertEquals(red, filled.at(8, 9))
        assertEquals(0, filled.at(2, 2))
        assertEquals(0, filled.at(8, 11))

        val hollow = scene(
            """{"width":10,"height":10,"layers":[{"shapes":[
                {"type":"polygon","points":[[1,1],[8,1],[8,8],[1,8]],"color":"#FF0000","filled":false}]}]}"""
        ).frames.single()
        assertEquals(red, hollow.at(1, 1))
        assertEquals(red, hollow.at(7, 4))
        assertEquals(red, hollow.at(4, 7))
        assertEquals(0, hollow.at(4, 4))
    }

    @Test
    fun pixelUsesPaletteKeys() {
        val frame = scene(
            """{"width":8,"height":8,"palette":{"body":"#00FF00"},"layers":[{"shapes":[
                {"type":"pixel","px":3,"py":4,"color":"body"}]}]}"""
        ).frames.single()
        assertEquals(green, frame.at(3, 4))
        assertEquals(1, frame.countOpaque())
    }

    // -------------------------------------------------------------- styling

    @Test
    fun ditherAndGradientFill() {
        val dithered = scene(
            """{"width":8,"height":8,"layers":[{"shapes":[
                {"type":"rect","x":0,"y":0,"w":8,"h":8,"color":"#FF0000","color2":"#0000FF","dither":true}]}]}"""
        ).frames.single()
        assertEquals(64, dithered.countOpaque())
        assertEquals(64, dithered.countColor(red) + dithered.countColor(blue))
        // Top row favours the primary color, bottom row favours color2.
        val topRed = (0 until 8).count { dithered.at(it, 0) == red }
        val topBlue = (0 until 8).count { dithered.at(it, 0) == blue }
        val bottomRed = (0 until 8).count { dithered.at(it, 7) == red }
        val bottomBlue = (0 until 8).count { dithered.at(it, 7) == blue }
        assertTrue(topRed > topBlue)
        assertTrue(bottomBlue > bottomRed)
        assertTrue(dithered.countColor(red) > 0 && dithered.countColor(blue) > 0)

        val banded = scene(
            """{"width":8,"height":8,"layers":[{"shapes":[
                {"type":"rect","x":0,"y":0,"w":8,"h":8,"color":"#FF0000","color2":"#0000FF","dither":false}]}]}"""
        ).frames.single()
        assertEquals(red, banded.at(4, 0))
        assertEquals(red, banded.at(4, 3))
        assertEquals(blue, banded.at(4, 4))
        assertEquals(blue, banded.at(4, 7))

        val stipple = scene(
            """{"width":8,"height":8,"layers":[{"shapes":[
                {"type":"rect","x":0,"y":0,"w":8,"h":8,"color":"#FF0000","dither":true}]}]}"""
        ).frames.single()
        assertEquals(32, stipple.countOpaque())
        assertEquals(red, stipple.at(0, 0))
        assertEquals(0, stipple.at(1, 0))
    }

    @Test
    fun outlineAddsFourNeighborBorderOnly() {
        val frame = scene(
            """{"width":10,"height":10,"layers":[{"shapes":[
                {"type":"rect","x":3,"y":3,"w":4,"h":4,"color":"#FF0000","outline":"#000000"}]}]}"""
        ).frames.single()
        assertEquals(red, frame.at(3, 3))
        assertEquals(red, frame.at(6, 6))
        assertEquals(black, frame.at(2, 3))
        assertEquals(black, frame.at(7, 3))
        assertEquals(black, frame.at(3, 2))
        assertEquals(black, frame.at(3, 7))
        assertEquals("diagonal corners must stay un-outlined", 0, frame.at(2, 2))
        // A 4x4 fill has 16 four-neighbor border pixels (the 4 diagonal ring corners stay empty).
        assertEquals(16 + 16, frame.countOpaque())
        assertEquals(16, frame.countColor(black))
    }

    @Test
    fun shadowIsShiftedSilhouetteUnderneath() {
        val frame = scene(
            """{"width":6,"height":6,"layers":[{"shapes":[
                {"type":"pixel","px":1,"py":1,"color":"#FFFFFF","shadowColor":"#00000080"}]}]}"""
        ).frames.single()
        assertEquals(white, frame.at(1, 1))
        assertEquals(0x80000000.toInt(), frame.at(2, 2))
        assertEquals(2, frame.countOpaque())
    }

    @Test
    fun mirrorXDuplicatesAcrossCanvasAndKeepsCentrePixelOpaque() {
        val mirrored = scene(
            """{"width":10,"height":4,"layers":[{"shapes":[
                {"type":"rect","x":0,"y":0,"w":2,"h":1,"color":"#FF0000","mirrorX":true}]}]}"""
        ).frames.single()
        assertEquals(red, mirrored.at(0, 0))
        assertEquals(red, mirrored.at(1, 0))
        assertEquals(red, mirrored.at(8, 0))
        assertEquals(red, mirrored.at(9, 0))
        assertEquals(4, mirrored.countOpaque())

        val centre = scene(
            """{"width":9,"height":3,"layers":[{"shapes":[
                {"type":"pixel","px":4,"py":1,"color":"#FF0000","mirrorX":true}]}]}"""
        ).frames.single()
        assertEquals(1, centre.countOpaque())
        assertEquals(red, centre.at(4, 1))
    }

    // -------------------------------------------------------------- animation

    @Test
    fun bounceAndPerFrameArraysShiftShapes() {
        val bounce = scene(
            """{"width":8,"height":16,"frameCount":4,"layers":[{"shapes":[
                {"type":"pixel","px":0,"py":12,"color":"#FF0000","animate":{"bounceAmp":2}}]}]}"""
        ).frames
        assertEquals(12, bounce[0].opaqueBounds()[1])
        assertEquals(10, bounce[1].opaqueBounds()[1])
        assertEquals(12, bounce[2].opaqueBounds()[1])
        assertEquals(12, bounce[3].opaqueBounds()[1])

        val offsets = scene(
            """{"width":16,"height":4,"frameCount":4,"layers":[{"shapes":[
                {"type":"pixel","px":0,"py":0,"color":"#FF0000","animate":{"offsetX":[0,2],"offsetY":1}}]}]}"""
        ).frames
        assertEquals(0, offsets[0].opaqueBounds()[0])
        assertEquals(2, offsets[1].opaqueBounds()[0])
        assertEquals(0, offsets[2].opaqueBounds()[0])
        assertEquals(2, offsets[3].opaqueBounds()[0])
        assertEquals(1, offsets[0].opaqueBounds()[1])

        val wave = scene(
            """{"width":8,"height":16,"frameCount":4,"layers":[{"shapes":[
                {"type":"pixel","px":0,"py":8,"color":"#FF0000","animate":{"offsetY":{"wave":"sin","amp":2,"cycles":1}}}]}]}"""
        ).frames
        assertEquals(8, wave[0].opaqueBounds()[1])
        assertEquals(10, wave[1].opaqueBounds()[1])
        assertEquals(8, wave[2].opaqueBounds()[1])
        assertEquals(6, wave[3].opaqueBounds()[1])
    }

    @Test
    fun squashAmpStretchesInAirAndSquashesOnGroundAroundBottomAnchor() {
        val frames = scene(
            """{"width":20,"height":20,"frameCount":4,"layers":[{"shapes":[
                {"type":"ellipse","x":5,"y":5,"w":10,"h":10,"color":"#FF0000","animate":{"squashAmp":0.2}}]}]}"""
        ).frames
        val base = frames[0].opaqueBounds()
        val air = frames[1].opaqueBounds()
        val ground = frames[3].opaqueBounds()

        val baseH = base[3] - base[1] + 1
        val baseW = base[2] - base[0] + 1
        val airH = air[3] - air[1] + 1
        val airW = air[2] - air[0] + 1
        val groundH = ground[3] - ground[1] + 1
        val groundW = ground[2] - ground[0] + 1

        assertTrue("airborne stretch should be taller ($airH vs $baseH)", airH > baseH)
        assertTrue("airborne stretch should be narrower ($airW vs $baseW)", airW < baseW)
        assertTrue("grounded squash should be shorter ($groundH vs $baseH)", groundH < baseH)
        assertTrue("grounded squash should be wider ($groundW vs $baseW)", groundW > baseW)
        // Bottom anchor: the feet stay on the same row.
        assertEquals(base[3], air[3])
        assertEquals(base[3], ground[3])
    }

    @Test
    fun hideAndShowOnFramesProduceBlinkAndDistinctFrames() {
        val eyeOpen = 0xFF112233.toInt()
        val eyeShut = 0xFF445566.toInt()
        val body = 0xFFAA0000.toInt()
        val frames = scene(
            """{"width":8,"height":8,"frameCount":3,"layers":[{"shapes":[
                {"type":"rect","x":0,"y":0,"w":8,"h":8,"color":"#AA0000"},
                {"type":"pixel","px":2,"py":2,"color":"#112233","animate":{"hideOnFrames":[1,2]}},
                {"type":"pixel","px":2,"py":2,"color":"#445566","animate":{"showOnFrames":[1,2]}}]}]}"""
        ).frames
        assertEquals(eyeOpen, frames[0].at(2, 2))
        assertEquals(eyeShut, frames[1].at(2, 2))
        assertEquals(eyeShut, frames[2].at(2, 2))
        assertEquals(body, frames[0].at(0, 0))
        assertEquals(body, frames[1].at(0, 0))
        assertNotEquals(frames[0].argbPixels.toList(), frames[1].argbPixels.toList())
    }

    @Test
    fun scaleChannelsResizeShape() {
        val frames = scene(
            """{"width":20,"height":20,"frameCount":2,"layers":[{"shapes":[
                {"type":"rect","x":8,"y":10,"w":4,"h":4,"color":"#FF0000","animate":{"scaleX":1,"scaleY":[1,2]}}]}]}"""
        ).frames
        val first = frames[0].opaqueBounds()
        val second = frames[1].opaqueBounds()
        assertEquals(4, first[3] - first[1] + 1)
        assertTrue("scaled height should grow", (second[3] - second[1] + 1) > 4)
        assertEquals("bottom anchor keeps the base row", first[3], second[3])
    }

    // -------------------------------------------------------------- layers / linking

    @Test
    fun linkStaticLayerOnlyRendersFrameZeroAndIsReported() {
        val sc = scene(
            """{"width":8,"height":8,"frameCount":4,"layers":[
                {"name":"Background","linkStatic":true,"shapes":[
                    {"type":"rect","x":0,"y":0,"w":8,"h":8,"color":"#0000FF"}]},
                {"name":"Hero","shapes":[
                    {"type":"pixel","px":1,"py":1,"color":"#FF0000","animate":{"offsetX":[0,1,0,1]}}]}]}"""
        )
        assertEquals(4, sc.frameCount)
        assertEquals(2, sc.layers.size)
        assertEquals(listOf(0), sc.linkedStaticLayers)
        assertEquals("Background", sc.layers[0].name)
        assertEquals("Hero", sc.layers[1].name)

        val bgCels = sc.frames.filter { it.layerIndex == 0 }
        assertEquals(1, bgCels.size)
        assertEquals(0, bgCels.single().frameIndex)
        assertTrue(bgCels.single().linkStatic)
        assertEquals(blue, bgCels.single().at(4, 4))

        val heroCels = sc.frames.filter { it.layerIndex == 1 }
        assertEquals(4, heroCels.size)
        assertEquals(listOf(0, 1, 2, 3), heroCels.map { it.frameIndex })
        assertTrue(heroCels.none { it.linkStatic })
        // Layers are rendered independently: hero cels never contain the background blue.
        assertTrue(heroCels.all { it.countColor(blue) == 0 })
        assertEquals(red, heroCels[0].at(1, 1))
    }

    @Test
    fun singleFrameLinkStaticIsNotReportedForLinking() {
        val sc = scene(
            """{"width":4,"height":4,"frameCount":1,"layers":[
                {"name":"Bg","linkStatic":true,"shapes":[{"type":"rect","x":0,"y":0,"w":4,"h":4,"color":"#0000FF"}]}]}"""
        )
        assertTrue(sc.linkedStaticLayers.isEmpty())
        assertTrue(sc.frames.single().linkStatic)
    }

    @Test
    fun paletteIsExposedForSpritePalette() {
        val sc = scene(
            """{"width":4,"height":4,"palette":{"a":"#112233","b":"#44556678"},"layers":[{"shapes":[
                {"type":"pixel","px":0,"py":0,"color":"a"}]}]}"""
        )
        assertEquals(2, sc.paletteArgb.size)
        assertEquals(0xFF112233.toInt(), sc.paletteArgb[0])
        assertEquals(0x78445566, sc.paletteArgb[1])
    }

    // -------------------------------------------------------------- validation

    @Test
    fun invalidSpecsFailWithHelpfulMessages() {
        assertFailsWith("width") {
            scene("""{"width":0,"height":8,"layers":[{"shapes":[]}]}""")
        }
        assertFailsWith("height") {
            scene("""{"width":8,"layers":[{"shapes":[]}]}""")
        }
        assertFailsWith("layers") {
            scene("""{"width":8,"height":8,"layers":[]}""")
        }
        assertFailsWith("frameCount") {
            scene("""{"width":8,"height":8,"frameCount":100,"layers":[{"shapes":[]}]}""")
        }
        assertFailsWith("type") {
            scene("""{"width":8,"height":8,"layers":[{"shapes":[{"type":"triangle","color":"#FF0000"}]}]}""")
        }
        assertFailsWith("unknown color") {
            scene("""{"width":8,"height":8,"layers":[{"shapes":[{"type":"pixel","px":0,"py":0,"color":"body"}]}]}""")
        }
        assertFailsWith("color") {
            scene("""{"width":8,"height":8,"layers":[{"shapes":[{"type":"pixel","px":0,"py":0}]}]}""")
        }
        assertFailsWith("points") {
            scene("""{"width":8,"height":8,"layers":[{"shapes":[{"type":"polygon","points":[[0,0],[1,1]],"color":"#FF0000"}]}]}""")
        }
    }

    @Test
    fun durationsMsClampsAndFallsBackToUniformDuration() {
        val variable = scene(
            """{"width":8,"height":8,"frameCount":4,"durationsMs":[5,83,50,20000],"layers":[{"shapes":[]}]}"""
        )
        assertEquals(
            listOf(ProceduralPixelEngine.MIN_FRAME_DURATION_MS, 83, 50, ProceduralPixelEngine.MAX_FRAME_DURATION_MS),
            variable.frameDurationsMs.toList()
        )

        val uniform = scene(
            """{"width":8,"height":8,"frameCount":3,"durationMs":95,"layers":[{"shapes":[]}]}"""
        )
        assertEquals(listOf(95, 95, 95), uniform.frameDurationsMs.toList())
    }

    @Test
    fun waveChainAnimatesAcrossFramesWithAnchoredRoot() {
        val frames = scene(
            """{"width":24,"height":24,"frameCount":4,"layers":[{"shapes":[
                {"type":"wave_chain","x":16,"y":12,"dx":-1.5,"dy":0.0,"segments":6,"amp":2.5,"cycles":1,"phaseLagDeg":100,"thicknessStart":3,"thicknessEnd":1,"color":"#E63946","outline":"#4A0E17"}]}]}"""
        ).frames
        // Root pixel at (16, 12) stays anchored on every frame.
        assertEquals(0xFFE63946.toInt(), frames[0].at(16, 12))
        assertEquals(0xFFE63946.toInt(), frames[2].at(16, 12))
        assertNotEquals(frames[0].argbPixels.toList(), frames[1].argbPixels.toList())
        assertNotEquals(frames[1].argbPixels.toList(), frames[2].argbPixels.toList())
    }

    @Test
    fun particlesAreDeterministicBySeedAndFollowColorRamp() {
        val spec = """{"width":24,"height":24,"frameCount":6,"layers":[{"shapes":[
            {"type":"particles","x":12,"y":16,"count":12,"seed":42,"vxMin":-1.5,"vxMax":1.5,"vyMin":-3,"vyMax":-1,"gravity":4,"lifeFrames":6,"size":1,"ramp":["#FFF4A3","#FF6C11","#6B0A24"]}]}]}"""
        val runA = scene(spec).frames
        val runB = scene(spec).frames
        for (f in runA.indices) {
            assertEquals("Frame $f must be deterministic", runA[f].argbPixels.toList(), runB[f].argbPixels.toList())
        }
        assertNotEquals(runA[0].argbPixels.toList(), runA[3].argbPixels.toList())
        val uniqueColors = runA.flatMap { it.argbPixels.filter { p -> p != 0 } }.toSet()
        assertTrue("Expected ramp colors to appear (got ${uniqueColors.size})", uniqueColors.size >= 2)
    }

    @Test
    fun glowRendersBoundedRadialDitheredLight() {
        val frame = scene(
            """{"width":24,"height":24,"frameCount":1,"layers":[{"shapes":[
                {"type":"glow","cx":12,"cy":12,"radius":6,"color":"#FF6C1188","dither":true}]}]}"""
        ).frames[0]
        assertTrue("Center should be lit", frame.at(12, 12) != 0)
        assertEquals("Corner outside radius must remain transparent", 0, frame.at(0, 0))
    }

    private fun assertFailsWith(needle: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException mentioning '$needle'")
        } catch (e: IllegalArgumentException) {
            assertTrue("message '${e.message}' should mention '$needle'", e.message.orEmpty().contains(needle, ignoreCase = true))
        }
    }
}
