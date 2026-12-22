package com.bitnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bitnib.studio.ai.AiChatViewModel
import com.bitnib.studio.canvas.CanvasTool
import com.bitnib.studio.canvas.PixelCanvasView

@Composable
fun StudioScreen(
    vm: StudioViewModel,
    onOpenAseprite: () -> Unit,
    onSaveAseprite: () -> Unit,
    onImportPngLayer: () -> Unit,
    onImportSpriteSheet: () -> Unit,
    onExportPng: (Int) -> Unit,
    onExportWebp: (Int) -> Unit,
    onExportGif: (Int) -> Unit,
    onExportSpriteSheet: (Int) -> Unit,
    onPickSyncFolder: () -> Unit,
    onPickReferenceImage: () -> Unit,
    onImportPalette: () -> Unit,
    onExportPaletteGpl: () -> Unit,
    onExportTilesetPng: (Int, Boolean) -> Unit,
    onExportTiledJson: (Int, Boolean) -> Unit,
    onStartMcp: (Int, String) -> Unit,
    onStopMcp: () -> Unit
) {
    var canvasViewRef by remember { mutableStateOf<PixelCanvasView?>(null) }
    var nudgeMovesSelection by remember { mutableStateOf(false) }
    var showMcpSheet by remember { mutableStateOf(false) }
    var showAiSidebar by remember { mutableStateOf(false) }
    var showColorSidebar by remember { mutableStateOf(false) }
    var dockedPanelTab by remember { mutableIntStateOf(DOCKED_TAB_PALETTE) }
    val appContext = LocalContext.current
    val aiChatVm = remember { AiChatViewModel() }
    var showProjectsSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showResizeDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var showBrushLibrarySheet by remember { mutableStateOf(false) }
    var showTilesetSheet by remember { mutableStateOf(false) }
    var showPixelTextDialog by remember { mutableStateOf(false) }
    var showDitherGradientDialog by remember { mutableStateOf(false) }
    var showAdjustHsbDialog by remember { mutableStateOf(false) }
    var showDockedPanel by remember { mutableStateOf(true) }
    val effectiveWidthDp = LocalConfiguration.current.screenWidthDp / StudioColors.uiScale
    val isWideWorkspace = effectiveWidthDp >= 600f
    val density = LocalDensity.current
    val barBaseHeight = if (isWideWorkspace) StudioTokens.TopBarLandscapeHeight else StudioTokens.TopBarPortraitHeight
    val cutoutMetrics = rememberCutoutMetrics(topBarContentHeightPx = with(density) { barBaseHeight.roundToPx() })
    val topBarHeightDp = topBarHeight(cutoutMetrics.topInsetPx, density, barBaseHeight)
    val openAiSidebar: () -> Unit = {
        if (isWideWorkspace) {
            showDockedPanel = true
            dockedPanelTab = DOCKED_TAB_AI
        } else {
            showColorSidebar = false
            showAiSidebar = !showAiSidebar
        }
    }
    val openColorStudio: () -> Unit = {
        if (isWideWorkspace) {
            showDockedPanel = true
            dockedPanelTab = DOCKED_TAB_PALETTE
            vm.openColorStudio()
        } else {
            showAiSidebar = false
            showColorSidebar = !showColorSidebar
        }
    }
    var pendingExportTarget by remember { mutableStateOf<ScaledExportTarget?>(null) }
    var lastExportScale by remember { mutableIntStateOf(1) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(StudioColors.current) {
        vm.syncThemeBg(StudioColors.current.bg.toArgb())
    }

    LaunchedEffect(Unit) {
        aiChatVm.initialize(appContext)
        vm.loadLayoutPrefs(appContext)
    }

    // Silent startup update check (respects autoCheckEnabled + 12h cooldown + skipped version).
    LaunchedEffect(Unit) {
        vm.autoCheckForUpdates()
    }

    LaunchedEffect(vm.referenceBitmap) {
        canvasViewRef?.setReferenceBitmap(vm.referenceBitmap)
    }

    LaunchedEffect(vm.selection.active) {
        if (!vm.selection.active) nudgeMovesSelection = false
    }

    LaunchedEffect(vm.statusMessage) {
        val msg = vm.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearStatus()
        }
    }

    // Trigger GL canvas redraw whenever config, spriteInfo, or native revision changes
    LaunchedEffect(vm.canvasConfig, vm.spriteInfo, vm.revision) {
        canvasViewRef?.config = vm.canvasConfig
        canvasViewRef?.requestSyncAndRender()
    }

    LaunchedEffect(vm.spriteInfo.width, vm.spriteInfo.height) {
        canvasViewRef?.fitCanvas()
    }

    Surface(
        color = StudioColors.Bg,
        contentColor = StudioColors.TextPrimary,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Full-bleed Top Bar: Panel background extends up to y = 0 behind the cutout.
            TopStudioBar(
                vm = vm,
                isWideWorkspace = isWideWorkspace,
                showDockedPanel = showDockedPanel,
                cutout = cutoutMetrics,
                onToggleFrames = { vm.toggleTimelinePanel() },
                onToggleDockedPanel = { showDockedPanel = !showDockedPanel },
                onFitCanvas = { canvasViewRef?.fitCanvas() },
                onOpenMcp = { showMcpSheet = true },
                onOpenAiChat = openAiSidebar,
                onOpenMenu = { showMoreMenu = true }
            )

            // Portrait: slim 36dp context strip under the top bar (readout + modifier popovers).
            if (!isWideWorkspace) {
                PortraitContextStrip(
                    vm = vm,
                    onToggleFrames = { vm.toggleTimelinePanel() },
                    onFitCanvas = { canvasViewRef?.fitCanvas() }
                )
            }
            // Collapsible Timeline drawer sits directly under the top bar / context strip.
            if (vm.showTimelinePanel) {
                DockedTimelinePanel(vm = vm)
            }

            // Body below the chrome: full-bleed edge-to-edge in both orientations.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
            // 2c. Reference Trace Image Bar (portrait strip; landscape floats it over the canvas)
            if (!isWideWorkspace && vm.referenceBitmap != null) {
                RefTraceBar(vm = vm)
            }
            // 3. Center Full-Bleed OpenGL ES Canvas.
            // Landscape: 56dp tool rail + workspace column beside the docked sidebar; portrait:
            // canvas spans full width above the below-canvas swatch strip / thumb deck / dock.
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (isWideWorkspace) {
                VerticalToolRail(
                    vm = vm,
                    cutout = cutoutMetrics,
                    onOpenColorPicker = openColorStudio
                )
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            // Landscape selection actions sit in a slim strip above the canvas.
            if (isWideWorkspace && vm.selection.active) {
                SelectionActionBar(vm = vm)
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        PixelCanvasView(
                            context = ctx,
                            onPickColor = { picked -> vm.selectColor(picked) },
                            onUndoGesture = { vm.undo() },
                            onRedoGesture = { vm.redo() },
                            onHoverPixelChanged = { x, y -> vm.updateHover(x, y) }
                        ).also {
                            it.config = vm.canvasConfig
                            it.setReferenceBitmap(vm.referenceBitmap)
                            canvasViewRef = it
                        }
                    },
                    update = { view ->
                        view.config = vm.canvasConfig
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Two-hand Smart Cursor trackpad layer (sits above AndroidView, below floating buttons)
                if (vm.canvasConfig.virtualCursor) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    var maxPointers = 0
                                    var moved = false
                                    var hadDown = false
                                    var stylusActive = false
                                    var lastStylusX = 0f
                                    var lastStylusY = 0f
                                    val downTime = System.currentTimeMillis()
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) {
                                            if (hadDown) {
                                                if (stylusActive) {
                                                    canvasViewRef?.onStylusUp(lastStylusX, lastStylusY)
                                                } else {
                                                    val elapsed = System.currentTimeMillis() - downTime
                                                    if (!moved && elapsed < 260L) {
                                                        if (maxPointers == 2) vm.undo()
                                                        else if (maxPointers >= 3) vm.redo()
                                                    }
                                                }
                                                canvasViewRef?.resetVirtualDragAccum()
                                            } else {
                                                val hoverChange = event.changes.firstOrNull()
                                                val isHoverDevice = hoverChange != null && (
                                                    hoverChange.type == PointerType.Stylus ||
                                                        hoverChange.type == PointerType.Eraser ||
                                                        hoverChange.type == PointerType.Mouse
                                                    )
                                                if (event.type == PointerEventType.Exit) {
                                                    canvasViewRef?.onStylusHoverExit()
                                                } else if (isHoverDevice &&
                                                    (event.type == PointerEventType.Enter || event.type == PointerEventType.Move)
                                                ) {
                                                    canvasViewRef?.onStylusHover(hoverChange!!.position.x, hoverChange.position.y)
                                                }
                                            }
                                            break
                                        }
                                        hadDown = true
                                        maxPointers = maxOf(maxPointers, pressed.size)
                                        if (pressed.size == 1 && maxPointers == 1) {
                                            val ch = pressed[0]
                                            val isStylus = ch.type == PointerType.Stylus || ch.type == PointerType.Eraser
                                            if (isStylus) {
                                                val isEraser = ch.type == PointerType.Eraser
                                                lastStylusX = ch.position.x
                                                lastStylusY = ch.position.y
                                                if (!ch.previousPressed || !stylusActive) {
                                                    stylusActive = true
                                                    canvasViewRef?.onStylusDown(ch.position.x, ch.position.y, isEraser)
                                                } else {
                                                    canvasViewRef?.onStylusMove(ch.position.x, ch.position.y, isEraser)
                                                }
                                                moved = true
                                                ch.consume()
                                            } else {
                                                val delta = ch.position - ch.previousPosition
                                                if (delta.getDistance() > 2f) moved = true
                                                if (ch.pressed && ch.previousPressed) {
                                                    canvasViewRef?.dragVirtualCursorBy(delta.x, delta.y)
                                                }
                                                ch.consume()
                                            }
                                        } else if (pressed.size >= 2) {
                                            if (stylusActive) {
                                                canvasViewRef?.onStylusUp(lastStylusX, lastStylusY)
                                                stylusActive = false
                                            }
                                            val p0 = pressed[0].position
                                            val p1 = pressed[1].position
                                            val centroid = (p0 + p1) * 0.5f
                                            val dist = (p1 - p0).getDistance().coerceAtLeast(1f)
                                            if (pressed[0].previousPressed && pressed[1].previousPressed) {
                                                val prevCentroid = (pressed[0].previousPosition + pressed[1].previousPosition) * 0.5f
                                                val prevDist = (pressed[1].previousPosition - pressed[0].previousPosition).getDistance().coerceAtLeast(1f)
                                                val dPan = centroid - prevCentroid
                                                val scale = dist / prevDist
                                                if (dPan.getDistance() > 4f || kotlin.math.abs(scale - 1f) > 0.02f) {
                                                    moved = true
                                                }
                                                canvasViewRef?.panAndZoomBy(dPan.x, dPan.y, scale)
                                            }
                                            pressed.forEach { it.consume() }
                                        }
                                    }
                                }
                            }
                    )
                }

                // Floating Live Animation Preview (top-right)
                if (vm.showFloatingPreview) {
                    FloatingPreviewCard(
                        revision = vm.revision,
                        onClose = { vm.toggleFloatingPreview() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    )
                }

                // Landscape: compact reference-opacity strip floats at the bottom of the canvas.
                if (isWideWorkspace && vm.referenceBitmap != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .widthIn(max = 300.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
                    ) {
                        RefTraceBar(vm = vm)
                    }
                }

                // Landscape only: floating Draw / D-pad pads in the lower-left & lower-right
                // gutters. Portrait moves the thumb deck below the canvas (zero sprite overlap).
                if (isWideWorkspace && vm.canvasConfig.virtualCursor) {
                    val drawAlign = if (vm.drawButtonsOnLeft) Alignment.BottomStart else Alignment.BottomEnd
                    val arrowAlign = if (vm.drawButtonsOnLeft) Alignment.BottomEnd else Alignment.BottomStart

                    DrawActionPad(
                        drawOnLeft = vm.drawButtonsOnLeft,
                        activeTool = vm.canvasConfig.tool,
                        modifier = Modifier
                            .align(drawAlign)
                            .padding(12.dp),
                        onSwapSide = { vm.toggleDrawButtonsSide() },
                        onDrawDown = { canvasViewRef?.onVirtualActionDown(null) },
                        onDrawUp = { canvasViewRef?.onVirtualActionUp(null) },
                        onEraseDown = { canvasViewRef?.onVirtualActionDown(CanvasTool.ERASER) },
                        onEraseUp = { canvasViewRef?.onVirtualActionUp(CanvasTool.ERASER) },
                        onPickTap = {
                            canvasViewRef?.onVirtualActionDown(CanvasTool.EYEDROPPER)
                            canvasViewRef?.onVirtualActionUp(CanvasTool.EYEDROPPER)
                        }
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(arrowAlign)
                            .padding(12.dp)
                    ) {
                        if (vm.selection.active) {
                            val moveSel = nudgeMovesSelection
                            Text(
                                if (moveSel) "MOVE SEL" else "CURSOR",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (moveSel) StudioColors.AccentMcp else StudioColors.TextMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (moveSel) StudioColors.AccentMcp.copy(alpha = 0.22f)
                                        else StudioColors.Panel.copy(alpha = 0.85f)
                                    )
                                    .border(
                                        1.dp,
                                        if (moveSel) StudioColors.AccentMcp else StudioColors.Border,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable { nudgeMovesSelection = !nudgeMovesSelection }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        ArrowNudgePad(
                            accentBorder = vm.selection.active && nudgeMovesSelection,
                            onNudge = { dx, dy ->
                                if (vm.selection.active && nudgeMovesSelection) {
                                    vm.moveSelection(dx, dy)
                                } else {
                                    canvasViewRef?.nudgeCursor(dx, dy)
                                }
                            }
                        )
                    }
                }

                // Floating Selection Nudge Arrows (Direct Touch mode only; Smart Cursor reuses ArrowNudgePad)
                if (vm.selection.active && !vm.canvasConfig.virtualCursor) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                    ) {
                        Text(
                            "MOVE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = StudioColors.AccentMcp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(StudioColors.Panel.copy(alpha = 0.85f))
                                .border(1.dp, StudioColors.AccentMcp.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                        ArrowNudgePad(
                            accentBorder = true,
                            onNudge = { dx, dy -> vm.moveSelection(dx, dy) }
                        )
                    }
                }

            }

            }

            if (isWideWorkspace && showDockedPanel) {
                DockedSidePanel(
                    vm = vm,
                    chatVm = aiChatVm,
                    selectedTab = dockedPanelTab,
                    onSelectTab = { dockedPanelTab = it },
                    onImportPalette = onImportPalette,
                    onExportPaletteGpl = onExportPaletteGpl,
                    onOpenTimeline = { vm.toggleTimelinePanel() }
                )
            }
            }

            // Portrait bottom stack below the canvas (zero overlap): swatch strip, cursor thumb
            // deck, 56dp tool dock and sheet trigger row.
            if (!isWideWorkspace) {
                if (vm.selection.active) {
                    SelectionActionBar(vm = vm)
                }
                PortraitBottomDeck(
                    vm = vm,
                    nudgeMovesSelection = nudgeMovesSelection,
                    onToggleNudgeMovesSelection = { nudgeMovesSelection = !nudgeMovesSelection },
                    aiActive = showAiSidebar,
                    colorActive = showColorSidebar,
                    onOpenColorPicker = openColorStudio,
                    onOpenTimeline = { vm.toggleTimelinePanel() },
                    onOpenAi = openAiSidebar,
                    onSwapSide = { vm.toggleDrawButtonsSide() },
                    onDrawDown = { canvasViewRef?.onVirtualActionDown(null) },
                    onDrawUp = { canvasViewRef?.onVirtualActionUp(null) },
                    onEraseDown = { canvasViewRef?.onVirtualActionDown(CanvasTool.ERASER) },
                    onEraseUp = { canvasViewRef?.onVirtualActionUp(CanvasTool.ERASER) },
                    onPickTap = {
                        canvasViewRef?.onVirtualActionDown(CanvasTool.EYEDROPPER)
                        canvasViewRef?.onVirtualActionUp(CanvasTool.EYEDROPPER)
                    },
                    onNudge = { dx, dy ->
                        if (vm.selection.active && nudgeMovesSelection) vm.moveSelection(dx, dy)
                        else canvasViewRef?.nudgeCursor(dx, dy)
                    }
                )
            }
            }
        }

        // Portrait: non-blocking right-aligned AI sidebar over the live canvas (no modal scrim).
        if (!isWideWorkspace && showAiSidebar) {
            AiSidebarPanel(
                chatVm = aiChatVm,
                onClose = { showAiSidebar = false },
                onUndo = { vm.undo() },
                onRedo = { vm.redo() },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = topBarHeightDp + StudioTokens.ContextStripHeight)
                    .fillMaxHeight()
                    .width(
                        minOf(StudioTokens.ChatSheetWidth, LocalConfiguration.current.screenWidthDp.dp / StudioColors.uiScale * 0.92f)
                    )
                    .background(StudioColors.Panel)
                    .border(1.dp, StudioColors.Border)
            )
        }

        // Portrait: non-blocking right-aligned Color & Palette Studio overlay (no modal scrim).
        if (!isWideWorkspace && showColorSidebar) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = topBarHeightDp + StudioTokens.ContextStripHeight)
                    .fillMaxHeight()
                    .width(
                        minOf(312.dp, LocalConfiguration.current.screenWidthDp.dp / StudioColors.uiScale * 0.84f)
                    )
                    .background(StudioColors.Panel)
                    .border(1.dp, StudioColors.Border)
            ) {
                ColorStudioContent(
                    vm = vm,
                    onImportPalette = onImportPalette,
                    onExportPaletteGpl = onExportPaletteGpl,
                    onDone = { showColorSidebar = false },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 128.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = StudioColors.PanelElevated,
                contentColor = StudioColors.TextPrimary
            )
        }
        }
    }

    if (showMcpSheet) {
        McpBridgeSheet(
            vm = vm,
            onRequestStartBridge = onStartMcp,
            onStopBridge = onStopMcp,
            onOpenAiChat = {
                showMcpSheet = false
                openAiSidebar()
            },
            onDismiss = { showMcpSheet = false }
        )
    }

    AppUpdateDialog(
        state = vm.updateState,
        currentVersion = vm.currentVersionName,
        autoCheckEnabled = vm.autoCheckUpdates,
        installPermissionNeeded = vm.updatePermissionNeeded,
        onUpdateNow = { vm.startUpdateDownload() },
        onInstall = { vm.installUpdate() },
        onLater = { vm.dismissUpdate() },
        onSkipVersion = { vm.skipUpdateVersion() },
        onRetry = { vm.retryUpdate() },
        onToggleAutoCheck = { vm.updateAutoCheck(it) },
        onDismiss = { vm.dismissUpdate() }
    )


    if (showProjectsSheet) {
        ProjectsSheet(
            vm = vm,
            onLoaded = { canvasViewRef?.fitCanvas() },
            onDismiss = { showProjectsSheet = false },
            onNewSprite = { showNewDialog = true }
        )
    }

    if (showThemeSheet) {
        ThemePickerSheet(
            onThemeChanged = { theme ->
                vm.syncThemeBg(theme.bg.toArgb())
                vm.showStatus("Theme: ${theme.name}")
            },
            onDismiss = { showThemeSheet = false }
        )
    }

    if (showResizeDialog) {
        ResizeCanvasDialog(
            curW = vm.spriteInfo.width,
            curH = vm.spriteInfo.height,
            onResize = { nw, nh, ax, ay ->
                showResizeDialog = false
                vm.resizeCanvas(nw, nh, ax, ay)
                canvasViewRef?.fitCanvas()
            },
            onUpscale2x = {
                showResizeDialog = false
                vm.upscale2xEpx()
                canvasViewRef?.fitCanvas()
            },
            onDismiss = { showResizeDialog = false }
        )
    }

    if (showNewDialog) {
        NewSpriteDialog(
            onCreate = { w, h, indexed ->
                showNewDialog = false
                vm.newSprite(w, h, indexed)
                canvasViewRef?.fitCanvas()
            },
            onDismiss = { showNewDialog = false }
        )
    }

    if (showManualSheet) {
        ManualSheet(onDismiss = { showManualSheet = false })
    }

    if (showBrushLibrarySheet) {
        BrushLibrarySheet(vm = vm, onDismiss = { showBrushLibrarySheet = false })
    }

    if (showTilesetSheet) {
        TilesetSheet(
            vm = vm,
            onExportTilesetPng = onExportTilesetPng,
            onExportTiledJson = onExportTiledJson,
            onDismiss = { showTilesetSheet = false }
        )
    }

    if (showPixelTextDialog) {
        PixelTextDialog(
            initialX = vm.hoverX,
            initialY = vm.hoverY,
            onDrawText = { txt, px, py, scale, spacing ->
                showPixelTextDialog = false
                vm.drawText(px, py, txt, scale, spacing)
            },
            onDismiss = { showPixelTextDialog = false }
        )
    }

    if (showDitherGradientDialog) {
        DitherGradientDialog(
            colorAArgb = vm.canvasConfig.colorArgb,
            paletteHex = vm.spriteInfo.paletteHex,
            selectionActive = vm.selection.active,
            onApply = { colorB, dir, pat ->
                showDitherGradientDialog = false
                vm.ditherGradient(colorB, dir, pat)
            },
            onDismiss = { showDitherGradientDialog = false }
        )
    }

    if (showAdjustHsbDialog) {
        AdjustHsbDialog(
            selectionActive = vm.selection.active,
            onApply = { h, s, v, allF, allL ->
                showAdjustHsbDialog = false
                vm.adjustHsb(h, s, v, allF, allL)
            },
            onDismiss = { showAdjustHsbDialog = false }
        )
    }

    vm.pendingImportPngLayer?.let { img ->
        ImportPngLayerDialog(
            image = img,
            canvasW = vm.spriteInfo.width,
            canvasH = vm.spriteInfo.height,
            onImport = { name, fit, qMode ->
                vm.importPngAsLayer(img, name, fit, qMode)
            },
            onDismiss = { vm.queueImportPngLayer(null) }
        )
    }

    vm.pendingImportSheet?.let { sheetImg ->
        ImportSpriteSheetDialog(
            image = sheetImg,
            onImport = { fw, fh, dur, skip, qMode ->
                vm.importSpriteSheet(sheetImg, fw, fh, dur, skip, qMode)
                canvasViewRef?.fitCanvas()
            },
            onDismiss = { vm.queueImportSheet(null) }
        )
    }

    if (showMoreMenu) {
        StudioMenuSheet(
            onNewSprite = { showNewDialog = true },
            onOpenProjects = { showProjectsSheet = true },
            onOpenAseprite = onOpenAseprite,
            onSaveAseprite = onSaveAseprite,
            onImportPngLayer = onImportPngLayer,
            onImportSpriteSheet = onImportSpriteSheet,
            onPickSyncFolder = onPickSyncFolder,
            onExportPng = { pendingExportTarget = ScaledExportTarget.PNG },
            onExportWebp = { pendingExportTarget = ScaledExportTarget.WEBP },
            onExportGif = { pendingExportTarget = ScaledExportTarget.GIF },
            onExportSpriteSheet = { pendingExportTarget = ScaledExportTarget.SPRITE_SHEET },
            onOpenResize = { showResizeDialog = true },
            onTrimCanvas = { vm.trimCanvas() },
            onOpenPixelText = { showPixelTextDialog = true },
            onOpenDitherGradient = { showDitherGradientDialog = true },
            onOpenAdjustHsb = { showAdjustHsbDialog = true },
            onApplyOutline = { vm.applyOutline(false) },
            onRotSprite45 = { vm.rotSprite45() },
            onOpenBrushLibrary = { showBrushLibrarySheet = true },
            onOpenTileset = { showTilesetSheet = true },
            onPickReferenceImage = onPickReferenceImage,
            onOpenThemes = { showThemeSheet = true },
            onOpenManual = { showManualSheet = true },
            currentVersion = vm.currentVersionName,
            updateAvailable = vm.hasUpdateAvailable,
            autoCheckUpdates = vm.autoCheckUpdates,
            onCheckForUpdates = { vm.checkForUpdatesNow() },
            onToggleAutoCheck = { vm.updateAutoCheck(it) },
            onDismiss = { showMoreMenu = false }
        )
    }

    pendingExportTarget?.let { target ->
        ExportScaleDialog(
            target = target,
            curW = vm.spriteInfo.width,
            curH = vm.spriteInfo.height,
            frameCount = vm.spriteInfo.frameCount,
            initialScale = lastExportScale,
            onExport = { scale ->
                pendingExportTarget = null
                lastExportScale = scale
                when (target) {
                    ScaledExportTarget.PNG -> onExportPng(scale)
                    ScaledExportTarget.WEBP -> onExportWebp(scale)
                    ScaledExportTarget.GIF -> onExportGif(scale)
                    ScaledExportTarget.SPRITE_SHEET -> onExportSpriteSheet(scale)
                }
            },
            onDismiss = { pendingExportTarget = null }
        )
    }
}

@Composable
private fun RefTraceBar(vm: StudioViewModel) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.PanelElevated)
            .padding(horizontal = 10.dp, vertical = 2.dp)
    ) {
        Text("Ref", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioColors.AccentMcp)
        Slider(
            value = vm.canvasConfig.refOpacity,
            onValueChange = { vm.setRefOpacity(it) },
            valueRange = 0.05f..0.9f,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.AccentMcp,
                activeTrackColor = StudioColors.AccentMcp
            ),
            modifier = Modifier.weight(1f).height(30.dp)
        )
        IconButton(onClick = { vm.toggleRefVisible() }, modifier = Modifier.size(28.dp)) {
            Icon(
                if (vm.canvasConfig.refVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = "Toggle Reference",
                tint = StudioColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
        IconButton(onClick = { vm.setReferenceImage(null) }, modifier = Modifier.size(28.dp)) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Clear Reference",
                tint = StudioColors.StatusErr,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
internal fun ImmersiveDialogEffect() {
    val view = LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
    }
}

/**
 * Small pill used for view/mode toggles. Active toggles use a neutral elevated fill + subtle
 * border/text so AccentPrimary stays reserved for the active tool, frame, tab and DRAW action.
 */
@Composable
internal fun QuickTogglePill(
    label: String,
    active: Boolean,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        accent && active -> StudioColors.AccentPrimary.copy(alpha = 0.24f)
        active -> StudioColors.PanelElevated
        else -> StudioColors.Panel
    }
    val borderColor = when {
        accent && active -> StudioColors.AccentPrimary
        active -> StudioColors.TextMuted.copy(alpha = 0.55f)
        else -> StudioColors.Border
    }
    val textColor = when {
        accent && active -> StudioColors.AccentPrimary
        active -> StudioColors.TextPrimary
        else -> StudioColors.TextMuted
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = textColor
        )
    }
}

@Composable
private fun ArrowNudgePad(
    modifier: Modifier = Modifier,
    accentBorder: Boolean = false,
    onNudge: (Int, Int) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.85f))
            .border(
                1.dp,
                if (accentBorder) StudioColors.AccentMcp else StudioColors.Border,
                RoundedCornerShape(10.dp)
            )
            .padding(2.dp)
    ) {
        NudgeBtn(Icons.Default.KeyboardArrowUp) { onNudge(0, -1) }
        Row {
            NudgeBtn(Icons.AutoMirrored.Filled.KeyboardArrowLeft) { onNudge(-1, 0) }
            Spacer(Modifier.width(24.dp))
            NudgeBtn(Icons.AutoMirrored.Filled.KeyboardArrowRight) { onNudge(1, 0) }
        }
        NudgeBtn(Icons.Default.KeyboardArrowDown) { onNudge(0, 1) }
    }
}

@Composable
private fun DrawActionPad(
    drawOnLeft: Boolean,
    activeTool: CanvasTool,
    modifier: Modifier = Modifier,
    onSwapSide: () -> Unit,
    onDrawDown: () -> Unit,
    onDrawUp: () -> Unit,
    onEraseDown: () -> Unit,
    onEraseUp: () -> Unit,
    onPickTap: () -> Unit
) {
    val actionLabel = when (activeTool) {
        CanvasTool.PENCIL -> "DRAW"
        CanvasTool.ERASER -> "ERASE"
        CanvasTool.EYEDROPPER -> "PICK"
        CanvasTool.BUCKET -> "FILL"
        CanvasTool.LINE -> "LINE"
        CanvasTool.RECT -> "RECT"
        CanvasTool.ELLIPSE -> "OVAL"
        CanvasTool.SHADING -> "SHADE"
        CanvasTool.DITHER -> "DITHER"
        CanvasTool.SELECT -> "SELECT"
        CanvasTool.WAND -> "WAND"
        CanvasTool.LASSO -> "LASSO"
        CanvasTool.STAMP -> "STAMP"
    }
    val drawBtn: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StudioColors.AccentPrimary,
            modifier = Modifier.pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onDrawDown()
                        tryAwaitRelease()
                        onDrawUp()
                    }
                )
            }
        ) {
            Text(
                actionLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }

    val eraseBtn: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StudioColors.PanelElevated.copy(alpha = 0.92f),
            modifier = Modifier
                .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            onEraseDown()
                            tryAwaitRelease()
                            onEraseUp()
                        }
                    )
                }
        ) {
            Text(
                "ERASE",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.TextMuted,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
            )
        }
    }

    val pickBtn: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StudioColors.PanelElevated.copy(alpha = 0.92f),
            modifier = Modifier
                .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
                .clickable { onPickTap() }
        ) {
            Text(
                "PICK",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
            )
        }
    }

    val swapBtn: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StudioColors.Panel.copy(alpha = 0.9f),
            modifier = Modifier
                .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
                .clickable { onSwapSide() }
        ) {
            Icon(
                Icons.Default.SwapHoriz,
                contentDescription = "Swap Draw & Arrow Sides",
                tint = StudioColors.AccentMcp,
                modifier = Modifier.padding(8.dp).size(18.dp)
            )
        }
    }

    Column(
        horizontalAlignment = if (drawOnLeft) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        swapBtn()
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (drawOnLeft) {
                drawBtn()
                eraseBtn()
                pickBtn()
            } else {
                pickBtn()
                eraseBtn()
                drawBtn()
            }
        }
    }
}

@Composable
private fun NudgeBtn(icon: ImageVector, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = StudioColors.TextPrimary)
    }
}

/** Bottom-docked, vertically resizable Timeline & Layers panel (Blender-style). */
@Composable
private fun SelectionActionBar(vm: StudioViewModel) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.AccentMcp.copy(alpha = 0.4f))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
        ) {
            Text(
                "SEL ${vm.selection.w}×${vm.selection.h}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.AccentMcp
            )
            QuickTogglePill("Copy", false) { vm.copySelection(switchToStamp = false) }
            if (vm.hasClipboard) {
                QuickTogglePill("Paste", false) { vm.pasteAtCursor() }
            }
            QuickTogglePill("Del", false) { vm.deleteSelection() }
            QuickTogglePill("FlipH", false) { vm.flipSelection(true) }
            QuickTogglePill("FlipV", false) { vm.flipSelection(false) }
            QuickTogglePill("Rot45°", false) { vm.rotSprite45() }
            QuickTogglePill("Crop", false) { vm.cropToSelection() }
            QuickTogglePill("Brush", false) { vm.copySelection(switchToStamp = true) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickTogglePill("+ Layer", false) { vm.promoteSelectionToLayer() }
            QuickTogglePill("Done", true, accent = true) { vm.clearSelection() }
        }
    }
}

/** Portrait bottom stack below the canvas: swatch strip, cursor thumb deck, 56dp tool dock, sheet triggers. */
@Composable
private fun PortraitBottomDeck(
    vm: StudioViewModel,
    nudgeMovesSelection: Boolean,
    onToggleNudgeMovesSelection: () -> Unit,
    aiActive: Boolean,
    colorActive: Boolean,
    onOpenColorPicker: () -> Unit,
    onOpenTimeline: () -> Unit,
    onOpenAi: () -> Unit,
    onSwapSide: () -> Unit,
    onDrawDown: () -> Unit,
    onDrawUp: () -> Unit,
    onEraseDown: () -> Unit,
    onEraseUp: () -> Unit,
    onPickTap: () -> Unit,
    onNudge: (Int, Int) -> Unit
) {
    val paletteColors = remember(vm.spriteInfo.paletteHex) {
        vm.spriteInfo.paletteHex.map { parseHexToArgbInt(it) }
    }
    val hexStr = remember(vm.canvasConfig.colorArgb) {
        "#%06X".format(vm.canvasConfig.colorArgb and 0xFFFFFF)
    }
    val hidePadTools = vm.canvasConfig.virtualCursor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(StudioTokens.FlatOutline, StudioColors.Border)
    ) {
        // Zone 4a: single-row scrollable quick swatch strip + active colour/hex readout.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(vm.canvasConfig.colorArgb))
                    .border(2.dp, StudioColors.TextPrimary, RoundedCornerShape(4.dp))
                    .clickable { onOpenColorPicker() }
            )
            Spacer(Modifier.width(5.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(paletteColors) { argb ->
                    val selected = argb == vm.canvasConfig.colorArgb
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(argb))
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) StudioColors.TextPrimary else StudioColors.Border,
                                RoundedCornerShape(4.dp)
                            )
                            .clickable { vm.selectColor(argb) }
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                hexStr,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = StudioColors.TextMuted,
                maxLines = 1
            )
        }

        // Zone 4b: thumb cursor deck (Smart Cursor only) — DRAW/ERASE/PICK + compact D-pad.
        if (vm.canvasConfig.virtualCursor) {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                DrawActionPad(
                    drawOnLeft = vm.drawButtonsOnLeft,
                    activeTool = vm.canvasConfig.tool,
                    onSwapSide = onSwapSide,
                    onDrawDown = onDrawDown,
                    onDrawUp = onDrawUp,
                    onEraseDown = onEraseDown,
                    onEraseUp = onEraseUp,
                    onPickTap = onPickTap
                )
                Spacer(Modifier.weight(1f))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (vm.selection.active) {
                        val moveSel = nudgeMovesSelection
                        Text(
                            if (moveSel) "MOVE SEL" else "CURSOR",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (moveSel) StudioColors.AccentMcp else StudioColors.TextMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (moveSel) StudioColors.AccentMcp.copy(alpha = 0.22f)
                                    else StudioColors.PanelElevated
                                )
                                .border(
                                    1.dp,
                                    if (moveSel) StudioColors.AccentMcp else StudioColors.Border,
                                    RoundedCornerShape(4.dp)
                                )
                                .clickable { onToggleNudgeMovesSelection() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    ArrowNudgePad(
                        accentBorder = vm.selection.active && nudgeMovesSelection,
                        onNudge = onNudge
                    )
                }
            }
        }

        // Zone 5a: 56dp scrollable horizontal tool dock.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(StudioTokens.BottomDockHeight)
                .border(StudioTokens.FlatOutline, StudioColors.Border)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp)
        ) {
            StudioTools.forEach { spec ->
                // Smart Cursor's thumb deck DRAW / ERASE / PICK pad covers these already.
                if (hidePadTools && spec.tool in SmartCursorPadTools) return@forEach
                val active = vm.canvasConfig.tool == spec.tool
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .width(48.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(StudioTokens.CornerRadius))
                        .background(if (active) StudioColors.AccentPrimary else Color.Transparent)
                        .clickable { vm.selectTool(spec.tool) }
                        .padding(vertical = 3.dp)
                ) {
                    Icon(
                        spec.icon,
                        contentDescription = spec.label,
                        tint = if (active) Color.White else StudioColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        spec.label,
                        fontSize = 9.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) Color.White else StudioColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        // Zone 5b: modal sheet triggers (Palette | L1·F1/1 | AI).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            SheetTriggerTab(
                icon = Icons.Default.Tune,
                label = "Palette",
                active = colorActive,
                onClick = onOpenColorPicker,
                modifier = Modifier.weight(1f)
            )
            SheetTriggerTab(
                icon = Icons.Default.Layers,
                label = "L${vm.spriteInfo.activeLayer + 1}·F${vm.spriteInfo.activeFrame + 1}/${vm.spriteInfo.frameCount}",
                active = vm.showTimelinePanel,
                onClick = onOpenTimeline,
                modifier = Modifier.weight(1f)
            )
            SheetTriggerTab(
                icon = Icons.Default.AutoAwesome,
                label = "AI",
                active = aiActive,
                onClick = onOpenAi,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SheetTriggerTab(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .clickable { onClick() }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                color = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                maxLines = 1
            )
        }
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(StudioColors.AccentMcp)
            )
        }
    }
}

@Composable
private fun NewSpriteDialog(
    onCreate: (Int, Int, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var wText by remember { mutableStateOf("32") }
    var hText by remember { mutableStateOf("32") }
    var indexed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("New Sprite") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(16, 32, 64, 128).forEach { preset ->
                        OutlinedButton(onClick = {
                            wText = preset.toString()
                            hText = preset.toString()
                        }) {
                            Text("${preset}", fontSize = 11.sp)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wText,
                        onValueChange = { wText = it.filter(Char::isDigit) },
                        label = { Text("Width") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hText,
                        onValueChange = { hText = it.filter(Char::isDigit) },
                        label = { Text("Height") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QuickTogglePill(
                        label = if (indexed) "Mode: Indexed" else "Mode: RGBA",
                        active = indexed,
                        onClick = { indexed = !indexed }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val w = wText.toIntOrNull()?.coerceIn(1, 2048) ?: 32
                val h = hText.toIntOrNull()?.coerceIn(1, 2048) ?: 32
                onCreate(w, h, indexed)
            }) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ResizeCanvasDialog(
    curW: Int,
    curH: Int,
    onResize: (Int, Int, Int, Int) -> Unit,
    onUpscale2x: () -> Unit,
    onDismiss: () -> Unit
) {
    var wText by remember(curW) { mutableStateOf(curW.toString()) }
    var hText by remember(curH) { mutableStateOf(curH.toString()) }
    var anchorX by remember { mutableStateOf(0) }
    var anchorY by remember { mutableStateOf(0) }

    val anchorSymbols = listOf(
        listOf("↖", "↑", "↗"),
        listOf("←", "•", "→"),
        listOf("↙", "↓", "↘")
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text("Resize / Upscale") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onUpscale2x,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("2× EPX Pixel-Art Upscale (${curW * 2}×${curH * 2})")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wText,
                        onValueChange = { wText = it.filter(Char::isDigit) },
                        label = { Text("Width") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hText,
                        onValueChange = { hText = it.filter(Char::isDigit) },
                        label = { Text("Height") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Anchor",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = StudioColors.TextMuted
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (ay in -1..1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (ax in -1..1) {
                                    val selected = anchorX == ax && anchorY == ay
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (selected) StudioColors.AccentMcp.copy(alpha = 0.24f)
                                                else StudioColors.PanelElevated
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) StudioColors.AccentMcp else StudioColors.Border,
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                anchorX = ax
                                                anchorY = ay
                                            }
                                    ) {
                                        Text(
                                            anchorSymbols[ay + 1][ax + 1],
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val w = wText.toIntOrNull()?.coerceIn(1, 2048) ?: curW
                val h = hText.toIntOrNull()?.coerceIn(1, 2048) ?: curH
                onResize(w, h, anchorX, anchorY)
            }) {
                Text("Resize")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
