package com.bitnib.studio.ai

import com.bitnib.studio.mcp.McpProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

sealed interface AgentEvent {
    data class AssistantText(val text: String, val isFinal: Boolean) : AgentEvent
    data class AssistantDelta(val text: String) : AgentEvent
    data class Reasoning(val text: String) : AgentEvent
    data class ReasoningDelta(val text: String) : AgentEvent
    data class ToolCalls(val records: List<ToolCallRecord>) : AgentEvent
    data class Usage(val total: TokenUsage) : AgentEvent
    data class StepStarted(val step: Int) : AgentEvent

    /** The current step's stream dropped and is being retried from scratch. */
    data class StreamReset(val reason: String) : AgentEvent
}

data class AgentRunResult(
    val finalText: String,
    val assistantTurns: List<String>,
    val toolCalls: List<ToolCallRecord>,
    val usage: TokenUsage,
    val steps: Int,
    val stoppedByCircuitBreaker: Boolean,
    val stoppedByStepLimit: Boolean,
    val reasoning: String = ""
)

/**
 * Bounded tool-calling loop that lets an OpenAI-compatible model drive Bitnib's in-process MCP
 * tools ([McpProtocol]) without any local HTTP server or Termux.
 */
class McpToolAgent(
    private val client: OpenAiChatClient,
    private val protocol: McpProtocol,
    private val settings: AiSettings,
    private val retryDelaysMs: List<Long> = PRO_MODE_RETRY_DELAYS_MS
) {
    private val toolDefs: List<OpenAiToolDef> by lazy {
        McpOpenAiSchemaConverter.convertTools(
            protocol.getToolsJson(),
            compact = settings.compactToolSet && !settings.proMode
        )
    }

    fun buildSystemPrompt(hasReferenceImage: Boolean = false): String {
        val canvasContext = buildCanvasContextSummary(protocol)
        return buildString {
            appendLine("You are Bitnib AI, an expert pixel artist driving Bitnib 2D's live canvas on Android through Bitnib MCP tools.")
            appendLine("Rules:")
            appendLine("- Prefer `draw_grid` for whole sprites/icons and `batch_calls` for multi-step edits: they execute as ONE Undo step.")
            appendLine("- Coordinates are integer pixels with (0,0) at the top-left. Colors are hex `#RRGGBB` or `#RRGGBBAA`.")
            appendLine("- Call `export_png` to visually verify the result before you finish.")
            appendLine("- Only call the provided tools with valid arguments; never invent tool names.")
            appendLine("- Response style: ${settings.verbosity.promptInstruction}")
            if (hasReferenceImage) {
                appendLine()
                appendLine(REFERENCE_IMAGE_GUIDE)
            }
            if (settings.proMode) {
                appendLine()
                appendLine(PRO_MODE_GUIDE)
            }
            if (settings.pixelArtGuide) {
                appendLine()
                appendLine(PIXEL_ART_CRAFT_GUIDE)
            }
            val skillSection = AiSkillPacks.buildSection(settings.enabledSkills)
            if (skillSection.isNotBlank()) {
                appendLine()
                appendLine(skillSection)
            }
            if (canvasContext.isNotBlank()) {
                appendLine()
                appendLine("Live canvas:")
                appendLine(canvasContext)
            }
            if (settings.systemPromptAddon.isNotBlank()) {
                appendLine()
                appendLine(settings.systemPromptAddon)
            }
        }.trim()
    }

    suspend fun run(
        history: List<ChatMessage> = emptyList(),
        userPrompt: String,
        attachedPngBase64: String? = null,
        referencePngBase64: String? = null,
        onEvent: (AgentEvent) -> Unit = {}
    ): AgentRunResult {
        val cleanSettings = settings.sanitized()
        val hasReference = !referencePngBase64.isNullOrBlank()
        val effectiveMaxToolSteps = if (cleanSettings.proMode) {
            Int.MAX_VALUE
        } else {
            cleanSettings.maxToolSteps
        }
        val messages = ArrayList<OpenAiMessage>()
        messages.add(OpenAiMessage.system(buildSystemPrompt(hasReferenceImage = hasReference)))
        for (msg in history) {
            when (msg.role) {
                ChatRole.USER -> if (msg.text.isNotBlank()) {
                    messages.add(OpenAiMessage.user(msg.text, msg.pngBytes?.let { encodePngBase64(it) }))
                }
                ChatRole.ASSISTANT -> if (msg.text.isNotBlank()) {
                    messages.add(OpenAiMessage.assistant(msg.text, emptyList()))
                }
                ChatRole.SYSTEM -> Unit
            }
        }
        val userMessageText = if (hasReference) {
            "$userPrompt\n\n[A reference image is attached to this message — use it as the visual source for the pixel art.]"
        } else {
            userPrompt
        }
        messages.add(OpenAiMessage.user(userMessageText, attachedPngBase64, referencePngBase64))

        val assistantTurns = ArrayList<String>()
        val reasoningTurns = ArrayList<String>()
        val allRecords = ArrayList<ToolCallRecord>()
        var usageTotal = TokenUsage()
        var steps = 0
        var identicalFailures = 0
        var lastFailedSignature: String? = null
        var stoppedByCircuitBreaker = false
        var stoppedByStepLimit = false
        var finalText = ""

        while (steps < effectiveMaxToolSteps) {
            currentCoroutineContext().ensureActive()
            steps++
            onEvent(AgentEvent.StepStarted(steps))

            val streamedText = StringBuilder()
            val streamedReasoning = StringBuilder()
            val request = ChatRequest(
                baseUrl = cleanSettings.baseUrl,
                apiKey = cleanSettings.apiKey,
                model = cleanSettings.model,
                messages = messages.toList(),
                tools = if (toolDefs.isEmpty()) emptyList() else toolDefs,
                temperature = cleanSettings.temperature,
                reasoningEffort = cleanSettings.reasoningEffort.apiValue
            )
            val response = chatWithRetry(
                request = request,
                onRetry = {
                    streamedText.setLength(0)
                    streamedReasoning.setLength(0)
                    onEvent(AgentEvent.StreamReset("Network dropped, retrying request…"))
                },
                onDelta = { textDelta, reasoningDelta ->
                    if (reasoningDelta.isNotEmpty()) {
                        streamedReasoning.append(reasoningDelta)
                        onEvent(AgentEvent.ReasoningDelta(reasoningDelta))
                    }
                    if (textDelta.isNotEmpty()) {
                        streamedText.append(textDelta)
                        onEvent(AgentEvent.AssistantDelta(textDelta))
                    }
                }
            )
            usageTotal = usageTotal + response.usage
            onEvent(AgentEvent.Usage(usageTotal))

            val stepReasoning = response.reasoning?.trim().orEmpty()
            if (stepReasoning.isNotEmpty()) {
                reasoningTurns.add(stepReasoning)
                if (streamedReasoning.isEmpty()) {
                    onEvent(AgentEvent.Reasoning(stepReasoning))
                }
            }

            val content = response.content?.trim().orEmpty()
            if (content.isNotEmpty()) {
                assistantTurns.add(content)
                if (streamedText.isEmpty()) {
                    onEvent(AgentEvent.AssistantText(content, isFinal = response.toolCalls.isEmpty()))
                }
            }

            if (response.toolCalls.isEmpty()) {
                if (content.isNotEmpty()) messages.add(OpenAiMessage.assistant(content, emptyList()))
                finalText = content
                return AgentRunResult(
                    finalText = finalText,
                    assistantTurns = assistantTurns,
                    toolCalls = allRecords.toList(),
                    usage = usageTotal,
                    steps = steps,
                    stoppedByCircuitBreaker = false,
                    stoppedByStepLimit = false,
                    reasoning = reasoningTurns.joinToString("\n\n")
                )
            }

            messages.add(OpenAiMessage.assistant(content.ifEmpty { null }, response.toolCalls))

            val stepImages = ArrayList<Pair<String, ByteArray>>()
            for (call in response.toolCalls) {
                currentCoroutineContext().ensureActive()
                val runningRecord = ToolCallRecord(
                    id = call.id,
                    name = call.name,
                    argsJson = call.argumentsJson,
                    status = ToolCallStatus.RUNNING,
                    summary = McpOpenAiSchemaConverter.summarizeArgs(call.argumentsJson)
                )
                allRecords.add(runningRecord)
                onEvent(AgentEvent.ToolCalls(allRecords.toList()))

                val rpcReply = protocol.handleJsonRpc(
                    McpOpenAiSchemaConverter.buildToolCallRpc(
                        id = allRecords.size.toLong(),
                        name = call.name,
                        argumentsJson = call.argumentsJson
                    )
                )
                val toolResult = McpOpenAiSchemaConverter.extractToolResult(rpcReply)
                val pngBytes = toolResult.firstPngBytes()
                val finishedRecord = runningRecord.copy(
                    status = if (toolResult.isError) ToolCallStatus.ERROR else ToolCallStatus.OK,
                    summary = toolResult.summaryLine(),
                    resultPreview = toolResult.summaryLine(600),
                    pngBytes = pngBytes
                )
                val idx = allRecords.indexOfLast { it.id == call.id && it.status == ToolCallStatus.RUNNING }
                if (idx >= 0) allRecords[idx] = finishedRecord else allRecords.add(finishedRecord)
                onEvent(AgentEvent.ToolCalls(allRecords.toList()))

                val modelText = buildModelFacingResult(call.name, toolResult)
                messages.add(OpenAiMessage.tool(call.id, modelText))

                if (pngBytes != null && pngBytes.isNotEmpty()) {
                    stepImages.add(call.name to pngBytes)
                }

                if (toolResult.isError) {
                    val signature = "${call.name}:${call.argumentsJson}"
                    if (signature == lastFailedSignature) {
                        identicalFailures++
                    } else {
                        lastFailedSignature = signature
                        identicalFailures = 1
                    }
                } else {
                    lastFailedSignature = null
                    identicalFailures = 0
                }
            }

            if (cleanSettings.visionEnabled && stepImages.isNotEmpty()) {
                val first = stepImages.first()
                val note = buildString {
                    append("Rendered preview from `export_png`/tool output (call: ${first.first}). Inspect it and refine the sprite if anything looks wrong.")
                    if (stepImages.size > 1) {
                        append(" ${stepImages.size} images were rendered; showing the first one.")
                    }
                }
                messages.add(OpenAiMessage.user(note, encodePngBase64(first.second)))
            }

            if (identicalFailures >= CIRCUIT_BREAKER_THRESHOLD) {
                stoppedByCircuitBreaker = true
                val note = "Stopped after $CIRCUIT_BREAKER_THRESHOLD identical failed tool calls (${lastFailedSignature?.substringBefore(":")}). Check the tool arguments or your settings and try again."
                assistantTurns.add(note)
                onEvent(AgentEvent.AssistantText(note, isFinal = true))
                finalText = note
                break
            }
        }

        if (!stoppedByCircuitBreaker) {
            stoppedByStepLimit = true
            val note = if (steps >= effectiveMaxToolSteps) {
                "Stopped after reaching the max tool steps limit ($effectiveMaxToolSteps). Raise Max Steps in AI Settings to continue."
            } else {
                "Stopped."
            }
            if (assistantTurns.isEmpty()) {
                assistantTurns.add(note)
                onEvent(AgentEvent.AssistantText(note, isFinal = true))
            }
            if (finalText.isBlank()) finalText = assistantTurns.lastOrNull().orEmpty()
        }

        return AgentRunResult(
            finalText = finalText,
            assistantTurns = assistantTurns,
            toolCalls = allRecords.toList(),
            usage = usageTotal,
            steps = steps,
            stoppedByCircuitBreaker = stoppedByCircuitBreaker,
            stoppedByStepLimit = stoppedByStepLimit
        )
    }

    /**
     * Streams one completion. In Pro Mode a transient socket drop is retried up to
     * [retryDelaysMs].size times with the given backoff; the caller resets its buffers via [onRetry]
     * so the retried stream is not appended twice.
     */
    private suspend fun chatWithRetry(
        request: ChatRequest,
        onRetry: () -> Unit,
        onDelta: (textDelta: String, reasoningDelta: String) -> Unit
    ): ChatResponse {
        val maxRetries = if (settings.proMode) retryDelaysMs.size else 0
        var attempt = 0
        while (true) {
            try {
                return client.chatCompletionStream(request, onDelta)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= maxRetries || !isTransientNetworkError(e)) throw e
                val waitMs = retryDelaysMs[attempt]
                attempt++
                onRetry()
                delay(waitMs)
            }
        }
    }

    private fun buildModelFacingResult(toolName: String, result: McpToolResult): String {
        val text = result.text.trim()
        val hasImage = result.images.isNotEmpty()
        val body = when {
            text.isNotEmpty() -> text
            hasImage -> "{\"ok\":true,\"image\":true}"
            else -> "{\"ok\":true}"
        }
        val bounded = if (body.length > MAX_TOOL_RESULT_CHARS) {
            body.take(MAX_TOOL_RESULT_CHARS) + "…[truncated]"
        } else {
            body
        }
        return if (hasImage) {
            "$bounded\n[image attached separately]"
        } else {
            bounded
        }
    }

    companion object {
        const val CIRCUIT_BREAKER_THRESHOLD = 3
        const val MAX_TOOL_RESULT_CHARS = 4000
        const val PRO_MODE_MIN_TOOL_STEPS = 16
        val PRO_MODE_RETRY_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L)

        private val TRANSIENT_NETWORK_MARKERS = listOf(
            "software caused connection abort",
            "connection reset",
            "connection abort",
            "connection closed",
            "broken pipe",
            "timed out",
            "timeout",
            "unexpected end of stream",
            "socket closed",
            "stream closed"
        )
        private val EOF_PATTERN = Regex("\\beof\\b")

        /** True when a failure looks like a dropped socket rather than an HTTP/API error. */
        internal fun isTransientNetworkError(error: Throwable): Boolean {
            val message = generateSequence(error) { it.cause }
                .mapNotNull { it.message }
                .joinToString(" ")
                .lowercase()
            if (message.isBlank()) return false
            if (TRANSIENT_NETWORK_MARKERS.any { message.contains(it) }) return true
            return EOF_PATTERN.containsMatchIn(message)
        }

        const val REFERENCE_IMAGE_GUIDE: String = """Reference image workflow:
- A user-uploaded reference image is attached to this message. Study its silhouette, proportions, key shapes and dominant colors before drawing anything.
- Pick the smallest canvas that still reads well (16×16/32×32 for icons, 32×32/64×64 for characters, 64×64+ for scenes) and a compact 6–16 color hue-shifted palette sampled from the reference.
- Prefer `render_procedural_animation` for characters, props and layered scenes (ovals/capsules/curves, outline, shadow, layers); use `draw_grid` when you need exact hand-placed pixel control.
- After drawing, call `export_png` and compare the result against the reference: fix silhouette, palette and edge/proportion issues in one clean pass before finishing. Do not claim features you did not actually draw."""

        const val PRO_MODE_GUIDE: String = """Pro Mode workflow:
1. Plan before drawing: pick a hue-shifted palette, a readable silhouette, and a layer stack (background / body / details) up front.
2. Prefer `render_procedural_animation` for multi-frame animations, characters built from clean ellipses/capsules/curves, and layered scenes instead of hand-counting 32-char ASCII rows. Refine details afterwards with `draw_pixels` / `draw_grid` if needed.
3. After rendering, call `export_png` for each frame (or `export_sprite_sheet` / `export_gif`) and visually inspect every frame.
4. Patch weak edges, shadows, or proportions in one clean pass before finishing."""

        const val PIXEL_ART_CRAFT_GUIDE: String = """Pixel Art Craft & Quality Rules:
1. Grid & Margin Discipline:
   - Plan a compact legend (6–16 colors; `.` = transparent) before calling `draw_grid`.
   - Count carefully: EVERY row string MUST have exact length == canvas width, and row count == canvas height.
   - Leave a 1–2 px margin around sprites/icons so weapons, hats, and shadows never clip at edges.
2. Silhouette & Proportions:
   - Make the silhouette immediately readable even as a solid black shape.
   - Match detail density to canvas size: 16×16 = bold iconic/chibi shapes, 32×32 = clear head/torso/limbs/gear, 64×64+ = layered composition.
   - Avoid awkward symmetry breaks unless deliberately posed; keep limbs/feet grounded on a clear baseline.
3. Palette & Hue-Shifting:
   - Use a cohesive limited palette (2–4 shades per material: deep shadow, base, highlight, optional rim/spec).
   - Hue-shift shadows cooler/darker (toward blue/purple) and highlights warmer/brighter (toward yellow/cream). Avoid flat gray/pure-black shading.
4. Lighting, Volume & Clustering:
   - Pick ONE consistent light direction (default: top-left) across the entire sprite.
   - Shade in intentional pixel clusters describing 3D planes. NO pillow shading (dark ring all around edges, bright dot in center).
   - Eliminate orphan/noise pixels and banding (parallel stair-step shading stripes that hug outlines). Use dithering sparingly only on gradients/backgrounds.
5. Lines & Outlines:
   - Keep outlines 1 px crisp (fix double-thick L-corners/jaggies on curves and diagonals).
   - Prefer selective outlining (sel-out: darker tinted shade of the adjacent material) over harsh `#000000` everywhere.
   - Ensure strong figure-ground and material contrast so armor, skin, cloth, and glowing accents pop clearly.
6. Animation (when requested):
   - Preserve volume and anchor points across frames; use subtle 1–2 px idle bobbing, squash-and-stretch, or secondary follow-through (cape, flame, hair).
7. Self-Critique Before Finishing:
   - After calling `export_png`, check the rendered image for clipped edges, wrong proportions, muddy contrast, stray pixels, missing prompt features, and outline jaggies. Patch weak areas in one clean `batch_calls` / `draw_grid` pass."""

        fun encodePngBase64(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)

        /**
         * Builds a compact, token-cheap description of the live canvas by calling the
         * `get_sprite_info` MCP tool through the in-process protocol.
         */
        fun buildCanvasContextSummary(protocol: McpProtocol): String {
            val reply = protocol.handleJsonRpc(
                McpOpenAiSchemaConverter.buildToolCallRpc(0L, "get_sprite_info", "{}")
            )
            val text = McpOpenAiSchemaConverter.extractToolResult(reply).text
            if (text.isBlank()) return ""
            val info = runCatching { JSONObject(text) }.getOrNull() ?: return ""
            val width = info.optInt("width", 0)
            val height = info.optInt("height", 0)
            val colorMode = info.optString("colorMode", "rgba")
            val activeFrame = info.optInt("activeFrame", 0)
            val frameCount = info.optInt("frameCount", 1)
            val activeLayer = info.optInt("activeLayer", 0)
            val layerCount = info.optInt("layerCount", 1)
            val layers = info.optJSONArray("layers")
            val layerNames = ArrayList<String>()
            if (layers != null) {
                for (i in 0 until minOf(layers.length(), 8)) {
                    val l = layers.optJSONObject(i) ?: continue
                    layerNames.add("${l.optString("name", "Layer ${i + 1}")}${if (l.optBoolean("visible", true)) "" else "(hidden)"}")
                }
            }
            val palette = info.optJSONArray("palette")
            val paletteColors = ArrayList<String>()
            if (palette != null) {
                for (i in 0 until minOf(palette.length(), 12)) {
                    paletteColors.add(palette.optString(i, ""))
                }
            }
            return buildString {
                append("Canvas: ${width}×${height} px, colorMode=$colorMode, ")
                append("active frame ${activeFrame + 1}/$frameCount, active layer ${activeLayer + 1}/$layerCount")
                if (layerNames.isNotEmpty()) append(", layers=[${layerNames.joinToString(", ")}]")
                if (palette != null) {
                    append(", palette ${palette.length()} colors")
                    if (paletteColors.isNotEmpty()) append(" [${paletteColors.joinToString(", ")}]")
                }
            }
        }
    }
}
