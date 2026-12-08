# Changelog

All notable changes to **Bitnib** (`com.bitnib.studio`) are documented in this file.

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
