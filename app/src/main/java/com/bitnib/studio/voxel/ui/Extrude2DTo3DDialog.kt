package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.ui.ImmersiveDialogEffect
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.SpriteExtrudeAxis
import com.bitnib.studio.voxel.SpriteExtrudeMode
import com.bitnib.studio.voxel.VoxelGeometry

/**
 * 2D -> 3D bridge. Reads the active Bitnib sprite through [VoxelViewModel] and
 * previews exactly what the import will build before anything is written, so a
 * sprite that does not fit the volume is obvious up front. The commit runs in one
 * native call, which keeps the whole import inside a single Undo step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Extrude2DTo3DDialog(
    vm: VoxelViewModel,
    onDismiss: () -> Unit,
    onImported: () -> Unit = {}
) {
    val sprite = remember { vm.spriteInfo() }
    var mode by remember { mutableStateOf(SpriteExtrudeMode.EXTRUDE) }
    var axis by remember { mutableStateOf(SpriteExtrudeAxis.UPRIGHT_Z) }
    var depth by remember { mutableIntStateOf(4) }
    var sliceThickness by remember { mutableIntStateOf(1) }

    val request = SpriteImportRequest(mode = mode, axis = axis, depth = depth, sliceThickness = sliceThickness)
    val plan = remember(mode, axis, depth, sliceThickness, sprite?.width, sprite?.height, sprite?.frameCount) {
        vm.buildSpriteImportPlan(request)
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
            Text("2D \u2192 3D Sprite", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            if (sprite == null) {
                Text(
                    "No 2D sprite is loaded. Switch to 2D mode, draw or import a sprite, then come back.",
                    fontSize = 12.sp,
                    color = StudioColors.TextMuted
                )
                Spacer(Modifier.height(20.dp))
                return@Column
            }

            Text(
                "${sprite.width}\u00D7${sprite.height} \u00B7 ${sprite.frameCount} frame(s) \u00B7 " +
                    "${sprite.layerCount} layer(s) \u00B7 ${sprite.colorMode}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.TextMuted
            )

            Spacer(Modifier.height(10.dp))
            Text("Mode", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SpriteExtrudeMode.entries.forEach { candidate ->
                    HudButton(
                        label = candidate.label,
                        active = mode == candidate,
                        onClick = { mode = candidate },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Axis", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SpriteExtrudeAxis.entries.forEach { candidate ->
                    HudButton(
                        label = candidate.label,
                        active = axis == candidate,
                        onClick = { axis = candidate },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (axis == SpriteExtrudeAxis.UPRIGHT_Z) {
                    "Stands the art on y = 0 and grows it along Z."
                } else {
                    "Lays the art flat on y = 0 and grows it upward along Y."
                },
                fontSize = 11.sp,
                color = StudioColors.TextMuted
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            if (mode == SpriteExtrudeMode.EXTRUDE) {
                StepperRow(
                    label = "Depth",
                    value = depth,
                    suffix = "voxels",
                    onDelta = { delta ->
                        depth = (depth + delta)
                            .coerceIn(VoxelGeometry.MIN_SPRITE_DEPTH, VoxelGeometry.MAX_SPRITE_DEPTH)
                    }
                )
            } else {
                StepperRow(
                    label = "Slice",
                    value = sliceThickness,
                    suffix = "voxels / frame",
                    onDelta = { delta ->
                        sliceThickness = (sliceThickness + delta).coerceIn(
                            VoxelGeometry.MIN_SLICE_THICKNESS,
                            VoxelGeometry.MAX_SLICE_THICKNESS
                        )
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            val preview = plan
            if (preview == null) {
                Text("Could not read the sprite pixels.", fontSize = 12.sp, color = StudioColors.StatusErr)
            } else {
                Text(
                    "${preview.voxels.size} voxels \u00B7 ${preview.uniqueColors.size} colours",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = if (preview.isEmpty) StudioColors.StatusErr else StudioColors.StatusOk
                )
                if (preview.outOfBounds > 0) {
                    Text(
                        "${preview.outOfBounds} opaque pixels fall outside the " +
                            "${vm.info.width}\u00D7${vm.info.height}\u00D7${vm.info.depth} volume and will be clipped.",
                        fontSize = 11.sp,
                        color = StudioColors.StatusErr
                    )
                }
                Text(
                    "Colours are quantized into the 255-slot voxel palette; the whole import is one Undo step.",
                    fontSize = 11.sp,
                    color = StudioColors.TextMuted
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(
                    label = "Cancel",
                    active = false,
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
                HudButton(
                    label = "Extrude to voxels",
                    active = preview?.isEmpty == false,
                    onClick = {
                        if (vm.importSprite(request)) onImported()
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(2f)
                        .height(48.dp)
                )
            }
            // Keeps the action row clear of the system gesture strip at the
            // bottom edge, which otherwise swallows taps on the primary action.
            Spacer(Modifier.height(ACTION_ROW_BOTTOM_CLEARANCE))
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    suffix: String,
    onDelta: (Int) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.width(52.dp)
        )
        HudButton(
            label = "-",
            active = false,
            onClick = { onDelta(-1) },
            modifier = Modifier.size(44.dp)
        )
        Text(
            "$value $suffix",
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = StudioColors.AccentPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
        )
        HudButton(
            label = "+",
            active = false,
            onClick = { onDelta(1) },
            modifier = Modifier.size(44.dp)
        )
    }
}

/** ~72 dp: far enough above the bottom edge that the gesture strip cannot steal the tap. */
private val ACTION_ROW_BOTTOM_CLEARANCE = 72.dp
