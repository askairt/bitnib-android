package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.BuildConfig

private data class ManualEntry(
    val title: String,
    val detail: String
)

private data class ManualSection(
    val categoryIndex: Int,
    val heading: String,
    val badge: String,
    val entries: List<ManualEntry>
)

private val MANUAL_CATEGORIES = listOf(
    "Touch & Tools",
    "Selection & Float",
    "Layers & Timeline",
    "Color & Canvas",
    "Files & MCP"
)

private val MANUAL_SECTIONS = listOf(
    ManualSection(
        categoryIndex = 0,
        heading = "Two-Hand Smart Cursor & Gestures",
        badge = "CORE",
        entries = listOf(
            ManualEntry("Smart Cursor Mode", "Hold DRAW/SELECT with one thumb while sliding anywhere on the canvas with your other hand to glide the crosshair pixel-by-pixel without finger occlusion."),
            ManualEntry("⇄ Side Swap", "Tap the ⇄ icon on the same row as DRAW / ERASE / PICK (or `Sym ▾ → Draw:L / Draw:R` in the landscape top bar / portrait context strip) to flip DRAW/ERASE/PICK and the 1px D-pad between left and right hands."),
            ManualEntry("Direct Touch Mode", "Tap the crosshair icon in the top bar to switch to direct finger/stylus painting directly on pixels."),
            ManualEntry("Multi-Touch Gestures", "2-finger pinch to zoom and pan • 2-finger quick tap to Undo • 3-finger quick tap to Redo • Fit icon in top bar re-centers the sprite.")
        )
    ),
    ManualSection(
        categoryIndex = 0,
        heading = "All 13 Canvas Tools & Modifiers",
        badge = "TOOLS",
        entries = listOf(
            ManualEntry("Draw / Erase / Pick", "Pixel-perfect single strokes (`PP`), square brush sizes (`1px`, `2px`, `3px`, `5px`), and instant swatch eyedropper (`PICK`)."),
            ManualEntry("Floating TOOLS Folder & Modifier Popovers", "In landscape a compact `TOOLS` folder floats at the canvas' top-left — tap it to drop the full tool grid out to the right and tap again to hide it (`Draw` is always listed; `Erase`/`Pick` live on the Smart Cursor pad). Canvas modifiers live in the top bar's `View / Grid / Sym` popover in landscape, or the `View/Grid` and `Sym` chips in the portrait context strip (`PP`, `Tile`, `3×3`, `Ghost/Onion`, `Grid`, `TGrid`, `SymH`, `SymV`, `Draw:L/R`). The app menu sheet opens as a left-side drawer from the top bar `⋮` button."),
            ManualEntry("Fill / Line / Rect / Oval", "Scanline flood fill (`Fill`), crisp Bresenham lines (`Line`), rectangles (`Rect`), and mid-point ellipses (`Oval`)."),
            ManualEntry("Shade & Dither", "`Shade` steps hues along the palette (`Lighten`/`Darken`), and `Dither` paints an ordered Bayer 4×4 checkerboard pattern."),
            ManualEntry("Select / Wand / Lasso / Stamp", "Rectangular Marquee (`Select`), contiguous color `Wand`, freehand polygon `Lasso`, and copied pixel `Stamp` brush."),
            ManualEntry("Modifier Strip", "Toggle `PP` (L-corner removal), `SymH`, `SymV`, `Tile` (wrap edges for seamless tilesets), `Grid`, and `Frames` (pinned top frame bar).")
        )
    ),
    ManualSection(
        categoryIndex = 0,
        heading = "Stylus & Hardware Keyboard Shortcuts",
        badge = "TABLET",
        entries = listOf(
            ManualEntry("S-Pen / USI Stylus Hover & Direct Draw", "Hovering an active stylus or mouse shows the pixel crosshair preview automatically. Stylus nib draws directly pixel-by-pixel even while Smart Cursor is active for fingers; eraser tip or stylus primary barrel button erases."),
            ManualEntry("Tools & Brush Size", "`B` Pencil • `E` Eraser • `I` Eyedropper • `G` Bucket • `L` Line • `U` Rect • `O` Oval • `M` Select • `W` Wand • `Q` Lasso • `S` Stamp • `[` / `]` Brush Size."),
            ManualEntry("History, Playback & Canvas Toggles", "`Ctrl+Z` Undo • `Ctrl+Y` / `Ctrl+Shift+Z` Redo • `Space` Play/Pause • `,` / `.` Prev/Next Frame • `X` Smart Cursor • `H` / `V` Symmetry • `T` 3×3 Preview • `Esc` Clear Selection.")
        )
    ),
    ManualSection(
        categoryIndex = 1,
        heading = "Non-Destructive Floating Selection",
        badge = "v0.6",
        entries = listOf(
            ManualEntry("Drag Inside Selection", "With Select, Wand, or Lasso active, touch/drag inside any active selection outline (Direct Touch or Smart Cursor) to lift and slide pixels smoothly without erasing pixels underneath."),
            ManualEntry("1px Arrow Nudging", "In Smart Cursor mode, tap the CURSOR / MOVE SEL toggle pill above the arrow D-pad so the same arrows nudge selected pixels 1px at a time (no duplicate pad). In Direct Touch, a compact MOVE pad appears in the bottom-right corner."),
            ManualEntry("FlipH / FlipV / Rot45° (Non-Destructive)", "Flip and RotSprite 45° transforms operate inside the floating buffer and resample cleanly from the original lifted pixels without overwriting nearby artwork."),
            ManualEntry("Copy / Paste / Brush", "Copy lifts into the stamp/clipboard without baking into the background layer. Use Brush to paint with the copied cutout, or Paste at cursor."),
            ManualEntry("+ Layer vs Done vs Undo", "Tap `+ Layer` to promote your moved/rotated pixels onto a brand-new layer above the active layer (zero collision). Tap `Done` (or draw outside) to commit into the current layer in 1 Undo step. 2-finger Undo cancels an uncommitted float back to its origin.")
        )
    ),
    ManualSection(
        categoryIndex = 1,
        heading = "Canvas Crop from Selection",
        badge = "v0.6",
        entries = listOf(
            ManualEntry("Crop Pill", "Tap `Crop` inside the Selection Bar to trim the entire sprite canvas (all frames & layers) down to the exact active selection rectangle in 1 Undo step.")
        )
    ),
    ManualSection(
        categoryIndex = 2,
        heading = "Layer Groups & Hierarchical Timeline",
        badge = "v0.6",
        entries = listOf(
            ManualEntry("+ Group Folders", "Open `Timeline` (bottom-right pill) and tap `+ Group` to create a folder layer with a collapse/expand chevron (`▾` / `▸`)."),
            ManualEntry("Nest & Ungroup", "Select any layer or subgroup and tap `Nest` to place it inside a folder, or `Ungroup` to pull it back to the top level. Deleting a group safely unindents its children."),
            ManualEntry("Visibility & Lock Inheritance", "Toggling a group's eye or lock icon inherits down to all nested children (dimmed icons show inherited state; locked/group rows block accidental strokes)."),
            ManualEntry("Layer Stack Controls", "Adjust layer `Opacity`, `Blend Mode` (`Normal`, `Multiply`, `Screen`, `Overlay`, `Darken`, `Lighten`, `Add`), `Rename`, `Up ↑`, `Down ↓`, `Dup`, `Merge ↓`, and `Delete`.")
        )
    ),
    ManualSection(
        categoryIndex = 2,
        heading = "Track B Cel Matrix, Frames & Tags",
        badge = "TIMELINE",
        entries = listOf(
            ManualEntry("Layer × Frame Cel Matrix", "Tap any cell to jump directly to `(layer, frame)`. Filled dots `●` mark pixel cels, `○` marks empty cels, and link icons show linked cels."),
            ManualEntry("Copy Cel / Paste Cel & Linking", "Use `Copy Cel` and `Paste Cel` for independent unlinked copies, or `Link Prev` / `Unlink` to share cel data across frames."),
            ManualEntry("Frame Reorder & Timing", "Tap `← Move` or `Move →` to reorder frames safely (linked cels auto-normalize to keep the earliest frame as owner), and `-20ms` / `+20ms` to tune per-frame timing."),
            ManualEntry("Animation Tags & Ghost Guide", "Create loop tags (`Forward →`, `Reverse ←`, `Ping-Pong ↔`), tap a tag to scope playback, toggle `Ghost:Off/Prev/Both`, and pin the `Floating Live Preview` (`1x/2x/3x`).")
        )
    ),
    ManualSection(
        categoryIndex = 3,
        heading = "Pro Palette Studio & Extraction",
        badge = "COLOR",
        entries = listOf(
            ManualEntry("RGBA vs Indexed Mode", "Open Color & Palette (tap active swatch) to switch between `RGBA` and `Indexed (256)`. In Indexed mode, `Update Swatch #i` live-recolors every matching pixel across the sprite."),
            ManualEntry("Extract from Sprite & Save Preset", "Tap `Extract from Sprite` to collect all unique opaque colors used in your artwork (sorted by frequency; automatically remaps Indexed cels). Tap `Save Preset` to store palettes persistently alongside Endesga-32, PICO-8, Sweetie-16, and GameBoy-4."),
            ManualEntry("Hue-Shifted Ramps & Replace Color", "Tap `+ Add Ramp to Palette` for a 5-step hue-shifted shadow/highlight ramp, or use `Replace (Cel)` / `Replace (All)` to swap colors globally."),
            ManualEntry("Import / Export Palettes", "Import `.gpl` (GIMP/Aseprite), Lospec `.hex`, and JASC `.pal` files, or export `.gpl` palettes.")
        )
    ),
    ManualSection(
        categoryIndex = 3,
        heading = "9-Point Anchor Resize, EPX, Trim & Themes",
        badge = "CANVAS",
        entries = listOf(
            ManualEntry("9-Point Anchor Resize", "Open `⋮ → Resize / 2× EPX Upscale`, enter target Width × Height, and choose any anchor corner/edge/center (`↖..↘`) before resizing."),
            ManualEntry("2× EPX & Trim Borders", "Use `2× EPX Pixel-Art Upscale` for sharp pixel-art doubling, `Trim Transparent Borders` in `⋮` to auto-trim blank edges, and `Apply 1px Outline` around sprites."),
            ManualEntry("Trace Mode, 12 Themes & UI Scale", "Load a `Reference Image (Trace)` photo with adjustable opacity, pick from 12 light/dark/retro themes, or tune `UI Scale` (`70%–125%`) live inside `⋮ → Theme & UI Scale` without touching system DPI.")
        )
    ),
    ManualSection(
        categoryIndex = 4,
        heading = ".aseprite Format, Exports & Sync",
        badge = "FILES",
        entries = listOf(
            ManualEntry("Native .aseprite Round-Trip", "Open and save real `.ase` / `.aseprite` files with zlib cels, layers, groups, collapsed flags, locks, linked cels, palettes, tags, and lossless unknown chunks."),
            ManualEntry("Import PNG Layer & Sprite Sheet", "Use `⋮ → Import PNG Layer` to add any PNG onto a new layer (with `Fit Canvas` / `Keep 1:1`), or `⋮ → Import Sheet` to slice a PNG sprite sheet grid into frames—both supporting `Original`, `Nearest`, and `Bayer 4×4` palette quantization."),
            ManualEntry("Edge-to-Edge Cutout-Aware Top Bar", "The slim `44dp` top bar runs full-bleed up behind the camera punch-hole/notch. Portrait splits its controls cleanly around a centered camera rect; landscape keeps controls inset from side cutouts while the canvas spans edge-to-edge. Left: `Bitnib`, Undo/Redo (+ Fit/Cursor in landscape); right: `Frames ▾`, sidebar/preview toggles, `● MCP` pill and `⋮` menu."),
            ManualEntry("Resizable 4-Tab Sidebar", "On tablets and landscape phones (`≥ 600dp` wide) the right sidebar hosts `Palette`, `Layers`, `Preview` and `AI` tabs beside the live canvas. Tap the swatch or `Studio` to open the full Color & Palette Studio inline; the AI tab hosts chat + settings inline; the Layers tab hosts the full cel matrix + layer operations. Drag the left-edge grip pill to resize the sidebar (double-tap resets), and the layout width is remembered across restarts."),
            ManualEntry("Blender-Style Bottom Timeline Dock", "Toggle `Frames ▾` in the top bar to open a workspace-width Timeline dock below the canvas (the sidebar stays full height). It opens as a compact strip (header, frame chips, active-layer controls); drag the top grip pill taller than `208dp` to expand the full cel matrix, double-tap to reset height, or tap `⌄` to collapse."),
            ManualEntry("Exports & Projects", "Export crisp `1×–8×` `PNG`, `WebP`, `Animated GIF` (GIF89a), `Sprite Sheet PNG + JSON`, and `Tileset + Tiled .tmj`. Projects autosave locally (`Projects & Auto`)."),
            ManualEntry("Shared Sync Folder", "Bind a SAF folder (`Set Shared Sync Folder`) so Termux scripts and desktop workflows can access synced exports.")
        )
    ),
    ManualSection(
        categoryIndex = 4,
        heading = "On-Device Termux MCP Bridge (50 Tools)",
        badge = "MCP",
        entries = listOf(
            ManualEntry("Local Streamable HTTP Server", "Tap the `MCP` pill in the top bar and hit Start to run a `127.0.0.1:38421` MCP (`2025-03-26`) endpoint with Bearer auth — no root, ADB, or PC required for Termux agents."),
            ManualEntry("Fast AI Drawing & Inspection", "Includes `get_sprite_info`, `get_cel_grid`, `draw_grid` (1-call ASCII pixel art), `draw_image`, `render_preview`, `export_gif`, and `export_sprite_sheet`."),
            ManualEntry("Full Engine Control (50 Tools)", "Includes selection (`set_selection`, `magic_wand_select`, `lasso_select`, `flip_selection`, `crop_to_selection`), layers/groups (`add_group_layer`, `set_layer_parent`, `set_layer_collapsed`), frames/cels (`move_frame`, `copy_cel`, `link_cel`), and palettes (`extract_palette_from_sprite`, `convert_color_mode`, `update_palette_entry`).")
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualSheet(onDismiss: () -> Unit) {
    var selectedCategory by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }

    val query = searchQuery.trim()
    val visibleSections = remember(selectedCategory, query) {
        if (query.isNotEmpty()) {
            MANUAL_SECTIONS.mapNotNull { sec ->
                val hits = sec.entries.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.detail.contains(query, ignoreCase = true) ||
                        sec.heading.contains(query, ignoreCase = true)
                }
                if (hits.isEmpty()) null else sec.copy(entries = hits)
            }
        } else {
            MANUAL_SECTIONS.filter { it.categoryIndex == selectedCategory }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .width(StudioTokens.ManualSheetWidth)
                .heightIn(max = 620.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = StudioColors.AccentMcp,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Bitnib User Manual", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                Text(
                    "v${BuildConfig.VERSION_NAME}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = StudioColors.AccentMcp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(StudioColors.AccentMcp.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search documentation...", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            // Tabbed reference sections with active accent underline.
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                MANUAL_CATEGORIES.forEachIndexed { idx, label ->
                    val active = query.isEmpty() && selectedCategory == idx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                searchQuery = ""
                                selectedCategory = idx
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(2.dp)
                                .background(if (active) StudioColors.AccentMcp else androidx.compose.ui.graphics.Color.Transparent)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(8.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                if (visibleSections.isEmpty()) {
                    Text(
                        "No manual entries matched \"$query\".",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    visibleSections.forEach { sec ->
                        ManualCard(section = sec)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
        }
    }
}

@Composable
private fun ManualCard(section: ManualSection) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                section.heading,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = StudioColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                section.badge,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.AccentPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioColors.AccentPrimary.copy(alpha = 0.16f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        section.entries.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    entry.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StudioColors.AccentMcp
                )
                Text(
                    entry.detail,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = StudioColors.TextMuted
                )
            }
        }
    }
}
