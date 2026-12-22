# Changelog

All notable changes to **Bitnib** (`com.bitnib.studio`) are documented in this file.

## [0.13.0] - 2026-12-22 (Bitnib UI v2 Refactor, In-App Floating Keyboard & Blueprint Polish)

### Added
- **In-App Floating Compact Keyboard (`FloatingMiniKeyboard.kt`, `FloatingMiniKeyboardTest.kt`)**:
  - Compose overlay keyboard for AI Chat: 3-row QWERTY + shift, digits/punctuation, space, long-press backspace (clear word), newline, clipboard Paste, Send/Stop key, and pixel-art macro chips (`16×16`, `32×32`, `add outline`, `export PNG`, `make 4 frames`).
  - Drag-grip repositioning clamped within workspace bounds (double-tap to re-dock); preference `use_in_app_keyboard` persisted in `bitnib_prefs`.
  - Pure-Kotlin `applyKey(...)` helper covered by unit tests (**122 tests, 0 failures**).
- **UI Design Tokens (`Theme.kt`)**:
  - Added `StudioTokens` (`8dp` corner radius, `1dp` flat outlines, standardized bar/rail/dock/sidebar sizes) while preserving all existing themes and Coral-Orange (`#FF6B4A`) / Sky-Blue accents.
- **Portrait `Preview` Toggle Pill & Hex Readout Pill (`TopStudioBar.kt`, `StudioScreen.kt`)**:
  - Added one-tap `Preview` toggle pill inside `PortraitContextStrip` and wrapped the active `#RRGGBB` hex readout in a clickable flat bordered pill.

### Changed
- **Workspace Shell & Smart Cursor Ergonomics (`TopStudioBar.kt`, `VerticalToolRail.kt`, `FloatingPanels.kt`, `StudioScreen.kt`, `CutoutLayout.kt`)**:
  - Consolidated `44dp` landscape top bar (readout + `View / Grid / Sym ▾` popover, Frames/Preview/sidebar/MCP/menu) and `48dp` portrait bar + `36dp` context strip.
  - Enlarged Smart Cursor D-pad (`38dp` portrait / `36dp` landscape) with blueprint-matched elevated pill buttons and filled triangle arrows (`▲ ◀ ▶ ▼`), pulled flush between the palette swatch strip and horizontal tool dock.
  - Zero overlap between the canvas, thumb controls, and tool dock; `Draw:L` toggle preserved.
- **Sidebar, Color Studio & Timeline (`DockedSidePanel.kt`, `DockedTimelinePanel.kt`, `TimelineLayersSheet.kt`, `ColorPickerSheet.kt`)**:
  - `220dp` default right sidebar with `48dp` tabs (`Palette | Layers | Preview | AI`), scrollable swatch grid, sticky footer (`1/2/3/5px` + `L · F`), and `Layers` tab with opacity slider, blend dropdown, `32dp` rows, and `+ Add Layer`.
  - `44dp` collapsible timeline strip directly under the top bar (play, Ghost, FPS dropdown, frame chips, `+ / Dup`, expand/collapse) expanding to the full cel matrix.
  - Color Studio adds 2D HSV field, editable Hex/RGB inputs, and Lospec import / `.GPL` export labels.
- **Menu, Projects, Assets & Dialogs (`StudioMenuSheet.kt`, `ProjectsSheet.kt`, `BrushLibrarySheet.kt`, `TilesetSheet.kt`, `PowerToolsDialogs.kt`, `ManualSheet.kt`, `AppUpdateDialog.kt`, `ImportImageDialog.kt`)**:
  - Left-anchored `280dp` `FILE / CANVAS / APP` drawer with real version & autosave footer.
  - `320dp` Projects sheet with search, sort, 2-column grid, real metadata, duplicate/delete, and Coral-Orange `New Project` FAB.
  - `280dp` scrollable Brush Library with size presets, dither patterns, and reachable `Save Selection as Brush`.
  - `300dp` searchable tabbed Manual sheet, `320dp` Update & Import dialogs, and `56%` height scroll caps on landscape power-tool dialogs.
- **AI Assistant, MCP Bridge & Theme Picker (`AiChatSheet.kt`, `AiSettingsSheet.kt`, `McpBridgeSheet.kt`, `ThemePickerSheet.kt`)**:
  - `360dp` AI view with top composer, attachment/reference chips, collapsible thinking/tool chips, `Undo / Redo / Apply to Canvas` bar, responsive token row with extra header breathing room, and ⌨ keyboard toggle.
  - `McpBridgeSheet.kt` kept in `com.bitnib.studio.ui`; `ThemePickerSheet.kt` includes system dark-mode toggle.

### Fixed
- **Landscape Dialog Cropping**: Scrollable height caps added across `PowerToolsDialogs.kt`, `ImportImageDialog.kt`, and `BrushLibrarySheet.kt` so `Apply / Cancel` and `Save Selection as Brush` stay reachable on short landscape screens.

## [0.12.5] - 2026-12-22 (AI Reference Image Upload, Token Row Fix, Draggable Pill Bar & Timeline Persistence)

### Added
- **AI Chat — Attach Reference Image (`AiChatSheet.kt`, `AiChatViewModel.kt`, `McpToolAgent.kt`, `OpenAiCompatClient.kt`)**:
  - New **`Attach image`** chip in the AI composer (and an icon button in compact landscape mode) launches the Android photo picker, downscales the picked photo to ≤512px and attaches it to the next message as a second OpenAI `image_url` image part captioned `Reference image to convert into pixel art:`. Works alongside `Attach canvas PNG` (text + canvas image + reference image in one multimodal message).
  - The user bubble shows a small `REF` thumbnail of the uploaded reference; the image is cleared after sending.
  - **Prompt guidance**: when a reference image is attached, `McpToolAgent` appends a `Reference image workflow` guide to the system prompt (study silhouette/proportions/palette, pick the smallest canvas, build a 6–16 color hue-shifted palette, prefer `render_procedural_animation` or `draw_grid`, verify with `export_png` and fix in one pass) and notes the attachment in the user message.
- **Draggable `View ▾ | Grid ▾ | Symmetry ▾` Pill Bar (`FloatingPanels.kt`, `StudioViewModel.kt`)**:
  - Leading grip pill drags the floating modifier bar anywhere inside the canvas workspace (clamped to workspace bounds); double-tap the grip snaps back to the default top-center position. Dropdown popovers stay anchored to their pill wherever the bar sits, and the dp offset is persisted in `bitnib_prefs` (`modifiers_bar_x`, `modifiers_bar_y`).
- **Persisted Timeline Mode (`StudioViewModel.kt`, `DockedTimelinePanel.kt`)**:
  - Timeline `expanded` (full cel matrix) vs `compact` (slim strip) mode is now stored in `bitnib_prefs` (`timeline_expanded`) alongside the dragged height, so reopening the Timeline dock (even after an app restart) restores the exact compact/expanded state and height. Double-tap reset uses the automatic height for the current mode.

### Fixed
- **AI Chat Token Usage Row Overflow (`AiChatSheet.kt`, `TokenUsageFormatter.kt`)**:
  - The token counter row is now a `FlowRow` that wraps the `PRO` badge / `full tools` label onto a second line on narrow portrait sidebars instead of crushing them into a vertical one-character column; token counts ≥ 10 000 are compacted (`152679` → `152.7k`), and every chip uses `maxLines = 1, softWrap = false` with ellipsis on the token text.
- Unit tests: `TokenUsageFormatterTest` (3) and `ReferenceImagePayloadTest` (3) plus reference-image agent tests in `McpToolAgentTest` (2) — **114 tests, 0 failures**.

## [0.12.0] - 2026-12-22 (Hybrid Landscape/Portrait Workspace Overhaul)

### Added
- **Edge-to-Edge Cutout-Aware Top Bar (`CutoutLayout.kt`, `TopStudioBar.kt`)**:
  - Full-bleed `44dp` top bar whose background extends behind the camera punch-hole/notch; portrait splits its controls around the centered camera rect, landscape keeps controls clear of side cutouts while the canvas spans edge-to-edge.
  - Left: `Bitnib` + Undo/Redo (+ Fit and Smart Cursor toggle in landscape, `Frames` in portrait); center: `32×32 (16, 16)` telemetry badge (landscape); right: `Frames ▾`, sidebar/preview toggles, `● MCP` pill and `⋮` menu.
  - Inset active-toggle highlight pills + compact portrait buttons so adjacent toolbar icons never overlap or clip against the punch-hole region.
- **Floating Collapsible `TOOLS` Folder (`VerticalToolRail.kt`)**:
  - Landscape floating folder card at the canvas' top-left expands a 3-column tool grid out to the right (tap again to hide) while the canvas keeps the full width; footer holds the active swatch + brush-size cycler.
  - `Draw` always remains in the tool list and dock; `Erase`/`Pick` stay deduplicated on the Smart Cursor pad.
- **`View ▾ | Grid ▾ | Symmetry ▾` Pill Bar (`FloatingPanels.kt`)**:
  - Low-profile floating pill bar centered at the top of the canvas workspace with three dropdown popovers (`View`: PP, Tile, 3×3, Ghost/Onion, Draw:L/R • `Grid`: Grid, TGrid • `Symmetry`: SymH, SymV) using neutral toggle fills so the coral accent stays reserved for active tool/frame/selection.
- **Resizable 4-Tab Right Sidebar (`DockedSidePanel.kt`, `ColorPickerSheet.kt`, `AiChatSheet.kt`, `AiSettingsSheet.kt`)**:
  - `Palette | Layers | Preview | AI` tabs beside the canvas on wide screens; drag the left-edge grip pill to resize `180dp → min(66% width, 640dp)`, double-tap resets, width persisted in `bitnib_prefs`.
  - `Palette` opens the full **Color & Palette Studio inline** (`ColorStudioContent`, compacted for narrow panels) above a sticky `1px–5px` brush-size + `L1 · F1/1` footer; `Layers` hosts the full Timeline & Layers detail (cel matrix, layer ops, tags); `AI` hosts chat + inline AI settings.
  - Portrait opens AI Chat, AI Settings and Color Studio as non-blocking right-hand overlay sidebars (no dark scrim) so the canvas stays visible.
- **Blender-Style Bottom `Timeline` Dock (`DockedTimelinePanel.kt`, `TimelineLayersSheet.kt`)**:
  - Hidden by default, toggled via `Frames ▾` in the top bar; docked to the workspace column (workspace width) so the right sidebar stays full height from top bar to bottom edge.
  - Compact strip by default (`140dp` landscape / `170dp` portrait: header, frame chips, active-layer controls); drag the top grip pill past `208dp` to swap in the full cel matrix (`TimelineLayersContent`), double-tap resets, `⌄` collapses; height persisted in `bitnib_prefs`.
- **Workspace Layout Persistence (`StudioViewModel.kt`)**: sidebar width, `TOOLS` folder state and timeline dock height saved/restored via `bitnib_prefs` (same file as theme + UI scale).
- **Code Hygiene**: `.gitattributes` (`eol=lf` + binary rules); `StudioScreen.kt` split into `TopStudioBar.kt`, `FloatingPanels.kt` and `DockedTimelinePanel.kt` with unchanged behavior; `aiChatContent`/`aiSettingsContent`/`colorStudioContent`/`timelineLayersContent` reusable content composables.
- **Docs**: `ManualSheet` entries for the edge-to-edge top bar, floating `TOOLS` folder, pill bar, resizable 4-tab sidebar and bottom Timeline dock; fresh v0.12.0 screenshots in `docs/media/05–09`.

### Changed
- Canvas fit margin softened to `0.78f` so the floating Smart Cursor `PICK` button never bleeds over the sprite border.
- Improved dark scroll-grip affordances on the sidebar (`3×44dp` pill) and timeline dock (`44×4dp` pill).

## [0.11.0] - 2026-12-21 (Pro Mode v1 — Procedural Pixel & Animation Engine)

### Added
- **Procedural Pixel & Animation Engine (`ProceduralPixelEngine.kt`)**:
  - Pure-Kotlin, zero-Android declarative scene/animation renderer that rasterizes a JSON spec into per-layer/per-frame ARGB cels (JVM unit-testable).
  - Shapes: `rect`, `rounded_rect` (capsules with large `radius`), `ellipse`, `line` (with `thickness`), `polygon` (filled or outline), `pixel`.
  - Styling: hex or palette-key colors, `color2` ordered Bayer 4×4 dither gradient (or hard two-band gradient when `dither=false`), single-color Bayer 2×2 stipple, 4-neighbor auto `outline`, drop `shadowColor`, `mirrorX`.
  - Animation per shape: `offsetX` / `offsetY` (number, per-frame array or `{"wave":"sin","amp":3,"cycles":1}`), `bounceAmp`, `squashAmp` (bottom-anchored squash & stretch), `scaleX` / `scaleY`, `hideOnFrames` / `showOnFrames` (blinks).
  - Layers are listed bottom-to-top; `linkStatic` layers render frame 0 once and report their index in `linkedStaticLayers` so the caller links frames 1..N-1.
- **MCP Tool `render_procedural_animation` (now 57 tools)**:
  - Renders a spec into a brand-new sprite: `newSprite`, layer renames/adds, frames + durations, per-cel `blitRgba`, static `linkCel`, and palette in a single Undo transaction, returning a JSON summary (`ok`, `width`, `height`, `frameCount`, `layerCount`, `linkedStaticLayers`, `layers`).
  - Added to `McpOpenAiSchemaConverter.COMPACT_TOOL_NAMES` so in-app AI Chat and Termux MCP clients can call it by default.
- **Pro Mode toggle (`AiSettings.proMode`, persisted as `pro_mode`)**:
  - AI Settings → **Pro Mode** toggle ("Full toolset, procedural animation engine, auto-retry & vision critique.").
  - Loads the full 57-tool catalog (overrides Compact tool set), enforces a 16-step minimum for `maxToolSteps`, and appends a concise Pro Mode workflow guide to the system prompt (plan palette/silhouette/layers → prefer `render_procedural_animation` → verify with `export_png` / `export_sprite_sheet` → one clean patch pass).
  - **Transient network auto-retry**: while Pro Mode is on, dropped streams (`Software caused connection abort`, `EOF`, `timed out`, `Connection reset`, …) are retried up to 2× with 1 s / 2 s backoff; partial stream text is discarded through a new `AgentEvent.StreamReset` / `StreamBuffer.reset()` so retried output is never duplicated.
  - Chat header shows a compact `PRO` pill badge next to the tool-set label.
- **Tests**: `ProceduralPixelEngineTest` (18 tests: shapes, outline, shadow, mirror, dither, bounce/squash/scale, blink frames, static linking, validation), two `render_procedural_animation` JSON-RPC integration tests in `McpProtocolTest`, and Pro Mode / retry tests in `McpToolAgentTest`.

### Changed
- MCP tool catalog is now **57 tools**; AI Settings and chat copy reflect the new count.

## [0.10.2] - 2026-12-21 (Reasoning Effort Control & Keep-Screen-On During AI Runs)

### Added
- **Reasoning Effort Setting (`AiReasoningEffort`, `AiSettingsSheet`, `OpenAiCompatClient`)**:
  - Added a persistent **`Reasoning Effort`** selector (`Auto`, `Off`, `Low`, `Medium`, `High`) in **AI Settings**.
  - `Auto` omits `reasoning_effort` for full compatibility with providers that reject unknown parameters; `Off` / `Low` / `Medium` / `High` sends `"reasoning_effort": "none" | "low" | "medium" | "high"` in chat-completion requests.
  - Added unit test verifying `reasoning_effort` omission vs. emission in `AiEndpointsTest.kt`.

### Improved
- **Keep Screen Awake While AI Streams (`AiChatSheet.kt`)**:
  - Sets `keepScreenOn = true` via `DisposableEffect` while `chatVm.isRunning` is active (restored immediately on completion or sheet close) to reduce Android socket aborts (`Software caused connection abort`) during long multi-frame reasoning runs.

## [0.10.1] - 2026-12-21 (Gemini Model Fetch, Streaming Thinking Optimization & `batch_calls` Fix)

### Fixed
- **MCP `batch_calls` Schema & Flattened Argument Handling (`McpProtocol.kt`)**:
  - Added explicit `items` JSON schema (`type: object`, `properties: { name, arguments }`, `required: ["name", "arguments"]`) on `batch_calls.calls` so OpenAI-compatible / DeepSeek / Gemini models emit properly nested tool calls.
  - Updated `executeBatchCalls` (`extractBatchSubArgs`) to accept nested `arguments` (object or JSON string), `args` / `params` aliases, and flattened sibling parameters directly on each `calls[i]` object instead of silently dropping them to `{}`.
  - Added unit test `batchCallsExposesItemsSchemaAndAcceptsFlattenedOrAliasedArgs` in `McpProtocolTest.kt`.
- **Gemini Base URL & Model Listing (`AiEndpoints.kt`, `AiSettings.kt`, `OpenAiCompatClient.kt`)**:
  - Routed Gemini model listing to native `GET /v1beta/models?pageSize=1000` with `x-goog-api-key` (while keeping `Authorization: Bearer` on `/v1beta/openai/chat/completions`).
  - Added URL/model normalization (`stripPastedSuffix`, `splitInlineKey`, `models/` prefix stripping) and `generateContent` filtering across both OpenAI `data[]` and Gemini `models[]` response formats, with 19 unit tests in `AiEndpointsTest.kt`.

### Improved
- **Long "Show Thinking" Streaming Performance (`ThinkingTextFormatter.kt`, `AiChatViewModel.kt`, `AiChatSheet.kt`)**:
  - Replaced per-delta Compose list copies with an off-thread `StreamBuffer` flushed on a fixed 80 ms cadence, collapsed live tail preview (`700` chars), bounded expanded streaming window (`4,000` chars), virtualized `LazyColumn` chunked finished view (`1,200`-char chunks), and near-bottom smart auto-scroll.
  - Added 9 unit tests in `ThinkingTextFormatterTest.kt`.

## [0.9.1] - 2026-12-10 (Bold Cursor & Selection Outlines, Real Pixel Shape Previews & Trailer)

### Improved
- **Bolder Smart Cursor & Selection Highlight Outlines (`PixelCanvasView.kt`)**:
  - Replaced GPU-clamped 1px `GL_LINE` outlines with GPU-independent `GL_TRIANGLES` border strips (`drawThickRectBorder` & `drawThickLinesBatch`) featuring a high-contrast dark outer halo + bold inner highlight for:
    - Smart Cursor / Stylus hover pixel crosshair (`4.2px` halo + `2.5px` coral-orange)
    - Rectangular marquee selection & drag preview (`3.8px` halo + `2.2px` cyan)
    - Contoured `Magic Wand` / `Lasso` selected-pixel boundaries (`3.8px` halo + `2.2px` cyan)
    - Freehand `Lasso` drag polyline preview
- **Real Pixel-Accurate Shape Previews (`ShapePreviewRasterizer.kt`)**:
  - `Line`, `Rect`, and `Oval` (`Ellipse`) tools now preview the exact rasterized pixel shape (matching the C++ engine's Bresenham line, rectangle perimeter, and 4-neighbor midpoint oval) using the active **`brushSize` (1px–8px)**, active color, **`SymH`/`SymV`**, and **`Tile`** wrap-around instead of a thin vector bounding box.
  - Added unit tests in `ShapePreviewRasterizerTest.kt`.
- **Docs & Media**:
  - Added the comedy showcase trailer (`docs/media/bitnib-trailer.mp4`) featuring real on-device footage of Smart Cursor drawing, selection floating, 12 themes + live UI Scale, landscape docked workspace, and a live 24-frame bouncing slime animation generated via Termux MCP.

## [0.9.0] - 2026-12-09 (Landscape Docked Workspace, Sprite Sheet & PNG Layer Importer, Palette Quantizer & UI Scale)

### Added
- **Landscape & Tablet Docked Workspace (`DockedSidePanel`)**:
  - Wide screens (`effectiveWidthDp >= 600dp`) automatically dock a `232dp` side panel beside the OpenGL canvas with **Palette**, **Layers**, and **Preview** tabs, a top-bar sidebar toggle (`ViewSidebar`), and auto-hidden bottom palette strip to reclaim vertical canvas height.
- **Sprite Sheet Importer, PNG-to-Layer & Palette Quantizer (`ImageImporter`, `ImportImageDialog`)**:
  - `⋮ → Import PNG Layer`: Import any PNG image onto a new layer inside an atomic Undo transaction (`Fit Canvas` or `Keep 1:1`).
  - `⋮ → Import Sheet`: Slice PNG sprite sheets by `Frame W × Frame H` (quick chips `8–64px`, custom `ms` duration, optional `Skip empty frames`) directly into timeline frames.
  - **Palette Quantizer (`QuantizeMode`)**: Convert imported art cleanly using `Original`, `Nearest`, or `Bayer 4×4` ordered dithering against the active palette, plus unit tests in `ImageImporterTest.kt`.
- **In-App UI Scale (`70%–125%`) (`Theme.kt`, `ThemePickerSheet.kt`)**:
  - Adjust Compose UI density live via `⋮ → Theme & UI Scale` (preset chips `75%–120%`, stepped slider, `Reset 100%`, persisted in `SharedPreferences`) without changing system DPI or blurring the physical OpenGL pixel canvas; wide-screen docked threshold adapts dynamically to scaled UI density.

## [0.8.0] - 2026-12-09 (Release Signing, CI/CD, Stylus Support & Hardware Keyboard Shortcuts)

### Added
- **Consistent Release Signing**:
  - Updated `app/build.gradle.kts` to load release keystore credentials from git-ignored `keystore.properties` or environment variables (`BITNIB_KEYSTORE_PATH`, `BITNIB_KEYSTORE_PASSWORD`, `BITNIB_KEY_ALIAS`, `BITNIB_KEY_PASSWORD`), falling back cleanly to debug signing if unset.
- **GitHub Actions CI/CD (`.github/workflows/`)**:
  - `ci.yml`: Automatically runs `./gradlew testDebugUnitTest assembleDebug --no-daemon` on `push`/`pull_request` to `main` and uploads `bitnib-debug-apk`.
  - `release.yml`: Triggers on `v*.*.*` tags (or manual dispatch), runs unit tests, builds a signed `bitnib-<tag>.apk` via `BITNIB_KEYSTORE_BASE64` and `BITNIB_KEYSTORE_*` repository secrets (with debug fallback), and attaches it to the GitHub Release.
- **Stylus / S-Pen Hover Preview & Direct Stylus Drawing**:
  - Added `onHoverEvent` and `onStylusHover`/`onStylusDown`/`onStylusMove`/`onStylusUp` in `PixelCanvasView.kt` and stylus/mouse passthrough in `StudioScreen.kt` so S-Pen / USI stylus / Bluetooth mouse hover renders the live pixel crosshair and stylus strokes draw directly pixel-by-pixel (with `TOOL_TYPE_ERASER` / `BUTTON_STYLUS_PRIMARY` barrel-button eraser support) even while Smart Cursor is enabled for fingers.
- **Hardware / Bluetooth Keyboard Shortcuts (`KeyboardShortcuts.kt`, `MainActivity.kt`)**:
  - Added Aseprite-familiar shortcuts: `B` Pencil, `E` Eraser, `I` Eyedropper, `G` Bucket, `L` Line, `U` Rect, `O` Oval, `M` Select, `W` Wand, `Q` Lasso, `S` Stamp, `[` / `]` Brush Size, `Ctrl+Z` Undo, `Ctrl+Y` / `Ctrl+Shift+Z` Redo, `Space` Play/Pause, `,` / `.` Prev/Next Frame, `X` Smart Cursor toggle, `H` / `V` Symmetry H/V, `T` Seamless `3×3` Preview, and `Esc` Clear Selection.
  - Added `KeyboardShortcutsTest.kt` unit tests and documented stylus/keyboard shortcuts + CI signing in `ManualSheet.kt` and `README.md`.

## [0.7.0] - 2026-12-09 (Power Tools, Tilemap Studio, Compact Menu & MCP v2)

### Added
- **Option 1 — Power Pixel-Art Tools & Scaled Exports**:
  - **Crisp Nearest-Neighbor Export Scaling (`ExportScaleDialog`)**: Added `1×`, `2×`, `4×`, and `8×` export scale selection with live output dimension readouts for **PNG**, **WebP**, **Animated GIF**, and **Sprite Sheet + JSON** (scaling both sprite sheet PNGs and JSON frame coordinates in `StorageExporter`).
  - **Bitmap Pixel Text (`5×7` ASCII Font)**: Added C++ `drawTextCmd` (95-glyph bitmap font, multi-line `\n`, `1×–8×` scale, spacing, lock guard) and `PixelTextDialog`.
  - **Dither Gradient Fill**: Added C++ `ditherGradientCmd` (`Vertical`, `Horizontal`, `Diagonal`, `Radial` directions; `Bayer 2×2`, `Bayer 4×4`, and `Smooth` patterns; selection-mask aware) and `DitherGradientDialog`.
  - **Hue / Saturation / Brightness (`adjustHsbCmd`)**: Added alpha-preserving RGB↔HSV adjustment scoped to the active selection, active cel, all frames, or all unlocked layers via `AdjustHsbDialog`.
  - **Persistent Custom Brush Library (`BrushLibrary` & `BrushLibrarySheet`)**: Save selections or stamp clipboards as persistent PNG brushes under `filesDir/brushes/`, preview them with crisp nearest-neighbor scaling, and tap to equip as `Stamp`.
- **Option 2 — Tilemap & Seamless Texture Studio**:
  - **Live `3×3` Seamless Tile Preview**: Toggleable `3×3` pill in `ModifierStrip` renders all 8 surrounding wrap neighbors in OpenGL (`TEX_FS`) with a cyan boundary outline around the center tile.
  - **Major Tile Grid Overlay (`TGrid`)**: Cycleable `8×8` / `16×16` / `32×32` cyan major tile grid dividers across the sprite canvas.
  - **Tileset Slicer & Tiled `.tmj` Exporter (`TilesetExporter` & `TilesetSheet`)**: Slices active frames into `8×8`, `16×16`, or `32×32` tiles with exact pixel deduplication (`Skip Empty` optional), lets you tap any sliced tile to equip it as a `Stamp`, and exports deduplicated **Tileset PNG** + standard **Tiled `.tmj`** JSON maps.
- **Option 3 — Termux MCP v2 (`56` Tools, `4` Resources, `4` Prompts)**:
  - **Transactional `batch_calls`**: Added `UndoManager::beginTransaction()` / `endTransaction()` (`nativeBeginTransaction` / `nativeEndTransaction`) so `batch_calls` executes up to 64 tool calls in **1 HTTP call and 1 atomic Undo step**.
  - **MCP Resources (`resources/list`, `resources/read`)**: Exposed `bitnib://sprite/info`, `bitnib://sprite/palette`, `bitnib://sprite/preview.png`, and `bitnib://server/tools`.
  - **MCP Prompts (`prompts/list`, `prompts/get`)**: Added pixel-art workflow templates (`walk_cycle`, `idle_bounce`, `seamless_tile`, `pixel_icon`).
  - **New MCP Tools (`56` Total)**: Added `draw_text`, `dither_gradient`, `adjust_hsb`, `export_tileset`, `export_png` (nearest-neighbor scaled), and `batch_calls`, plus `resourceCount`/`promptCount` on `GET /health`.

### Changed
- Replaced the 20-item vertical overflow dropdown with a categorized, single-view **Compact Menu Sheet (`StudioMenuSheet`)** (`FILE & PROJECT`, `EXPORT 1×–8×`, `CANVAS & EFFECTS`, `APP & HELP`) opening expanded with `skipPartiallyExpanded = true`.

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
