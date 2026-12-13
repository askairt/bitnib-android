package com.bitnib.studio.voxel.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.storage.StorageExporter
import com.bitnib.studio.ui.ImmersiveDialogEffect
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.engine.VoxelGlbExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Model file exchange: import a MagicaVoxel `.vox`, export the current volume
 * back to `.vox`, or bake the greedy-meshed surface into `.glb` / `.obj` + `.mtl`.
 *
 * Everything goes through Android SAF, so the user picks the destination and no
 * storage permission is needed. Mesh baking and file IO run off the UI thread.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoxelIoSheet(
    vm: VoxelViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val openVoxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Reading .vox\u2026"
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { StorageExporter.readUriBytes(context, uri) }
            val ok = if (bytes == null) false else withContext(Dispatchers.Default) {
                vm.importVox(bytes)
            }
            busy = false
            status = if (ok) {
                "Imported \u00B7 ${vm.info.width}\u00D7${vm.info.height}\u00D7${vm.info.depth}"
            } else {
                "That file is not a readable MagicaVoxel .vox"
            }
        }
    }

    val createVoxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(VOX_MIME)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Building .vox\u2026"
        scope.launch {
            val bytes = withContext(Dispatchers.Default) { vm.exportVoxBytes() }
            val ok = withContext(Dispatchers.IO) {
                runCatching { StorageExporter.writeUriBytes(context, uri, bytes) }.isSuccess
            }
            busy = false
            status = if (ok) "Saved .vox \u00B7 ${bytes.size / 1024} KB" else "Could not save the .vox"
            if (ok) vm.setStatus("Exported .vox (${bytes.size / 1024} KB)")
        }
    }

    val createGlbLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(GLB_MIME)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Meshing .glb\u2026"
        scope.launch {
            val result = withContext(Dispatchers.Default) { vm.exportGlbResult() }
            val ok = withContext(Dispatchers.IO) {
                runCatching { StorageExporter.writeUriBytes(context, uri, result.bytes) }.isSuccess
            }
            busy = false
            status = if (ok) {
                "Saved .glb \u00B7 ${result.triangleCount} tris \u00B7 ${result.materialCount} materials"
            } else {
                "Could not save the .glb"
            }
            if (ok) {
                vm.setStatus("Exported .glb (${result.triangleCount} tris, ${result.byteSizeKb()} KB)")
            }
        }
    }

    var pendingMtl by remember { mutableStateOf<String?>(null) }
    var pendingMtlName by remember { mutableStateOf("bitnib-voxel.mtl") }
    val createMtlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OBJ_MIME)
    ) { uri ->
        val mtl = pendingMtl
        pendingMtl = null
        if (uri != null && mtl != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        StorageExporter.writeUriBytes(context, uri, mtl.toByteArray(Charsets.UTF_8))
                    }
                }
                vm.setStatus("Exported .obj + .mtl")
            }
        }
    }

    val createObjLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OBJ_MIME)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Writing .obj\u2026"
        scope.launch {
            val result = withContext(Dispatchers.Default) { vm.exportObjTexts() }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    StorageExporter.writeUriBytes(context, uri, result.obj.toByteArray(Charsets.UTF_8))
                }.isSuccess
            }
            busy = false
            status = if (ok) "Saved .obj \u00B7 now pick where the .mtl goes" else "Could not save the .obj"
            if (ok) {
                pendingMtl = result.mtl
                pendingMtlName = OBJ_FILE_NAME.replace(".obj", ".mtl")
                createMtlLauncher.launch(pendingMtlName)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Model Files", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        ".vox \u00B7 .glb \u00B7 .obj + .mtl",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = StudioColors.TextMuted
                    )
                }
                HudButton(
                    label = "Done",
                    active = true,
                    onClick = onDismiss,
                    modifier = Modifier.size(width = 72.dp, height = 44.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            Text("MagicaVoxel", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HudButton(
                    label = "Import .vox",
                    active = false,
                    onClick = { openVoxLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
                HudButton(
                    label = "Export .vox",
                    active = false,
                    enabled = !busy,
                    onClick = { createVoxLauncher.launch(VOX_FILE_NAME) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Text("Mesh Export", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HudButton(
                    label = "Export .glb",
                    active = false,
                    enabled = !busy,
                    onClick = { createGlbLauncher.launch(GLB_FILE_NAME) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
                HudButton(
                    label = "Export .obj",
                    active = false,
                    enabled = !busy,
                    onClick = { createObjLauncher.launch(OBJ_FILE_NAME) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Y-up, centred on X/Z, 0.1 m per voxel. .glb carries per-slot PBR " +
                    "materials (metal/rough, emissive, BLEND for glass & water).",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = StudioColors.TextMuted
            )

            status?.let { message ->
                Spacer(Modifier.height(12.dp))
                Text(
                    message,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted
                )
            }

            if (busy) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Working\u2026",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = StudioColors.AccentPrimary
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Imports replace the volume and start a clean Undo history.",
                fontSize = 10.sp,
                color = StudioColors.TextMuted
            )

            // Keeps the last control clear of the bottom-edge system gesture strip.
            Spacer(Modifier.height(72.dp))
        }
    }
}

private fun VoxelGlbExport.byteSizeKb(): Int = bytes.size / 1024

private const val VOX_MIME = "application/octet-stream"
private const val GLB_MIME = "model/gltf-binary"
// text/plain makes DocumentsUI append ".txt" after our ".obj"/".mtl" names, so
// the OBJ pair uses the same extension-agnostic MIME as .vox.
private const val OBJ_MIME = "application/octet-stream"
private const val VOX_FILE_NAME = "bitnib-voxel.vox"
private const val GLB_FILE_NAME = "bitnib-voxel.glb"
private const val OBJ_FILE_NAME = "bitnib-voxel.obj"
