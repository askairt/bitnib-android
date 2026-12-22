package com.bitnib.studio.ai

import com.bitnib.studio.engine.DrawOptions
import com.bitnib.studio.engine.FrameInfo
import com.bitnib.studio.engine.LayerInfo
import com.bitnib.studio.engine.SelectionState
import com.bitnib.studio.engine.SpriteCommandTarget
import com.bitnib.studio.engine.SpriteInfo
import com.bitnib.studio.mcp.McpProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class McpToolAgentTest {

    private class FakeTarget : SpriteCommandTarget {
        override val revision: StateFlow<Long> = MutableStateFlow(1L)
        var drawCalls = 0

        override fun newSprite(width: Int, height: Int, colorMode: Int) {}
        override fun getSpriteInfoJson(): String =
            """{"width":16,"height":16,"colorMode":"rgba","activeLayer":0,"activeFrame":0,"frameCount":1,"layerCount":1,"layers":[{"index":0,"name":"Layer 1","visible":true}],"frames":[{"index":0,"durationMs":100}],"palette":["#FF6B4AFF","#112233FF"]}"""
        override fun getSpriteInfo(): SpriteInfo = SpriteInfo(
            width = 16, height = 16, colorMode = "rgba", activeLayer = 0, activeFrame = 0,
            frameCount = 1, layerCount = 1,
            layers = listOf(LayerInfo(0, "Layer 1", true, 255, 0, false)),
            frames = listOf(FrameInfo(0, 100)),
            paletteHex = listOf("#FF6B4AFF", "#112233FF")
        )
        override fun getCompositeRgba(frameIndex: Int, onionMode: Int): IntArray = IntArray(256) { 0xFF112233.toInt() }
        override fun getPixelArgb(x: Int, y: Int): Int = 0xFF112233.toInt()
        override fun drawPixels(xs: IntArray, ys: IntArray, argbColors: IntArray, symH: Boolean, symV: Boolean, tiled: Boolean) {
            drawCalls += xs.size
        }
        override fun drawLine(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, erase: Boolean, opts: DrawOptions) {}
        override fun drawRect(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions) {}
        override fun drawEllipse(x0: Int, y0: Int, x1: Int, y1: Int, argbColor: Int, filled: Boolean, erase: Boolean, opts: DrawOptions) {}
        override fun floodFill(x: Int, y: Int, argbColor: Int, contiguous: Boolean, tiled: Boolean) {}
        override fun applyOutline(argbColor: Int, eightWay: Boolean) {}
        override fun rotSpriteCel(angleDegrees: Float) {}
        override fun addLayer(name: String): Int = 1
        override fun removeLayer(layerIndex: Int): Boolean = true
        override fun setLayerVisibility(layerIndex: Int, visible: Boolean) {}
        override fun setLayerOpacity(layerIndex: Int, opacity: Int) {}
        override fun setLayerBlendMode(layerIndex: Int, blendMode: Int) {}
        override fun addFrame(durationMs: Int, copyActive: Boolean): Int = 1
        override fun deleteFrame(frameIndex: Int): Boolean = true
        override fun setFrameDuration(frameIndex: Int, durationMs: Int) {}
        override fun setActiveLayerFrame(layerIndex: Int, frameIndex: Int) {}
        override fun setPalette(argbColors: IntArray) {}
        override fun addTag(name: String, fromFrame: Int, toFrame: Int, direction: Int): Int = 0
        override fun deleteTag(tagIndex: Int): Boolean = true
        override fun linkCel(srcFrame: Int, dstFrame: Int, layerIndex: Int): Boolean = true
        override fun setSelection(x: Int, y: Int, w: Int, h: Int) {}
        override fun clearSelection() {}
        override fun getSelection(): SelectionState = SelectionState()
        override fun moveSelection(dx: Int, dy: Int) {}
        override fun flipSelection(horizontal: Boolean) {}
        override fun copySelection(): Boolean = true
        override fun pasteClipboard(dstX: Int, dstY: Int): Boolean = true
        override fun deleteSelection() {}
        override fun stampClipboard(cx: Int, cy: Int, symH: Boolean, symV: Boolean, tiled: Boolean): Boolean = true
        override fun hasClipboard(): Boolean = false
        override fun blitRgba(dstX: Int, dstY: Int, w: Int, h: Int, argbPixels: IntArray) {}
        override fun magicWandSelect(x: Int, y: Int, contiguous: Boolean): Boolean = true
        override fun lassoSelect(xs: IntArray, ys: IntArray): Boolean = true
        override fun moveLayer(layerIndex: Int, delta: Int): Boolean = true
        override fun duplicateLayer(layerIndex: Int): Int = 1
        override fun mergeLayerDown(layerIndex: Int): Boolean = true
        override fun resizeCanvas(newW: Int, newH: Int, anchorX: Int, anchorY: Int): Boolean = true
        override fun cropToSelection(): Boolean = true
        override fun trimCanvas(): Boolean = true
        override fun upscale2xEpx(): Boolean = true
        override fun clearCel(frameIndex: Int, layerIndex: Int): Boolean = true
        override fun unlinkCel(frameIndex: Int, layerIndex: Int): Boolean = true
        override fun moveFrame(frameIndex: Int, delta: Int): Boolean = true
        override fun copyCelTo(srcFrame: Int, srcLayer: Int, dstFrame: Int, dstLayer: Int): Boolean = true
        override fun renameLayer(layerIndex: Int, name: String): Boolean = true
        override fun setLayerLocked(layerIndex: Int, locked: Boolean): Boolean = true
        override fun addGroupLayer(name: String): Int = 1
        override fun setLayerParent(layerIndex: Int, parentGroupIndex: Int): Boolean = true
        override fun setLayerCollapsed(layerIndex: Int, collapsed: Boolean): Boolean = true
        override fun convertColorMode(colorMode: Int): Boolean = true
        override fun replaceColor(fromArgb: Int, toArgb: Int, allFrames: Boolean, allLayers: Boolean): Int = 0
        override fun updatePaletteEntry(index: Int, argbColor: Int): Boolean = true
        override fun extractPaletteFromSprite(maxColors: Int): Int = 1
        override fun drawText(x: Int, y: Int, text: String, argbColor: Int, scale: Int, spacing: Int): Int = 0
        override fun ditherGradient(argbA: Int, argbB: Int, direction: Int, pattern: Int): Boolean = true
        override fun adjustHsb(hueShiftDeg: Float, satDelta: Float, valDelta: Float, allFrames: Boolean, allLayers: Boolean): Int = 0
        override fun undo(): Boolean = true
        override fun redo(): Boolean = true
        override fun canUndo(): Boolean = true
        override fun canRedo(): Boolean = true
        override fun loadAseprite(bytes: ByteArray): Boolean = true
        override fun saveAseprite(): ByteArray = byteArrayOf()
    }

    private val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 9, 9, 4)

    private fun protocol(target: FakeTarget): McpProtocol = McpProtocol(
        engine = target,
        pngEncoder = { _, _, _, _ -> fakePng }
    )

    private class ScriptedClient(
        private val responses: List<ChatResponse>,
        private val onCall: (suspend (Int) -> Unit)? = null
    ) : OpenAiChatClient {
        val requests = ArrayList<ChatRequest>()
        override suspend fun chatCompletion(request: ChatRequest): ChatResponse {
            requests.add(request)
            val index = requests.size - 1
            onCall?.invoke(index)
            return responses.getOrElse(index) { responses.last() }
        }
    }

    private fun toolCall(id: String, name: String, args: String) =
        OpenAiToolCall(id = id, name = name, argumentsJson = args)

    private fun settings(
        maxSteps: Int = 12,
        vision: Boolean = true,
        compact: Boolean = true,
        proMode: Boolean = false
    ) = AiSettings(
        presetId = "openai",
        baseUrl = "https://api.openai.com/v1",
        model = "mock-model",
        apiKey = "test-key",
        maxToolSteps = maxSteps,
        visionEnabled = vision,
        compactToolSet = compact,
        proMode = proMode
    )

    @Test
    fun multiTurnLoopDrawsGridVerifiesWithPngAndFinishes() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        val client = ScriptedClient(
            listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(
                        toolCall(
                            "call_draw",
                            "draw_grid",
                            """{"palette":{"A":"#FF0000"},"rows":["AA","AA"]}"""
                        )
                    ),
                    finishReason = "tool_calls",
                    usage = TokenUsage(10, 5, 15)
                ),
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_png", "export_png", """{"scale":4}""")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(20, 5, 25)
                ),
                ChatResponse(
                    content = "Here is your 2x2 red square!",
                    toolCalls = emptyList(),
                    finishReason = "stop",
                    usage = TokenUsage(30, 10, 40)
                )
            )
        )
        val events = ArrayList<AgentEvent>()
        val agent = McpToolAgent(client, proto, settings())
        val result = agent.run(
            history = emptyList(),
            userPrompt = "Draw a red square",
            onEvent = { events.add(it) }
        )

        assertEquals("Here is your 2x2 red square!", result.finalText)
        assertEquals(3, result.steps)
        assertFalse(result.stoppedByCircuitBreaker)
        assertFalse(result.stoppedByStepLimit)
        assertEquals(4, target.drawCalls)

        assertEquals(2, result.toolCalls.size)
        assertEquals("draw_grid", result.toolCalls[0].name)
        assertEquals(ToolCallStatus.OK, result.toolCalls[0].status)
        assertEquals("export_png", result.toolCalls[1].name)
        assertEquals(ToolCallStatus.OK, result.toolCalls[1].status)
        assertNotNull(result.toolCalls[1].pngBytes)
        assertTrue(fakePng.contentEquals(result.toolCalls[1].pngBytes))
        assertNull(result.toolCalls[0].pngBytes)

        // Token usage accumulated across all three calls
        assertEquals(60, result.usage.promptTokens)
        assertEquals(20, result.usage.completionTokens)
        assertEquals(80, result.usage.totalTokens)
        val lastUsageEvent = events.filterIsInstance<AgentEvent.Usage>().last()
        assertEquals(80, lastUsageEvent.total.totalTokens)
        assertTrue(events.filterIsInstance<AgentEvent.AssistantText>().last().isFinal)

        // Request 1: system prompt has live canvas context + compact tools
        val firstRequest = client.requests[0]
        assertEquals("mock-model", firstRequest.model)
        assertEquals("system", firstRequest.messages[0].role)
        assertTrue(firstRequest.messages[0].content!!.contains("16×16"))
        assertTrue(firstRequest.messages[0].content!!.contains("draw_grid"))
        assertTrue(firstRequest.messages[0].content!!.contains("batch_calls"))
        assertTrue(firstRequest.tools.isNotEmpty())
        assertTrue(firstRequest.tools.none { it.name == "export_gif" })
        assertEquals("user", firstRequest.messages.last().role)
        assertEquals("Draw a red square", firstRequest.messages.last().content)

        // Request 2: assistant tool_calls + tool result message are sent back
        val secondRequest = client.requests[1]
        val assistantMsg = secondRequest.messages.first { it.role == "assistant" }
        assertEquals("call_draw", assistantMsg.toolCalls.single().id)
        val toolMsg = secondRequest.messages.first { it.role == "tool" }
        assertEquals("call_draw", toolMsg.toolCallId)
        assertTrue(toolMsg.content!!.contains("\"count\":4"))

        // Request 3: vision enabled -> PNG preview attached as a multimodal user message
        val thirdRequest = client.requests[2]
        val imageMsg = thirdRequest.messages.last { it.role == "user" }
        assertEquals(Base64.getEncoder().encodeToString(fakePng), imageMsg.imageBase64Png)
        // The export_png tool result was sent with its tool_call_id too
        assertEquals("call_png", thirdRequest.messages.last { it.role == "tool" }.toolCallId)
    }

    @Test
    fun visionDisabledDoesNotAttachImageMessages() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        val client = ScriptedClient(
            listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_png", "export_png", "{}")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(1, 1, 2)
                ),
                ChatResponse("Done", emptyList(), "stop", TokenUsage(1, 1, 2))
            )
        )
        val agent = McpToolAgent(client, proto, settings(vision = false))
        val result = agent.run(history = emptyList(), userPrompt = "render")
        assertEquals("Done", result.finalText)
        assertNotNull(result.toolCalls.single().pngBytes)
        val thirdMessages = client.requests[1].messages
        assertTrue(thirdMessages.none { it.imageBase64Png != null })
    }

    @Test
    fun stepLimitStopsRunawayToolCalls() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        val alwaysCall = ChatResponse(
            content = null,
            toolCalls = listOf(toolCall("call_draw", "draw_grid", """{"palette":{"A":"#00FF00"},"rows":["A"]}""")),
            finishReason = "tool_calls",
            usage = TokenUsage(2, 2, 4)
        )
        val client = ScriptedClient(listOf(alwaysCall))
        val agent = McpToolAgent(client, proto, settings(maxSteps = 2))
        val result = agent.run(history = emptyList(), userPrompt = "loop forever")

        assertTrue(result.stoppedByStepLimit)
        assertFalse(result.stoppedByCircuitBreaker)
        assertEquals(2, result.steps)
        assertEquals(2, client.requests.size)
        assertTrue(result.finalText.contains("max tool steps"))
    }

    @Test
    fun circuitBreakerStopsAfterThreeIdenticalFailures() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        // draw_line without required x0/y0/x1/y1 -> McpProtocol returns isError = true every time
        val failingCall = ChatResponse(
            content = null,
            toolCalls = listOf(toolCall("call_bad", "draw_line", """{"color":"#FF0000"}""")),
            finishReason = "tool_calls",
            usage = TokenUsage(1, 1, 2)
        )
        val client = ScriptedClient(listOf(failingCall))
        val agent = McpToolAgent(client, proto, settings(maxSteps = 10))
        val result = agent.run(history = emptyList(), userPrompt = "break the loop")

        assertTrue(result.stoppedByCircuitBreaker)
        assertFalse(result.stoppedByStepLimit)
        assertEquals(3, result.steps)
        assertEquals(3, client.requests.size)
        assertEquals(3, result.toolCalls.size)
        assertTrue(result.toolCalls.all { it.status == ToolCallStatus.ERROR })
        assertTrue(result.finalText.contains("Stopped after 3 identical failed tool calls"))
    }

    @Test
    fun cancellingTheRunStopsCooperatively() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        val secondCallStarted = CompletableDeferred<Unit>()
        val client = ScriptedClient(
            responses = listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_draw", "draw_grid", """{"palette":{"A":"#FF0000"},"rows":["A"]}""")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(1, 1, 2)
                )
            ),
            onCall = { index ->
                if (index >= 1) {
                    secondCallStarted.complete(Unit)
                    delay(60_000)
                }
            }
        )
        val agent = McpToolAgent(client, proto, settings())
        var completedNormally = false
        val job = launch {
            agent.run(history = emptyList(), userPrompt = "cancel me")
            completedNormally = true
        }
        secondCallStarted.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(completedNormally)
        assertFalse(job.isActive)
        assertEquals(1, target.drawCalls)
    }

    @Test
    fun canvasContextSummaryReflectsLiveSprite() {
        val summary = McpToolAgent.buildCanvasContextSummary(protocol(FakeTarget()))
        assertTrue(summary.contains("16×16"))
        assertTrue(summary.contains("rgba"))
        assertTrue(summary.contains("Layer 1"))
        assertTrue(summary.contains("#FF6B4AFF"))
    }

    private class FlakyClient(
        private val failures: List<Exception>
    ) : OpenAiChatClient {
        var attempts = 0

        override suspend fun chatCompletion(request: ChatRequest): ChatResponse =
            error("chatCompletion is not used by the agent")

        override suspend fun chatCompletionStream(
            request: ChatRequest,
            onDelta: (textDelta: String, reasoningDelta: String) -> Unit
        ): ChatResponse {
            val index = attempts++
            if (index < failures.size) {
                onDelta("partial", "")
                throw failures[index]
            }
            onDelta("Recovered", "")
            return ChatResponse("Recovered", emptyList(), "stop", TokenUsage(1, 1, 2))
        }
    }

    @Test
    fun proModeLoadsFullToolsetRaiseStepFloorAndAddsWorkflowGuide() = runBlocking {
        val target = FakeTarget()
        val proto = protocol(target)
        val toolStep = ChatResponse(
            content = null,
            toolCalls = listOf(toolCall("call_draw", "draw_grid", """{"palette":{"A":"#00FF00"},"rows":["A"]}""")),
            finishReason = "tool_calls",
            usage = TokenUsage(1, 1, 2)
        )
        val doneReply = ChatResponse("Done!", emptyList(), "stop", TokenUsage(1, 1, 2))
        val scripted = List(20) { toolStep } + doneReply
        val client = ScriptedClient(scripted)
        val agent = McpToolAgent(
            client,
            proto,
            settings(maxSteps = 3, compact = true, proMode = true),
            retryDelaysMs = listOf(1L, 1L)
        )
        val result = agent.run(history = emptyList(), userPrompt = "walk cycle")

        // Pro Mode overrides compactToolSet and removes the maxToolSteps limit.
        assertFalse(result.stoppedByStepLimit)
        assertEquals(21, result.steps)
        assertEquals(21, client.requests.size)
        assertEquals("Done!", result.finalText)

        val first = client.requests.first()
        assertTrue(first.tools.any { it.name == "export_gif" })
        assertTrue(first.tools.any { it.name == "render_procedural_animation" })
        val system = first.messages.first().content!!
        assertTrue(system.contains("Pro Mode workflow"))
        assertTrue(system.contains("render_procedural_animation"))
        assertTrue(system.contains("export_sprite_sheet"))
    }

    @Test
    fun proModeRetriesTransientNetworkErrorsAndEmitsStreamReset() = runBlocking {
        val client = FlakyClient(
            listOf(
                OpenAiException("Network error contacting the AI provider: Software caused connection abort"),
                OpenAiException("Network error contacting the AI provider: Connection reset")
            )
        )
        val events = ArrayList<AgentEvent>()
        val agent = McpToolAgent(
            client,
            protocol(FakeTarget()),
            settings(proMode = true),
            retryDelaysMs = listOf(1L, 1L)
        )
        val result = agent.run(history = emptyList(), userPrompt = "hi", onEvent = { events.add(it) })

        assertEquals(3, client.attempts)
        assertEquals("Recovered", result.finalText)
        assertEquals(2, events.count { it is AgentEvent.StreamReset })
    }

    @Test
    fun proModeDoesNotRetryNonTransientErrors() = runBlocking {
        val client = FlakyClient(
            listOf(OpenAiException("Authentication failed (HTTP 401). Check your API key in AI Settings."))
        )
        val agent = McpToolAgent(
            client,
            protocol(FakeTarget()),
            settings(proMode = true),
            retryDelaysMs = listOf(1L, 1L)
        )
        var thrown: Exception? = null
        try {
            agent.run(history = emptyList(), userPrompt = "hi")
        } catch (e: Exception) {
            thrown = e
        }
        assertNotNull(thrown)
        assertTrue(thrown!!.message!!.contains("Authentication failed"))
        assertEquals(1, client.attempts)
    }

    @Test
    fun nonProModeDoesNotRetryTransientErrors() = runBlocking {
        val client = FlakyClient(
            listOf(OpenAiException("Network error contacting the AI provider: Connection reset"))
        )
        val agent = McpToolAgent(
            client,
            protocol(FakeTarget()),
            settings(proMode = false),
            retryDelaysMs = listOf(1L, 1L)
        )
        var failed = false
        try {
            agent.run(history = emptyList(), userPrompt = "hi")
        } catch (e: OpenAiException) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(1, client.attempts)
    }

    @Test
    fun transientNetworkErrorMatcherRecognisesSocketDropsOnly() {
        assertTrue(McpToolAgent.isTransientNetworkError(OpenAiException("Software caused connection abort")))
        assertTrue(McpToolAgent.isTransientNetworkError(OpenAiException("EOF while reading response")))
        assertTrue(McpToolAgent.isTransientNetworkError(OpenAiException("Read timed out")))
        assertTrue(McpToolAgent.isTransientNetworkError(OpenAiException("Connection reset by peer")))
        assertFalse(McpToolAgent.isTransientNetworkError(OpenAiException("Rate limited or out of credits (HTTP 429)")))
        assertFalse(McpToolAgent.isTransientNetworkError(OpenAiException("Provider returned a non-JSON response")))
    }

    @Test
    fun referenceImageIsAttachedWithPromptGuidance() = runBlocking {
        val client = ScriptedClient(
            listOf(ChatResponse("Done", emptyList(), "stop", TokenUsage(1, 1, 2)))
        )
        val agent = McpToolAgent(client, protocol(FakeTarget()), settings())
        agent.run(
            history = emptyList(),
            userPrompt = "turn this photo into a 32x32 sprite",
            referencePngBase64 = "REFBASE64"
        )

        val request = client.requests.first()
        val system = request.messages.first().content!!
        assertTrue(system.contains("Reference image workflow"))
        assertTrue(system.contains("render_procedural_animation"))
        val userMsg = request.messages.last()
        assertEquals("user", userMsg.role)
        assertEquals("REFBASE64", userMsg.referenceImageBase64Png)
        assertTrue(userMsg.content!!.contains("turn this photo into a 32x32 sprite"))
        assertTrue(userMsg.content!!.contains("reference image is attached"))
    }

    @Test
    fun withoutReferenceImageNoReferenceGuidanceIsInjected() = runBlocking {
        val client = ScriptedClient(
            listOf(ChatResponse("Done", emptyList(), "stop", TokenUsage(1, 1, 2)))
        )
        val agent = McpToolAgent(client, protocol(FakeTarget()), settings())
        agent.run(history = emptyList(), userPrompt = "draw a slime")
        val request = client.requests.first()
        assertFalse(request.messages.first().content!!.contains("Reference image workflow"))
        assertNull(request.messages.last().referenceImageBase64Png)
        assertEquals("draw a slime", request.messages.last().content)
    }
}
