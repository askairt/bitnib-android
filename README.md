<p align="center">
  <img src="docs/media/bitnib-icon.svg" width="96" alt="Bitnib App Icon" />
</p>

# Bitnib

Clean-room, phone-first Android-native pixel art studio built with **Kotlin + Jetpack Compose**, a **C++20 NDK core engine**, **OpenGL ES 2.0**, `.aseprite` binary compatibility, **Animated GIF89a** export, and an on-device **Termux MCP Bridge**.

## Screenshots & Demo

| 24 FPS Motion Graphics (`288×512` · 120f) | 60 FPS High-Refresh (`288×512` · 300f) |
| :---: | :---: |
| <img src="docs/media/bitnib-mcp-promo.gif" width="220" alt="Bitnib MCP 24FPS Motion Graphics Demo" /> | <img src="docs/media/bitnib-mcp-promo-60fps.gif" width="220" alt="Bitnib MCP 60FPS High-Refresh Motion Graphics Demo" /> |
| <sub>`42ms` per frame (5.0s RGBA loop) · exported via <code>export_gif</code></sub> | <sub>`17ms` per frame (60 FPS in-app / `.aseprite`; browser-max 50 FPS `20ms` GIF89a floor)</sub> |

### Bitnib v0.9.1 Showcase Trailer

https://github.com/user-attachments/assets/f55a73ab-05fa-43fd-8323-071d930dc681

**Direct MP4 Links:** [Bitnib v0.9.1 Comedy Trailer (MP4)](docs/media/bitnib-trailer.mp4) · [Bitnib v0.5.0 Demo (MP4)](docs/media/bitnib-demo.mp4)

| Studio Canvas & Floating Preview | Color Picker & Hue-Shifted Ramps |
| :---: | :---: |
| <img src="docs/media/01-studio-canvas.png" width="260" alt="Studio Canvas" /> | <img src="docs/media/02-color-palette.png" width="260" alt="Color & Palette" /> |

| Timeline, Tags & Blend Modes | On-Device Termux MCP Bridge |
| :---: | :---: |
| <img src="docs/media/03-timeline-layers.png" width="260" alt="Timeline & Layers" /> | <img src="docs/media/04-termux-mcp.png" width="260" alt="Termux MCP Bridge" /> |

### Hybrid Landscape Workspace & Edge-to-Edge UI (`v0.12.0`)

| Landscape Workspace — Floating `TOOLS` Folder + `View ▾ | Grid ▾ | Symmetry ▾` Pills | Floating `TOOLS` Folder + `View ▾` Popover |
| :---: | :---: |
| <img src="docs/media/05-landscape-workspace.png" width="320" alt="Landscape Workspace" /> | <img src="docs/media/06-landscape-tools-view-popover.png" width="320" alt="TOOLS Folder & View Popover" /> |

| Workspace-Width Bottom `Timeline` Dock | Resizable Right Sidebar — `AI` Tab | Portrait Cutout-Aware Workspace |
| :---: | :---: | :---: |
| <img src="docs/media/07-landscape-timeline.png" width="280" alt="Bottom Timeline Dock" /> | <img src="docs/media/08-landscape-ai-tab.png" width="280" alt="AI Tab in Resizable Sidebar" /> | <img src="docs/media/09-portrait-workspace.png" width="150" alt="Portrait Workspace" /> |

## Features

- **Edge-to-Edge Hybrid Workspace & Cutout-Aware Chrome (`v0.12.0`)**
  - **Full-Bleed `44dp` Top Bar**: background extends up behind the camera punch-hole/notch (`CutoutLayout.kt`); portrait splits its controls around the centered camera rect, landscape keeps controls clear of side cutouts while the canvas spans edge-to-edge — `Bitnib` + Undo/Redo on the left, centered `32×32 (16, 16)` telemetry badge, and `Frames ▾`, sidebar/preview toggles, `● MCP` pill + `⋮` on the right.
  - **Floating Collapsible `TOOLS` Folder (landscape)**: a compact folder card pinned to the canvas' top-left expands the full 3-column tool grid out to the right (tap again to hide) and keeps `Draw` always listed — `Erase`/`Pick` stay deduplicated on the Smart Cursor pad. Canvas keeps the full width.
  - **`View ▾ | Grid ▾ | Symmetry ▾` Pill Bar**: low-profile floating pill bar centered at the top of the canvas workspace with three popovers — `View` (`PP`, `Tile`, `3×3`, `Ghost/Onion`, `Draw:L/R`), `Grid` (`Grid`, `TGrid`), `Symmetry` (`SymH`, `SymV`) — in neutral fills so the coral accent stays reserved for active tool/frame/selection.
  - **Resizable 4-Tab Right Sidebar (`DockedSidePanel` / `DockedSidePanel.kt`)**: `Palette | Layers | Preview | AI` tabs beside the live canvas on `≥ 600dp` wide screens — drag the left-edge grip pill to resize (double-tap resets, width persisted in `bitnib_prefs`). `Palette` opens the full **Color & Palette Studio inline** (`ColorStudioContent`) with a sticky brush-size (`1px–5px`) + `L1 · F1/1` footer; `Layers` hosts the full Timeline & Layers detail (cel matrix, groups, tags); `AI` hosts Bitnib AI chat + inline AI Settings.
  - **Blender-Style Bottom `Timeline` Dock**: hidden by default, toggled via `Frames ▾` in the top bar; spans only the workspace width so the sidebar stays full height. Opens as a compact strip (`140dp` landscape / `170dp` portrait) with frame chips + active-layer controls; drag the top grip pill past `208dp` to expand the full cel matrix (double-tap resets, height persisted), `⌄` collapses.
  - **Portrait Overlay Panels**: AI Chat, AI Settings and the Color Studio open as right-hand non-blocking overlays (no dark scrim) so the canvas stays visible.
  - **Persisted Workspace Layout**: sidebar width, `TOOLS` folder state and timeline dock height are saved in `bitnib_prefs` and restored on launch.

- **C++20 NDK Core Engine (`app/src/main/cpp/engine/`)**
  - `document.h/.cpp` — `RGBA` & `INDEXED` color modes, layers, groups, linked cels, frames, tags, Endesga-32 starter palette, and lossless `RawChunk` passthrough.
  - `compositor.h/.cpp` — Layer blending (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `ADDITION`), per-layer opacity, previous-frame Ghost Guide (`onionMode = 1`), and prev+next Onion Skinning (`onionMode = 2`).
  - `tools.h/.cpp` — Transactional `UndoManager` (64 states, 128 MB budget & atomic multi-step transactions), non-destructive `FloatingSelection` (drag, RotSprite rotate, flip, and `+ Layer` promotion), Pixel-Perfect stroke filter, Symmetry (H/V), Tiled mode, Pencil, Eraser, Scanline Flood Fill, Bresenham Line, Rect, Ellipse, Shading Ink, Ordered Bayer Dithering, **Dither Gradient Fill**, **5×7 Bitmap Pixel Text**, **Hue / Sat / Bright Adjustment**, 1px Outline, Marquee / **Magic Wand** / **Lasso** masked selections, **Crop to Selection**, **Trim Transparent Borders**, Custom Brush Stamp, Layer Groups (`Nest`/`Ungroup`, inherited lock/visibility), Frame Reorder (`moveFrameCmd` + linked-cel normalization), Unlinked `Copy Cel` / `Paste Cel`, 9-Point Anchor Canvas Resize, **2× EPX Upscale**, and **Sprite Palette Extraction**.
  - `aseprite_io.h/.cpp` — Clean-room `.ase`/`.aseprite` binary reader/writer (`zlib` compressed cels, layers, palettes, tags, and unknown-chunk passthrough).
- **Phone-First Smart Cursor, Pinned Frame Strip & OpenGL ES 2.0 Canvas (`app/src/main/java/com/bitnib/studio/canvas/`)**
  - **`Frames ▾` Timeline Dock & Ghost Guide**: Toggle the workspace-width bottom Timeline strip from `Frames ▾` in the top bar for instant frame switching (`F1..Fn`), `+`, `Dup`, Play/Pause, and `Ghost:Off` / `Ghost:Prev` / `Ghost:Both` ghost-frame guides; drag taller for the full cel matrix.
  - **Seamless `3×3` Preview & Major Tile Grid**: Toggleable `3×3` wrap-around neighbor rendering and `8×8` / `16×16` / `32×32` `TGrid` dividers for seamless tile authoring.
  - **Contoured Wand & Lasso Outlines**: True pixel-boundary OpenGL contour outlines for Magic Wand and Lasso selections, plus a theme-adaptive checkerboard and pixel grid.
  - **Reference Image Trace Mode**: Overlay a reference photo across the pixel canvas with adjustable trace opacity (`Reference Image (Trace)` in the `⋮` menu).
  - **Two-Hand Smart Cursor Mode**: Hold `DRAW` or `ERASE` with one thumb and drag anywhere on the canvas with your other hand to paint smoothly pixel-by-pixel—or tap the 1px D-pad on the counter side for single-pixel nudges.
  - **Left/Right Handedness Swap**: Tap `⇄` above the action pad (or `Draw:L` / `Draw:R` in the modifier strip) to place the active tool button on your preferred side; the 1px arrow D-pad automatically stays on the counter side.
  - **Stylus Hover & Direct Draw + Hardware Keyboard Shortcuts**: S-Pen / USI stylus hover displays a live pixel crosshair preview and draws pixel-accurately (with eraser-tip & barrel-button eraser support) even while Smart Cursor is enabled for fingers. Bluetooth/USB keyboards support `B`/`E`/`I`/`G`/`L`/`U`/`O`/`M`/`W`/`Q`/`S` tools, `[`/`]` brush size, `Ctrl+Z` / `Ctrl+Y` / `Ctrl+Shift+Z` undo/redo, `Space` play/pause, `,`/`.` frame step, `X` Smart Cursor toggle, `H`/`V` symmetry, `T` `3×3` preview, and `Esc` clear selection.
  - **Multi-Touch Gestures**: 2-finger pinch/zoom & pan, 2-finger tap to Undo, 3-finger tap to Redo, plus toggleable Direct Touch mode.
- **12 App Themes, Compact Menu, Custom Brush Library & Tilemap Slicer (`app/src/main/java/com/bitnib/studio/ui/`)**
  - **Categorized Compact Menu (`StudioMenuSheet`)**: Organized `FILE & PROJECT`, `EXPORT (1×–8×)`, `CANVAS & EFFECTS`, and `APP & HELP` bottom sheet.
  - **Landscape & Tablet Docked Workspace (`DockedSidePanel`)**: Adaptive wide-screen (`≥ 600dp`) resizable sidebar with `Palette`, `Layers`, `Preview` and `AI` tabs docked beside the OpenGL canvas (toggleable from the top bar) — inline Color & Palette Studio, inline AI chat/settings, `L1 · F1/1` frame/layer badge and persisted width, while reclaiming the bottom palette bar height.
  - **Sprite Sheet Importer, PNG-to-Layer & Palette Quantizer (`ImageImporter`)**: Import any PNG onto a new layer (`Fit Canvas` or `Keep 1:1`) or slice an entire PNG sprite sheet (`frameW × frameH`) into animation frames—with `Original`, `Nearest`, or `Bayer 4×4` palette quantization.
  - **Persistent Custom Brush Library (`BrushLibrarySheet`)** & **Tileset Slicer (`TilesetSheet`)**: Save persistent custom stamp brushes, slice canvases into deduplicated `8×8` / `16×16` / `32×32` tiles (tap any tile to equip as `Stamp`), and run **Pixel Text**, **Dither Gradient Fill**, and **Adjust Hue / Sat / Bright** dialogs.
  - **Non-Destructive Floating Selection & Smart Cursor Reuse**: Drag inside any Marquee/Wand/Lasso cutout, use **Flip H/V** or **RotSprite `Rot45°`** without overwriting underlying artwork, promote to **`+ Layer`** or merge with **`Done`**, and toggle **`CURSOR` / `MOVE SEL`** to reuse the Smart Cursor D-pad (plus **`Crop`** to selection).
  - **12 App Themes, In-App UI Scale & User Manual**: 12 light/dark/retro themes plus a live, persistent **`UI Scale` (`70%–125%`)** slider via `⋮ → Theme & UI Scale` (scales UI density without changing phone system DPI or blurring the OpenGL pixel canvas), and a searchable 5-tab **`User Manual & Guide`** (`ManualSheet`).
  - Tap the active swatch for **Pro Palette Studio** (`ColorPickerSheet`): **RGBA ↔ Indexed** conversion, **`Extract from Sprite`** palette generator, persistent **`Save Preset`** custom palettes, live swatch remap (`Update Swatch #i`), `Replace (Cel)` / `Replace (All)`, HSV + Alpha sliders, **Hue-Shifted 5-Step Ramps**, built-in presets (`Endesga-32`, `PICO-8`, `Sweetie-16`, `GameBoy-4`), and **`.gpl` / `.hex` / `.pal` Import & `.gpl` Export**.
  - Toggleable **Floating Live Preview** card (`1x`/`2x`/`3x`), **Track B Hierarchical Timeline & Cel Matrix** in `TimelineLayersSheet` (Collapsible Layer Groups `+ Group` / `Nest` / `Ungroup`, `Copy Cel` / `Paste Cel`, `← Move` / `Move →` frame reorder, Clear / Link Prev / Unlink, layer visibility/lock/rename/`Up ↑`/`Down ↓`/`Dup`/`Merge ↓`, opacity slider, blend modes, tag-scoped Forward/Reverse/Ping-Pong playback), **9-Point Anchor Resize / 2× EPX**, **Trim Transparent Borders**, and **Project Gallery & Autosave**.
- **Exports (`app/src/main/java/com/bitnib/studio/storage/`)**
  - `.aseprite`, crisp **`1× / 2× / 4× / 8×` scaled PNG**, **WebP**, **Animated GIF89a** (`GifEncoder`), **Sprite Sheet PNG + Aseprite JSON**, and **Deduplicated Tileset PNG + Tiled `.tmj` Map**.

## On-Device Termux MCP Bridge (`57 Tools`, `4 Resources`, `4 Prompts`)

Bitnib runs a **Streamable HTTP MCP (`2025-03-26`)** server bound strictly to `127.0.0.1` (default port `38421`, optional Bearer token) inside an Android `dataSync` Foreground Service—so **Termux does not need root, ADB, or custom bridge binaries**.

- **Automatic Tool Discovery**: `initialize` returns the live `serverInfo.version` (`BuildConfig.VERSION_NAME`) and MCP `instructions` directing clients to call `tools/list`; `GET /health` reports `version`, `toolCount`, `toolsHash`, `resourceCount`, and `promptCount`, and `GET /tools` returns the full live tool schema catalog for quick Termux checks.

### Available MCP Tools (`57`), Resources (`4`), & Prompts (`4`)
- **Inspection & Canvas:** `get_sprite_info`, `get_cel_grid` (ASCII grid + color legend), `new_sprite`, `resize_canvas` (9-point `anchorX`/`anchorY`), `crop_to_selection`, `trim_canvas`, `upscale_2x_epx`, `convert_color_mode`, `render_preview` (base64 PNG)
- **Fast Grid / Image / Text Drawing:** `draw_grid` (1-call ASCII rows + palette map), **`render_procedural_animation`** (declarative shapes/layers/animation spec rendered in 1 Undo step), `draw_image` (base64 PNG blit), `draw_text` (`5×7` bitmap pixel font), **`batch_calls`** (execute up to 64 calls inside 1 atomic Undo transaction)
- **Drawing, Shading & Selection:** `draw_pixels`, `draw_line`, `draw_rect`, `flood_fill`, `dither_gradient` (`Bayer 2×2` / `4×4` / `Smooth`), `adjust_hsb`, `apply_outline`, `replace_color`, `set_selection`, `magic_wand_select`, `lasso_select`, `flip_selection`
- **Layers, Groups & Cels:** `add_layer`, `add_group_layer`, `set_layer_parent`, `set_layer_collapsed`, `delete_layer`, `rename_layer`, `set_layer_locked`, `move_layer`, `duplicate_layer`, `merge_layer_down`, `set_layer_visibility`, `set_layer_blend_mode`, `set_active_cel`, `link_cel`, `unlink_cel`, `copy_cel`, `clear_cel`
- **Palette & Animation:** `set_palette`, `update_palette_entry`, `extract_palette_from_sprite`, `add_frame`, `move_frame`, `delete_frame`, `set_frame_duration`, `add_tag`
- **Export & History:** `export_png` (scaled PNG), `export_gif` (animated GIF89a), `export_sprite_sheet`, `export_tileset` (Tiled `.tmj` + PNG), `undo`, `redo`
- **MCP Resources (`resources/list`, `resources/read`):** `bitnib://sprite/info`, `bitnib://sprite/palette`, `bitnib://sprite/preview.png`, `bitnib://server/tools`
- **MCP Prompts (`prompts/list`, `prompts/get`):** `walk_cycle`, `idle_bounce`, `seamless_tile`, `pixel_icon`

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

## Build, CI/CD & Release Signing

Requires Android SDK (API 34), NDK `26.1.10909125`, CMake `3.22.1`, and JDK 17.

```bash
./gradlew testDebugUnitTest assembleDebug
```

- **Local Release Signing**: Copy your keystore locally and create a git-ignored `keystore.properties` (`storeFile=...`, `storePassword=...`, `keyAlias=...`, `keyPassword=...`) or set `BITNIB_KEYSTORE_PATH`, `BITNIB_KEYSTORE_PASSWORD`, `BITNIB_KEY_ALIAS`, and `BITNIB_KEY_PASSWORD`. Without them, `assembleRelease` safely falls back to debug signing so contributors can build locally.
- **GitHub Actions CI/CD**:
  - `.github/workflows/ci.yml` runs unit tests and builds `app-debug.apk` on pushes/PRs to `main`.
  - `.github/workflows/release.yml` triggers on `v*.*.*` tags (or manual dispatch), runs unit tests, builds a signed `bitnib-<tag>.apk` when `BITNIB_KEYSTORE_BASE64`, `BITNIB_KEYSTORE_PASSWORD`, `BITNIB_KEY_ALIAS`, and `BITNIB_KEY_PASSWORD` secrets are configured (or falls back to debug APK), and attaches it to the GitHub Release.
