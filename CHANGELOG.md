# Changelog

All notable changes to **Bitnib** (`com.bitnib.studio`) are documented in this file.

## [0.6.0] - 2026-12-08 (Floating Selection, Layer Groups, Anchor Resize/Crop/Trim, Frame Reorder, Palette Extraction & Manual)

### Added
- **Non-Destructive Floating Selection & `+ Layer` Promotion**:
  - Added C++ `FloatingSelection` lifecycle (`document.h`, `compositor.cpp`, `tools.cpp`) so dragging inside **Marquee (`SELECT`)**, **Magic Wand (`WAND`)**, or **Lasso (`LASSO`)**, using **FlipH / FlipV**, or running **RotSprite `Rot45°`** slides and transforms pixels in a floating overlay without overwriting underlying pixels until committed.
  - Added **`+ Layer`** in `SelectionActionBar` (`promoteFloatingSelectionToNewLayerCmd`) to promote moved/rotated pixels onto a brand-new layer directly above the active layer in 1 Undo step (alongside **`Done`** merge and 2-finger Undo cancel).
  - Moved `← → ↑ ↓` selection nudge arrows out of `SelectionActionBar` to focus the toolbar on `Copy`, `Paste`, `Del`, `FlipH`, `FlipV`, `Rot45°`, `Crop`, `Brush`, `+ Layer`, and `Done`: Smart Cursor mode reuses the existing cursor `ArrowNudgePad` via a **`CURSOR` / `MOVE SEL`** toggle pill, while Direct Touch shows a compact floating `MOVE` pad.
- **Phase 1 — Layer Groups & Hierarchical Timeline**:
  - Added `addGroupLayerCmd`, `setLayerParentCmd`, `setLayerCollapsedCmd`, `isLayerEffectivelyLocked` (ancestor lock inheritance & group draw guard), and `"collapsed"` (`flags & 32`) serialization.
  - Upgraded `TimelineLayersSheet` to render nested collapsible folder trees (`+ Group`, `Nest`, `Ungroup`, chevron expand/collapse, inherited visibility/lock icons, and folder-strip matrix cells).
- **Phase 2 — 9-Point Anchor Resize, Crop to Selection & Auto-Trim**:
  - Updated `resizeCanvasCmd` with 9-point `anchorX`/`anchorY` (`↖ ↑ ↗ / ← • → / ↙ ↓ ↘`), and added `cropToSelectionCmd` (**`Crop`** pill in `SelectionActionBar`) and `trimCanvasCmd` (**`Trim Transparent Borders`** in the `⋮` menu).
- **Phase 3 — Frame Reorder & Unlinked Cel Copy/Paste**:
  - Added `moveFrameCmd` (`← Move` / `Move →` in `TimelineLayersSheet`) with linked-cel normalization so the earliest frame always retains concrete pixel data, plus `copyCelCmd` / `pasteCelCmd` / `copyCelToCmd` (**`Copy Cel`** / **`Paste Cel`**).
- **Phase 4 — Palette Extraction & Custom Saved Palettes**:
  - Added `extractPaletteFromSpriteCmd` (**`Extract from Sprite`** in `ColorPickerSheet`) to collect up to 256 unique opaque colors sorted by frequency (and remap Indexed cels automatically).
  - Added persistent custom palette presets (`PaletteCodec` -> `custom_palettes.json`) with **`Save Preset`** dialog and delete `×` chips.
- **In-App Deep User Manual**:
  - Added `ManualSheet` (`⋮ → User Manual & Guide`) with live keyword search and 5 categorized guide tabs (`Touch & Tools`, `Selection & Float`, `Layers & Timeline`, `Color & Canvas`, `Files & MCP`).
- **Termux MCP Bridge (`50 Tools` & Dynamic Discovery)**:
  - Added 8 new MCP tools: `add_group_layer`, `set_layer_parent`, `set_layer_collapsed`, `crop_to_selection`, `trim_canvas`, `move_frame`, `copy_cel`, `extract_palette_from_sprite`, plus `anchorX`/`anchorY` support on `resize_canvas`.
  - **Dynamic MCP Tool Discovery**: Synced `serverInfo.version` to `BuildConfig.VERSION_NAME`, added MCP `2025-03-26` `instructions` in `initialize` responses, extended `GET /health` with `version`, `toolCount`, and `toolsHash`, added `GET /tools` for live schema inspection, and updated the Termux AI Agent prompt to inspect `tools/list` / `GET /tools` on session start.

## [0.5.0] - 2026-12-08 (Track B Cel Matrix, Track C Indexed/Palette Studio & Termux MCP v0.5.0 Parity)

### Added
- **Track B — Compact Layer × Frame Cel Matrix (`TimelineLayersSheet`)**:
  - Added a pinned-layer, horizontally scrollable `Layer × Frame` grid showing active `(layer, frame)` selection, linked cels (`Link` icon), populated cels (`●`), and empty cels (`○`).
  - Added one-tap active cel actions (`Clear`, `Link Prev`, `Unlink`, `Del Frame`).
- **Layer Lock & Rename (C++ Engine + UI + Undo/Redo)**:
  - Exposed `Layer.locked` (`flags & 2`), `renameLayer`, `setLayerLocked`, `clearCel`, and `unlinkCel` across C++ (`document.cpp`, `tools.h/.cpp`, `jni_bridge.cpp`) and Kotlin (`NativeEngine`, `SpriteCommandTarget`, `StudioViewModel`).
  - Locked layers block accidental strokes/fills/transforms while remaining visible and selectable.
- **Tag-Scoped Animation Playback & Tag Editor**:
  - Updated `+ Tag` with a dialog to pick tag name, frame range (`From`–`To`), and playback direction (`Forward →`, `Reverse ←`, `Ping-Pong ↔`).
  - Tap any tag chip to loop playback inside that tag's frame range with its configured direction.
- **Track C — Indexed Color Mode & Pro Palette Studio**:
  - Added undoable `convertColorModeCmd` (`RGBA ↔ INDEXED` quantization/expansion), `replaceColorCmd` (active cel or all frames/layers), and `updatePaletteEntryCmd` (live palette swatch remap in Indexed mode).
  - Enhanced `ColorPickerSheet` with Mode badge + Convert toggle, indexed Sprite Palette swatches, `Update Swatch #i`, `Replace (Cel)` / `Replace (All)`, and `PaletteCodec` (`.gpl` / Lospec `.hex` / JASC `.pal` import and `.gpl` export).
- **Termux MCP Bridge v0.5.0 Parity (`42 Tools`)**:
  - Added 16 MCP tools so Termux AI agents have full parity with v0.4.0 & v0.5.0 Track B/C features: `magic_wand_select`, `lasso_select`, `move_layer`, `duplicate_layer`, `merge_layer_down`, `delete_layer`, `rename_layer`, `set_layer_locked`, `delete_frame`, `clear_cel`, `unlink_cel`, `resize_canvas`, `upscale_2x_epx`, `convert_color_mode`, `replace_color`, and `update_palette_entry`.
  - Updated `McpBridgeSheet` prompt and `McpProtocolTest` + `PaletteCodecTest` assertions.

## [0.4.0] - 2026-12-08 (Track A Pro Tools, Pinned Frame Strip & 12 Themes)

### Added
- **Pinned Top Frame Strip & Ghost Frame Guide**:
  - Added `PinnedFrameStrip` (`LazyRow` with auto-scroll to active frame) at the top of the studio workspace (`Frames` toggle pill in `ModifierStrip` to pin/show or hide) with one-tap frame chips (`F1..Fn`), `+` (add frame), `Dup` (duplicate frame), Play/Pause, and a 3-state ghost guide toggle (`Ghost:Off` → `Ghost:Prev` previous-frame faint ghost guide → `Ghost:Both` prev+next onion skin).
  - Designed to work alongside the future Track B Compact Layer × Frame Cel Matrix inside `TimelineLayersSheet` without duplicating or crowding the main canvas.
- **12 Selectable App Themes**:
  - Added `ThemePickerSheet` (via the `⋮` overflow menu) and `StudioThemes.all` with 12 light, dark, and retro themes persisted in `SharedPreferences`: `Obsidian`, `Paper Light`, `Warm Parchment`, `Matcha Light`, `Retro Slate`, `GameBoy DMG`, `PICO-8 Night`, `Nord Frost`, `Tokyo Night`, `Gruvbox Warm`, `Sakura Dusk`, and `Cyber Amber`.
  - Reactive Material 3 light/dark scheme, OpenGL ES canvas clear color, light/dark transparency checkerboard, and pixel grid contrast synced to the active theme.
- **Track A Pro Pixel-Art Tools**:
  - **Magic Wand & Lasso Selections**: Contiguous same-color `Wand` and freehand `Lasso` polygon selection (with Bresenham edge rasterization so tight loops always select cleanly), live OpenGL polyline + closing-segment preview, pixel-accurate contoured OpenGL selection outline (`nativeGetSelectionMask`), masked `SelectionRect` support across Move, Flip, Copy, Delete, and RotSprite, and `Wand`/`Lasso` tools in the bottom dock.
  - **Reference Image Overlay (Trace Mode)**: Pick a device image via `Reference Image (Trace)` in the `⋮` menu (`ARGB_8888` decoded) and adjust opacity (`RefTraceBar`) overlaid cleanly across transparent and painted canvas regions.
  - **Layer Stack Operations**: Added `Up ↑`, `Down ↓`, `Dup` (duplicate layer), and `Merge ↓` (merge layer down) inside `TimelineLayersSheet`.
  - **Canvas Resize & 2× EPX Upscale**: Added `ResizeCanvasDialog` in the `⋮` menu supporting exact target `W×H` resize and crisp pixel-art `2× EPX` upscaling.

### Changed
- Updated `DrawActionPad` primary button label to display the currently active tool (`DRAW`, `WAND`, `LASSO`, `FILL`, `LINE`, `RECT`, `OVAL`, etc.).
- Moved `SnackbarHost` to `Alignment.BottomCenter` (`padding(bottom = 128.dp)`) so status notifications no longer overlap the pinned top frame strip.

## [0.3.0] - 2026-12-08 (Immersive Mode & Smart Cursor)

### Added
- **Sticky Immersive Fullscreen Mode**: Hides Android status and navigation bars (`WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`) across both `MainActivity` and all modal bottom sheets (`ImmersiveDialogEffect`), with `displayCutoutPadding()` so the studio uses the entire screen cleanly.
- **Two-Hand Smart Cursor Drag-to-Draw**: Hold `DRAW` or `ERASE` with one thumb while dragging anywhere on the canvas with your other hand to move the virtual cursor and paint pixel-by-pixel without skipping pixels or losing stroke continuity.
- **Left/Right Handedness Swap & Counter-Side D-Pad**:
  - Split the Smart Cursor controls into `DrawActionPad` (`DRAW`, `ERASE`, `PICK`, `⇄` swap) and `ArrowNudgePad` (1px 4-way D-pad).
  - Tap the `⇄` button above the action pad (or the `Draw:L` / `Draw:R` pill in the modifier strip) to flip sides at any time; the D-pad always moves to the counter side.
- **Dark Studio Snackbar**: Styled `SnackbarHost` to match `#1E222B` elevated studio panels.

## [0.2.0] - 2026-12-08 (Milestone 2)

### Added
- **Marquee Selection, Clipboard & Custom Brush Stamp**:
  - Added `Select` and `Stamp` tools to the bottom dock, OpenGL ES selection marquee outline, and floating `SelectionActionBar` (`← → ↑ ↓`, `FlipH`, `FlipV`, `Copy`, `Brush`, `Paste`, `Rot45°`, `Del`, `Done`).
  - Scoped `RotSprite` (3× EPX rotate) to the active selection when one is set.
- **Color Picker, Hue-Shifted Ramp & Palette Presets**:
  - Added `ColorPickerSheet` (tap active swatch) with HSV + Alpha sliders, `#RRGGBB`/`#RRGGBBAA` readout, 1-tap 5-step Hue-Shifted Shading Ramp generator, and built-in presets (`Endesga-32`, `PICO-8`, `Sweetie-16`, `GameBoy-4`).
- **Layer Opacity, Blend Modes, Frame Durations & Animation Tags**:
  - Exposed active-layer opacity slider and blend mode chips (`Normal`, `Multiply`, `Screen`, `Overlay`, `Darken`, `Lighten`, `Add`), frame duration stepper (`-20ms`/`+20ms`), and tag chips in `TimelineLayersSheet`.
- **Floating Live Animation Preview & Autosave / Project Gallery**:
  - Added toggleable `FloatingPreviewCard` (`1x`/`2x`/`3x` nearest-neighbor playback).
  - Added `AutosaveManager` (debounced 1.5s background autosave + startup restore) and `ProjectsSheet` local `.aseprite` gallery.
- **Termux MCP Superpowers (26 Tools Total)**:
  - Added `draw_grid`, `get_cel_grid`, `draw_image` (`nativeBlitRgba`), `add_tag`, `set_frame_duration`, `link_cel`, `set_layer_blend_mode`, `set_selection`, and `flip_selection`.

### Fixed
- Clamped virtual cursor coordinates (`cursorX`/`cursorY`, `hoverX`/`hoverY`) whenever sprite dimensions change (e.g. via MCP `new_sprite`).
- Matched Color Picker hex readout to `#RRGGBB`/`#RRGGBBAA` and increased Material 3 slider heights to prevent thumb clipping.

## [0.1.0] - 2026-12-08 (Milestone 1)

### Added
- Clean-room **C++20 NDK** core engine (`document`, `compositor`, `tools`, `aseprite_io`, `jni_bridge`) with RGBA & Indexed color modes, 64-state transactional `UndoManager`, Pixel-Perfect strokes, Symmetry H/V, Tiled wrap, Shading Ink, Bayer Dithering, 1px Outline, RotSprite, and lossless-chunk `.aseprite` I/O.
- **OpenGL ES 2.0** `PixelCanvasView` (`GL_NEAREST`, checkerboard shader, zoom-gated grid, pinch/pan, 2-finger Undo, 3-finger Redo).
- **Exports**: `.aseprite`, PNG, WebP, Animated **GIF89a** (`GifEncoder`), and Sprite Sheet PNG + JSON.
- **On-Device Termux MCP Bridge** (`127.0.0.1:38421/mcp`, `dataSync` Foreground Service, optional Bearer auth, 1-tap config & AI Agent setup prompt copy, live tool log).
- Adaptive pixel-nib icon, `SplashOverlay`, and 16 KB ELF page-size alignment.
