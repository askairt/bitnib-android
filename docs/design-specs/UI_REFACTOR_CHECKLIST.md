# Bitnib UI v2 Refactor Checklist

Branch: `refactor/bitnib-ui-v2` (from `48337cc` / v0.12.5)
Spec: `.agents/rules/bitnib-ui-spec.md` + `docs/design-specs/01..06`

## Phase 1 — Theme & Core Workspace Shell
- [x] `Theme.kt` — flat outline borders + 8dp corner-radius tokens (`StudioTokens`)
- [x] `CutoutLayout.kt` — landscape/portrait cutout safe-area insets verified
- [x] `TopStudioBar.kt` — 44dp landscape bar / 48dp portrait bar + 36dp context strip, consolidated View/Grid/Sym popover
- [x] `VerticalToolRail.kt` — 56dp scrollable left rail in landscape + brush-size indicator at bottom
- [x] `FloatingPanels.kt` & `FloatingPreviewCard.kt` — cursor pads in lower-left/lower-right gutters, no sprite overlap
- [x] `StudioScreen.kt` — portrait & landscape shells wired, stacked chrome/duplicates removed, Draw:L intact
- [x] Verify: `assembleDebug testDebugUnitTest --tests com.bitnib.studio.ui.CutoutLayoutTest`
- [x] Commit: `refactor(ui): phase 1 workspace shell and theme tokens`

## Phase 2 — Sidebar, Color Picker & Timeline
- [x] `DockedSidePanel.kt` — 220dp right panel, 48dp tabs, scrollable palette grid, sticky footer brush sizes + L·F badge, 32dp layer rows with opacity/blend
- [x] `DockedTimelinePanel.kt` — collapsible 44dp strip under top bar + expand button
- [x] `TimelineLayersSheet.kt` — cel matrix, Ghost/onion, FPS, + / Dup / Del
- [x] `ColorPickerSheet.kt` — HSV field, Hue slider, Hex/RGB inputs, palette import/export (Lospec/GPL)
- [x] Verify: `assembleDebug`
- [x] Commit: `refactor(ui): phase 2 sidebar, color picker, and timeline`

## Phase 3 — Studio Menu, Projects & Asset Tools
- [x] `StudioMenuSheet.kt` — grouped FILE / CANVAS / APP, 280dp
- [x] `ProjectsSheet.kt` — 320dp 2-col thumbnail grid, metadata, Coral-Orange FAB
- [x] `BrushLibrarySheet.kt` — 280dp presets, dither patterns, save-as-brush
- [x] `TilesetSheet.kt` & `PowerToolsDialogs.kt` — preserve actions, align tokens
- [x] Verify: `assembleDebug`
- [x] Commit: `refactor(ui): phase 3 menu, projects, and asset sheets`

## Phase 4 — AI Assistant, Floating Keyboard, MCP Bridge & Theme Picker
- [x] `AiChatSheet.kt` — 360dp, ref chip, collapsible thinking, tool chips, token readout, Undo/Apply bar, ⌨ toggle chip + read-only composer while keyboard active
- [x] `FloatingMiniKeyboard.kt` (NEW) — floating compact keyboard, pure-Kotlin `applyKey`, `use_in_app_keyboard` pref
- [x] `applyKey` unit test under `app/src/test/java/com/bitnib/studio/ui/` (`FloatingMiniKeyboardTest`)
- [x] `AiSettingsSheet.kt` — provider, Base URL, masked key, model, temperature, connection test (preserve effort + proMode)
- [x] `McpBridgeSheet.kt` — stays in `com.bitnib.studio.ui`, server toggle, status, endpoint copy, live log
- [x] `ThemePickerSheet.kt` — swatch grid + system dark mode toggle (Obsidian / Paper Light via `follow_system_dark`)
- [x] Verify: `assembleDebug testDebugUnitTest --tests com.bitnib.studio.ui.*`
- [x] Commit: `refactor(ui): phase 4 AI, floating keyboard, MCP bridge, and theme picker`

## Phase 5 — Manual, App Update & Import Dialogs
- [x] `ManualSheet.kt` — 300dp, search field, tabbed reference sections (real `BuildConfig.VERSION_NAME` badge)
- [x] `AppUpdateDialog.kt` — 320dp, version/changelog hierarchy, primary action wired to real update state
- [x] `ImportImageDialog.kt` — 320dp, scaling filter, fit mode, quantization, dithering
- [x] Verify: `assembleDebug`
- [x] Commit: `refactor(ui): phase 5 manual, update, and import dialogs`

## Phase 6 — Final Audit
- [x] Full `assembleDebug testDebugUnitTest` (122 tests, 0 failures)
- [x] `git diff --name-only 48337cc..HEAD` confirms zero read-only contract files touched
- [x] Unused imports cleaned (`StudioScreen`, `TopStudioBar`, `TimelineLayersSheet`, `FloatingMiniKeyboard`, `AiChatSheet`); no mockup placeholder text; no todo stubs
- [x] Final checklist update committed

## Notes / Trade-offs
- v0.12.5 floating draggable `View ▾ | Grid ▾ | Symmetry ▾` pill bar was superseded by the spec's consolidated popovers (landscape top bar, portrait context strip); `StudioViewModel.modifiersBarOffset*` remain untouched in the read-only VM.
- `DockedSidePanel` defaults to 220dp and keeps the drag-to-resize grip (clamped 180–320dp) so `setDockedPanelWidth`/`resetDockedPanelWidth` stay wired.
- `DockedTimelinePanel` compact strip is fixed 44dp per spec; expanded height is still draggable/persisted (`timeline_expanded`, `timeline_panel_height_dp`).
- `StudioMenuSheet`/`ProjectsSheet` real-data substitutions: Projects metadata shows real byte size + edited date (no fake dimensions/frame counts); Brush Library pattern tiles run `ditherGradient` against the live sprite palette (no hardcoded stamp presets).
- Import dialog offers only engine-supported modes (Nearest / Bayer 4×4); Floyd–Steinberg is not in `ImageImporter`.
- AI Apply bar: edits are applied live through MCP; `Undo`/`Redo` call `vm.undo()`/`vm.redo()` and `Apply to Canvas` accepts/dismisses the bar.
- `AiSettingsSheet`/`McpBridgeSheet` already met the spec; only the model hint was neutralized and width handling verified.

## On-device audit polish (2026-12-22, `ZP22223LJZ`)
- Restored the v0.12.5 floating `TOOLS` folder at the canvas top-left for landscape (replaces the fixed 56dp rail); cutout-routed rail removed.
- `StudioMenuSheet` now opens as a **left-side drawer sheet** (280dp, full height, scrim dismiss) instead of a bottom sheet — the app menu/settings appear from the left sidebar area; no extra gear icon on the left.
- Portrait bottom stack order: quick swatch strip → selected colour swatch + hex code → `⇄ | DRAW | ERASE | PICK` (swap icon on the same row) + D-pad, tightened vertical gap; top-aligned deck so buttons hug the colour row.
- AI composer (typing box) moved to the top of the chat panel directly under the header/token row, above the message list and attach chips, matching blueprint 05.
- Landscape top bar: canvas readout pill moved to the left group (brand / Undo / Redo / `W×H (x,y)`), `View / Grid / Sym ▾` is a single vertically centred pill (no longer cropped); right group unchanged.
- Bottom sheets (`ProjectsSheet`, `ManualSheet`, `BrushLibrarySheet`, `ColorPickerSheet`, `McpBridgeSheet`, `TilesetSheet`, `TimelineLayersSheet`) now skip the partially-expanded state so content and the coral `New Project` button are fully visible.
- Manual text updated for the ⇄ row placement, modifier popovers, and left-drawer menu.
