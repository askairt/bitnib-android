# Bitnib

Clean-room, phone-first Android-native pixel art studio built with **Kotlin + Jetpack Compose**, a **C++20 NDK core engine**, **OpenGL ES 2.0**, `.aseprite` binary compatibility, **Animated GIF89a** export, and an on-device **Termux MCP Bridge**.

## Architecture

- **C++20 NDK Engine (`app/src/main/cpp/engine/`)**
  - `document.h/.cpp` — `RGBA` & `INDEXED` color modes, layers, groups, linked cels, frames, tags, Endesga-32 starter palette, and lossless `RawChunk` passthrough.
  - `compositor.h/.cpp` — Layer blending (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `ADDITION`) and tinted Onion Skinning.
  - `tools.h/.cpp` — Transactional `UndoManager` (64 states), Pixel-Perfect stroke filter, Symmetry (H/V), Tiled mode, Pencil, Eraser, Scanline Flood Fill, Bresenham Line, Rect, Ellipse, Shading Ink, Ordered Bayer Dithering, 1px Outline, and RotSprite (3× EPX rotate).
  - `aseprite_io.h/.cpp` — Clean-room `.ase`/`.aseprite` binary reader/writer (`zlib` compressed cels, layers, palettes, tags, and unknown-chunk passthrough).
  - `jni_bridge.cpp` — `std::mutex`-guarded JNI bridge with atomic revision tracking.
- **OpenGL ES 2.0 Canvas (`app/src/main/java/com/bitnib/studio/canvas/`)**
  - `GL_NEAREST` pixel rendering, procedural checkerboard shader, zoom-gated pixel grid, symmetry axes, pinch/pan, 2-finger Undo, 3-finger Redo, and toggleable **Virtual Cursor** (1px D-pad + thumb `DRAW`/`ERASE`/`PICK` pad) vs. **Direct Touch**.
- **Exports (`app/src/main/java/com/bitnib/studio/storage/`)**
  - `.aseprite`, PNG, WebP, **Animated GIF89a** (`GifEncoder`), and Sprite Sheet PNG + Aseprite-compatible JSON metadata.
- **On-Device Termux MCP Bridge (`app/src/main/java/com/bitnib/studio/mcp/`)**
  - Streamable HTTP MCP (`2025-03-26`) server bound strictly to `127.0.0.1` (default port `38421`, optional Bearer token) running inside an Android `dataSync` Foreground Service.
  - Tools: `get_sprite_info`, `new_sprite`, `draw_pixels`, `draw_line`, `draw_rect`, `flood_fill`, `apply_outline`, `add_layer`, `set_layer_visibility`, `add_frame`, `set_active_cel`, `set_palette`, `render_preview` (base64 PNG), `export_gif` (base64 animated GIF89a), `export_sprite_sheet`, `undo`, and `redo`.

## Termux Requirements & Setup

Bitnib exposes a standard **Streamable HTTP MCP** endpoint (`http://127.0.0.1:38421/mcp`), so **Termux does not need root, ADB, or extra bridge binaries**.

1. Install Termux (`pkg update && pkg upgrade -y`) and an HTTP/MCP-capable AI agent:
   - **Node.js agents** (e.g., Claude Code / Gemini CLI / Codex CLI):
     ```bash
     pkg install -y nodejs-lts curl jq
     ```
   - **Python MCP scripts / custom agents**:
     ```bash
     pkg install -y python curl jq
     pip install mcp httpx
     ```
   - *(Optional)* Grant Termux shared storage access (`termux-setup-storage`) if you use Bitnib's **Set Shared Sync Folder** (`~/storage/documents/...`).
   - *(Optional)* If your client only supports **stdio** MCP instead of Streamable HTTP, install `mcp-proxy` (`npm i -g mcp-proxy` or `pip install mcp-proxy`).
2. In **Bitnib**, tap the **MCP** pill → **Start** → **Copy Termux MCP Config**:

```json
{
  "mcpServers": {
    "bitnib": {
      "type": "http",
      "url": "http://127.0.0.1:38421/mcp"
    }
  }
}
```

## Build & Test

Requires Android SDK (API 34), NDK `26.1.10909125`, CMake `3.22.1`, and JDK 17.

```bash
./gradlew testDebugUnitTest assembleDebug
```
