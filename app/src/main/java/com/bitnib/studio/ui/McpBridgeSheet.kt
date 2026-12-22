package com.bitnib.studio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.mcp.McpBridgeService
import com.bitnib.studio.mcp.McpBridgeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpBridgeSheet(
    vm: StudioViewModel,
    onRequestStartBridge: (port: Int, token: String) -> Unit,
    onStopBridge: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val state = vm.mcpState
    var portText by remember(state.port) { mutableStateOf(state.port.toString()) }
    var tokenText by remember(state.bearerToken) { mutableStateOf(state.bearerToken) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Shortcut: built-in AI chat drives the same 57 MCP tools in-process, no Termux needed.
            OutlinedButton(
                onClick = { onOpenAiChat() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Open In-App AI Chat",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = StudioColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "No Termux needed",
                    fontSize = 10.sp,
                    color = StudioColors.TextMuted
                )
            }
            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (state.running) StudioColors.StatusOk else StudioColors.TextMuted)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.running) "Termux MCP Bridge Running" else "Termux MCP Bridge Stopped",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
                Button(
                    onClick = {
                        if (state.running) {
                            onStopBridge()
                        } else {
                            val port = portText.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: McpBridgeState.DEFAULT_PORT
                            onRequestStartBridge(port, tokenText.trim())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.running) StudioColors.StatusErr else StudioColors.AccentMcp
                    )
                ) {
                    Text(if (state.running) "Stop" else "Start", fontWeight = FontWeight.Bold)
                }
            }

            state.error?.let { err ->
                Spacer(Modifier.height(6.dp))
                Text("Error: $err", color = StudioColors.StatusErr, fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Port (127.0.0.1)") },
                    singleLine = true,
                    enabled = !state.running,
                    modifier = Modifier.weight(0.4f)
                )
                OutlinedTextField(
                    value = tokenText,
                    onValueChange = { tokenText = it },
                    label = { Text("Bearer Token (optional)") },
                    singleLine = true,
                    enabled = !state.running,
                    modifier = Modifier.weight(0.6f)
                )
            }

            Spacer(Modifier.height(10.dp))
            val portNum = portText.toIntOrNull() ?: McpBridgeState.DEFAULT_PORT
            val trimmedToken = tokenText.trim()
            val mcpConfigSnippet = remember(portNum, trimmedToken) {
                buildTermuxMcpConfig(portNum, trimmedToken)
            }
            val agentPromptSnippet = remember(portNum, trimmedToken) {
                buildTermuxAgentPrompt(portNum, trimmedToken)
            }

            OutlinedButton(
                onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Bitnib MCP Config", mcpConfigSnippet))
                    vm.showStatus("Copied Termux MCP config to clipboard")
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Copy Termux MCP Config (http://127.0.0.1:$portNum/mcp)", fontSize = 12.sp)
            }

            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Bitnib AI Agent Prompt", agentPromptSnippet))
                    vm.showStatus("Copied AI Agent setup prompt")
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.Terminal,
                    contentDescription = null,
                    tint = StudioColors.AccentMcp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Copy AI Agent Prompt (Server + Termux Setup)",
                    color = StudioColors.AccentMcp,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Live Tool Log (${vm.mcpLogs.size})", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                IconButton(onClick = { McpBridgeService.protocol.clearLogs() }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear log", modifier = Modifier.size(18.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.Bg)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                if (vm.mcpLogs.isEmpty()) {
                    Text(
                        "Waiting for Termux AI agent calls...\nEndpoint: POST http://127.0.0.1:$portNum/mcp",
                        color = StudioColors.TextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(vm.mcpLogs) { entry ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "[${entry.timestamp}] ",
                                    color = StudioColors.TextMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "${entry.tool}: ",
                                    color = if (entry.ok) StudioColors.AccentMcp else StudioColors.StatusErr,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    entry.summary,
                                    color = StudioColors.TextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
            // Gesture-bar clearance so the primary controls are never blocked.
            Spacer(Modifier.height(72.dp))
        }
    }
}

private fun buildTermuxMcpConfig(port: Int, token: String): String {
    val headersBlock = if (token.isNotBlank()) {
        ",\n      \"headers\": {\n        \"Authorization\": \"Bearer $token\"\n      }"
    } else {
        ""
    }
    return """
{
  "mcpServers": {
    "bitnib": {
      "type": "http",
      "url": "http://127.0.0.1:$port/mcp"$headersBlock
    }
  }
}
    """.trimIndent()
}

private fun buildTermuxAgentPrompt(port: Int, token: String): String {
    val authLine = if (token.isNotBlank()) {
        "- Authorization header: `Authorization: Bearer $token`"
    } else {
        "- Auth: None (localhost 127.0.0.1 only)"
    }
    val curlAuth = if (token.isNotBlank()) {
        "-H \"Authorization: Bearer $token\" "
    } else {
        ""
    }
    val toolCount = McpBridgeService.protocol.toolCount
    val config = buildTermuxMcpConfig(port, token)
    return """
You are connected to **Bitnib**, an on-device Android pixel art studio running a live Streamable HTTP MCP server on localhost.

## 1. Bitnib MCP Server
- Endpoint: `http://127.0.0.1:$port/mcp` (Streamable HTTP, MCP `2025-03-26`)
- Health check (includes version, `toolCount`, and `toolsHash`):
  `curl -s ${curlAuth}http://127.0.0.1:$port/health`
- Live tool schemas JSON:
  `curl -s ${curlAuth}http://127.0.0.1:$port/tools | jq '.tools[].name'`
$authLine

MCP config JSON:
```json
$config
```

## 2. Termux Requirements
- Base / Node.js agents (Claude Code, Gemini CLI, Codex CLI):
  `pkg update && pkg upgrade -y && pkg install -y nodejs-lts curl jq`
- Python scripts / custom agents:
  `pkg install -y python curl jq && pip install mcp httpx`
- If your MCP client only supports stdio instead of Streamable HTTP:
  `npm install -g mcp-proxy` (or `pip install mcp-proxy`)
- Optional shared folder access (`~/storage/documents`):
  `termux-setup-storage`

## 3. Available Bitnib MCP Tools ($toolCount Tools)
> **Live discovery:** Always call `tools/list` on `/mcp` (or `GET /tools`) to see all current parameters and newly added tools after Bitnib updates.
- Inspection & canvas: `get_sprite_info`, `get_cel_grid`, `new_sprite`, `resize_canvas` (with 9-point `anchorX`/`anchorY`), `crop_to_selection`, `trim_canvas`, `upscale_2x_epx`, `convert_color_mode`, `render_preview` (base64 PNG)
- Fast grid / image drawing: `draw_grid` (ASCII rows + palette map), `draw_image` (base64 PNG blit), `draw_text` (5x7 bitmap pixel font)
- Drawing & selection: `draw_pixels`, `draw_line`, `draw_rect`, `flood_fill`, `dither_gradient`, `adjust_hsb`, `apply_outline`, `replace_color`, `set_selection`, `magic_wand_select`, `lasso_select`, `flip_selection`
- Layers, groups & cels: `add_layer`, `add_group_layer`, `set_layer_parent`, `set_layer_collapsed`, `delete_layer`, `rename_layer`, `set_layer_locked`, `move_layer`, `duplicate_layer`, `merge_layer_down`, `set_layer_visibility`, `set_layer_blend_mode`, `set_active_cel`, `link_cel`, `unlink_cel`, `copy_cel`, `clear_cel`
- Palette & animation: `set_palette`, `update_palette_entry`, `extract_palette_from_sprite`, `add_frame`, `move_frame`, `delete_frame`, `set_frame_duration`, `add_tag`
- Export & history: `export_png` (`scale`), `export_gif` (animated GIF89a with `scale`), `export_sprite_sheet` (`columns`, `scale`), `export_tileset` (Tiled `.tmj` + PNG), `batch_calls` (transactional multi-step batch), `undo`, `redo`
- MCP Resources & Prompts: `resources/list` (`bitnib://sprite/info`, `bitnib://sprite/palette`, `bitnib://sprite/preview.png`, `bitnib://server/tools`), `prompts/list` (`walk_cycle`, `idle_bounce`, `seamless_tile`, `pixel_icon`)

## 4. Workflow
1. Call `tools/list` (or `GET /tools`) at session start so you always have the latest Bitnib tool definitions, then read `bitnib://sprite/info` or call `get_sprite_info`.
2. Prefer `batch_calls` + `draw_grid` when building multi-frame animations or layered scenes (1 HTTP round-trip, 1 Undo step).
3. Call `export_png`, `render_preview`, or `export_gif` to visually verify your work.
    """.trimIndent()
}
