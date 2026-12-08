# Bitnib

Clean-room, phone-first Android-native pixel art studio built with **Kotlin + Jetpack Compose**, a **C++20 NDK core engine**, **OpenGL ES 2.0**, `.aseprite` binary compatibility, **Animated GIF89a** export, and an on-device **Termux MCP Bridge**.

## Screenshots & Demo

**Video Demo:** [Watch Bitnib v0.3.0 Demo (MP4)](docs/media/bitnib-demo.mp4)

| Studio Canvas & Floating Preview | Color Picker & Hue-Shifted Ramps |
| :---: | :---: |
| <img src="docs/media/01-studio-canvas.png" width="260" alt="Studio Canvas" /> | <img src="docs/media/02-color-palette.png" width="260" alt="Color & Palette" /> |

| Timeline, Tags & Blend Modes | On-Device Termux MCP Bridge |
| :---: | :---: |
| <img src="docs/media/03-timeline-layers.png" width="260" alt="Timeline & Layers" /> | <img src="docs/media/04-termux-mcp.png" width="260" alt="Termux MCP Bridge" /> |

## Features

- **C++20 NDK Core Engine (`app/src/main/cpp/engine/`)**
  - `document.h/.cpp` — `RGBA` & `INDEXED` color modes, layers, groups, linked cels, frames, tags, Endesga-32 starter palette, and lossless `RawChunk` passthrough.
  - `compositor.h/.cpp` — Layer blending (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `ADDITION`), per-layer opacity, previous-frame Ghost Guide (`onionMode = 1`), and prev+next Onion Skinning (`onionMode = 2`).
  - `tools.h/.cpp` — Transactional `UndoManager` (64 states), Pixel-Perfect stroke filter, Symmetry (H/V), Tiled mode, Pencil, Eraser, Scanline Flood Fill, Bresenham Line, Rect, Ellipse, Shading Ink, Ordered Bayer Dithering, 1px Outline, Marquee / **Magic Wand** / **Lasso** masked selections (Move/Flip/Copy/Paste/Delete), Custom Brush Stamp, selection-scoped RotSprite (3× EPX rotate), Layer Reorder (`Up`/`Down`), Duplicate Layer, Merge Down, Canvas Resize, and **2× EPX Upscale**.
  - `aseprite_io.h/.cpp` — Clean-room `.ase`/`.aseprite` binary reader/writer (`zlib` compressed cels, layers, palettes, tags, and unknown-chunk passthrough).
- **Phone-First Smart Cursor, Pinned Frame Strip & OpenGL ES 2.0 Canvas (`app/src/main/java/com/bitnib/studio/canvas/`)**
  - **Pinned Top Frame Strip & Ghost Guide**: Toggleable top strip (`Frames` pill) for rapid animation workflow with instant frame switching (`F1..Fn`), `+`, `Dup`, Play/Pause, and `Ghost:Off` / `Ghost:Prev` / `Ghost:Both` ghost-frame guides.
  - **Contoured Wand & Lasso Outlines**: True pixel-boundary OpenGL contour outlines for Magic Wand and Lasso selections, plus a theme-adaptive checkerboard and pixel grid.
  - **Reference Image Trace Mode**: Overlay a reference photo across the pixel canvas with adjustable trace opacity (`Reference Image (Trace)` in the `⋮` menu).
  - **Two-Hand Smart Cursor Mode**: Hold `DRAW` or `ERASE` with one thumb and drag anywhere on the canvas with your other hand to paint smoothly pixel-by-pixel—or tap the 1px D-pad on the counter side for single-pixel nudges.
  - **Left/Right Handedness Swap**: Tap `⇄` above the action pad (or `Draw:L` / `Draw:R` in the modifier strip) to place the active tool button on your preferred side; the 1px arrow D-pad automatically stays on the counter side.
  - **Multi-Touch Gestures**: 2-finger pinch/zoom & pan, 2-finger tap to Undo, 3-finger tap to Redo, plus toggleable Direct Touch mode.
- **12 App Themes, Color Picker, Floating Preview & Autosave (`app/src/main/java/com/bitnib/studio/ui/`)**
  - **12 App Themes** (light, dark, and retro palettes via `⋮` → `App Theme (12)`): `Obsidian`, `Paper Light`, `Warm Parchment`, `Matcha Light`, `Retro Slate`, `GameBoy DMG`, `PICO-8 Night`, `Nord Frost`, `Tokyo Night`, `Gruvbox Warm`, `Sakura Dusk`, and `Cyber Amber`.
  - Tap the active swatch for HSV + Alpha sliders, a **1-tap Hue-Shifted 5-Step Shading Ramp** generator, and built-in palette presets (`Endesga-32`, `PICO-8`, `Sweetie-16`, `GameBoy-4`).
  - Toggleable **Floating Live Preview** card (`1x`/`2x`/`3x`), **Timeline & Layers** sheet (layer reorder `Up ↑`/`Down ↓`/`Dup`/`Merge ↓`, opacity slider, blend mode chips, frame duration stepper, animation tags), Canvas Resize / 2× EPX dialog, and **Project Gallery & Autosave** (`filesDir/autosave.aseprite`).
- **Exports (`app/src/main/java/com/bitnib/studio/storage/`)**
  - `.aseprite`, PNG, WebP, **Animated GIF89a** (`GifEncoder`), and Sprite Sheet PNG + Aseprite-compatible JSON metadata.

## On-Device Termux MCP Bridge (`26 Tools`)

Bitnib runs a **Streamable HTTP MCP (`2025-03-26`)** server bound strictly to `127.0.0.1` (default port `38421`, optional Bearer token) inside an Android `dataSync` Foreground Service—so **Termux does not need root, ADB, or custom bridge binaries**.

### Available MCP Tools
- **Inspection & Canvas:** `get_sprite_info`, `get_cel_grid` (ASCII grid + color legend), `new_sprite`, `render_preview` (base64 PNG)
- **Fast Grid / Image Drawing:** `draw_grid` (1-call ASCII rows + palette map), `draw_image` (base64 PNG blit)
- **Drawing & Selection:** `draw_pixels`, `draw_line`, `draw_rect`, `flood_fill`, `apply_outline`, `set_selection`, `flip_selection`
- **Layers & Animation:** `add_layer`, `set_layer_visibility`, `set_layer_blend_mode`, `add_frame`, `set_frame_duration`, `add_tag`, `link_cel`, `set_active_cel`, `set_palette`
- **Export & History:** `export_gif` (animated GIF89a), `export_sprite_sheet`, `undo`, `redo`

### Termux Requirements & Setup
1. Install Termux and packages for your AI agent:
   - **Node.js agents** (Claude Code, Gemini CLI, Codex CLI):
     ```bash
     pkg update && pkg upgrade -y
     pkg install -y nodejs-lts curl jq
     ```
   - **Python MCP scripts / custom agents:**
     ```bash
     pkg install -y python curl jq
     pip install mcp httpx
     ```
   - *(Optional)* For stdio-only MCP clients: `npm install -g mcp-proxy` (or `pip install mcp-proxy`).
   - *(Optional)* For shared folder sync (`~/storage/documents`): `termux-setup-storage`.
2. In **Bitnib**, tap **MCP → Start**, then tap **Copy Termux MCP Config** or **Copy AI Agent Prompt (Server + Termux Setup)** and paste straight into your Termux AI agent.

## Build & Test

Requires Android SDK (API 34), NDK `26.1.10909125`, CMake `3.22.1`, and JDK 17.

```bash
./gradlew testDebugUnitTest assembleDebug
```
