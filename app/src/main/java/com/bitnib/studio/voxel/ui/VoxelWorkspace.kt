package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.engine.VoxelLiveSession
import com.bitnib.studio.voxel.engine.VoxelNativeEngine
import com.bitnib.studio.voxel.engine.VoxelSnapshotRenderer
import com.bitnib.studio.voxel.engine.VoxelTurntableRenderer
import com.bitnib.studio.voxel.render.VoxelCanvasView

/**
 * Hosts the voxel viewport plus its HUD. Only composed while 3D mode is active,
 * so the GL thread and its VBOs are torn down when the user returns to 2D.
 */
@Composable
fun VoxelWorkspace(
    vm: VoxelViewModel,
    drawButtonsOnLeft: Boolean,
    isWideWorkspace: Boolean,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var canvasView by remember { mutableStateOf<VoxelCanvasView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> canvasView?.onHostResume()
                Lifecycle.Event.ON_PAUSE -> canvasView?.onHostPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            canvasView?.onHostPause()
            canvasView?.detachFromViewModel()
            canvasView = null
        }
    }

    // While the GL surface is up it owns the offscreen render hooks the MCP
    // bridge calls, and it mirrors native revision bumps (including MCP-driven
    // edits) back into the HUD and a redraw request.
    LaunchedEffect(canvasView) {
        val view = canvasView ?: return@LaunchedEffect
        VoxelLiveSession.shaderApplier = { config -> vm.applyShaderConfig(config) }
        // A `voxel_set_shader` call made while 3D was closed only reached the
        // session store, so the re-opened viewport adopts it here.
        val sessionShader = VoxelLiveSession.shaderConfig
        if (sessionShader != vm.shaderMod) vm.applyShaderConfig(sessionShader)
        VoxelLiveSession.snapshotRenderer =
            VoxelSnapshotRenderer { width, height, transparent, yaw, pitch, onPixels ->
                view.renderSnapshotArgbAsync(width, height, transparent, yaw, pitch) { pixels, _, _ ->
                    onPixels(pixels)
                }
            }
        VoxelLiveSession.turntableRenderer =
            VoxelTurntableRenderer { size, frames, transparent, onFrame, onDone ->
                view.renderTurntableAsync(size, frames, transparent, onFrame, onDone)
            }
        try {
            VoxelNativeEngine.revision.collect {
                vm.refreshFromEngine()
                view.queueSync()
            }
        } finally {
            VoxelLiveSession.shaderApplier = null
            VoxelLiveSession.snapshotRenderer = null
            VoxelLiveSession.turntableRenderer = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { context ->
                VoxelCanvasView(context, vm).also { view ->
                    view.setViewportBackgroundArgb(StudioColors.Bg.toArgb())
                    view.setAccentArgb(StudioColors.AccentPrimary.toArgb())
                    view.onHostResume()
                    canvasView = view
                }
            },
            update = { view ->
                view.setViewportBackgroundArgb(StudioColors.Bg.toArgb())
                view.setAccentArgb(StudioColors.AccentPrimary.toArgb())
            },
            modifier = Modifier.fillMaxSize()
        )

        VoxelStudioOverlay(
            vm = vm,
            canvasView = canvasView,
            drawButtonsOnLeft = drawButtonsOnLeft,
            isWideWorkspace = isWideWorkspace,
            onToggleMode = onToggleMode,
            modifier = Modifier.fillMaxSize()
        )
    }
}
