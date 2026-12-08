# PixelForge

Clean-room, phone-first Android-native pixel art studio built with **Kotlin + Jetpack Compose**, a **C++20 NDK core engine**, **OpenGL ES 2.0**, `.aseprite` binary compatibility, and an on-device **Termux MCP Bridge**.

## Architecture

- **C++20 NDK Engine (`app/src/main/cpp/engine/`)**
  - `document.h/.cpp` — `RGBA` & `INDEXED` color modes, layers, groups, linked cels, frames, tags, Endesga-32 starter palette, and lossless `RawChunk` passthrough.
  - `compositor.h/.cpp` — Layer blending (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `ADDITION`) and tinted Onion Skinning.
  - `tools.h/.cpp` — Transactional `UndoManager` (64 states), Pixel-Perfect stroke filter, Symmetry (H/V), Tiled mode, Pencil, Eraser, Scanline Flood Fill, Bresenham Line, Rect, Ellipse, Shading Ink, Ordered Bayer Dithering, 1px Outline, and RotSprite (3× EPX rotate).
  - `aseprite_io.h/.cpp` — Clean-room `.ase`/`.aseprite` binary reader/writer (`zlib` compressed cels, layers, palettes, tags, and unknown-chunk passthrough).
  - `jni_bridge.cpp` — `std::mutex`-guarded JNI bridge with atomic revision tracking.
- **OpenGL ES 2.0 Canvas (`app/src/main/java/com/pixelforge/studio/canvas/`)**
  - `GL_NEAREST` pixel rendering, procedural checkerboard shader, zoom-gated pixel grid, symmetry axes, pinch/pan, 2-finger Undo, 3-finger Redo, and toggleable **Virtual Cursor** (1px D-pad + thumb `DRAW`/`ERASE`/`PICK` pad) vs. **Direct Touch**.
- **On-Device Termux MCP Bridge (`app/src/main/java/com/pixelforge/studio/mcp/`)**
  - Streamable HTTP MCP (`2025-03-26`) server bound strictly to `127.0.0.1` (default port `38421`, optional Bearer token) running inside an Android `dataSync` Foreground Service.
  - Exposes `get_sprite_info`, `new_sprite`, `draw_pixels`, `draw_line`, `draw_rect`, `flood_fill`, `apply_outline`, `add_layer`, `set_layer_visibility`, `add_frame`, `set_active_cel`, `set_palette`, `render_preview` (base64 PNG), `export_sprite_sheet`, `undo`, and `redo`.

## Termux MCP Setup

1. Open **PixelForge** on your Android device and tap the **MCP** pill → **Start**.
2. Tap **Copy Termux MCP Config** and add it to your Termux AI agent's MCP config:

```json
{
  "mcpServers": {
    "pixelforge": {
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
