package com.bitnib.studio.voxel.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitnib.studio.ui.StudioColors
import com.bitnib.studio.voxel.CameraPreset
import com.bitnib.studio.voxel.Vec3
import com.bitnib.studio.voxel.render.VoxelCamera
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A cube corner projected into the gizmo's screen space. */
data class GizmoPoint(val x: Float, val y: Float, val depth: Float)

/**
 * Orientation maths for the interactive camera cube.
 *
 * The gizmo is an orthographic replay of the orbit camera: a world point is
 * projected onto the camera's right/up axes, and its distance along the eye
 * direction becomes the depth used for painter's-order shading. Kept free of
 * Compose types so the projection and the preset snapping are unit-testable.
 */
object VoxelCameraCubeMath {
    private val SIGNS = intArrayOf(-1, 1)

    /** Yaw/pitch pairs of the four level shots, with the preset each one means. */
    private val SIDE_PRESETS = listOf(
        0f to CameraPreset.FRONT,
        90f to CameraPreset.RIGHT,
        180f to CameraPreset.BACK,
        270f to CameraPreset.LEFT
    )

    /** Eight corners of a unit cube, indexed by `x<<2 | y<<1 | z`. */
    val CORNERS: List<Vec3> = buildList {
        for (x in SIGNS) {
            for (y in SIGNS) {
                for (z in SIGNS) {
                    add(Vec3(x.toFloat(), y.toFloat(), z.toFloat()))
                }
            }
        }
    }

    /** The twelve cube edges as corner index pairs. */
    val EDGES: List<Pair<Int, Int>> = buildList {
        for (index in CORNERS.indices) {
            for (bit in 0 until 3) {
                val other = index xor (1 shl bit)
                if (index < other) add(index to other)
            }
        }
    }

    /** Angular tolerance when reporting which preset the camera is sitting on. */
    const val AXIS_TOLERANCE_DEG = 22.5f
    /** Tight enough that a level 45 degree orbit reads as "Free", not as Iso. */
    const val POLAR_TOLERANCE_DEG = 15f

    /** Unit vector from the target towards the eye; mirrors `VoxelCamera.orbitDirection`. */
    fun eyeDirection(yawDeg: Float, pitchDeg: Float): Vec3 {
        val yaw = Math.toRadians(yawDeg.toDouble())
        val pitch = Math.toRadians(pitchDeg.toDouble())
        return Vec3(
            (cos(pitch) * sin(yaw)).toFloat(),
            sin(pitch).toFloat(),
            (cos(pitch) * cos(yaw)).toFloat()
        )
    }

    /** Camera-space right axis: the gizmo's horizontal screen direction. */
    fun rightAxis(yawDeg: Float): Vec3 {
        val yaw = Math.toRadians(yawDeg.toDouble())
        return Vec3(cos(yaw).toFloat(), 0f, -sin(yaw).toFloat())
    }

    /** Camera-space up axis: the gizmo's vertical screen direction. */
    fun upAxis(yawDeg: Float, pitchDeg: Float): Vec3 {
        val yaw = Math.toRadians(yawDeg.toDouble())
        val pitch = Math.toRadians(pitchDeg.toDouble())
        val sinPitch = sin(pitch).toFloat()
        return Vec3(
            -sinPitch * sin(yaw).toFloat(),
            cos(pitch).toFloat(),
            -sinPitch * cos(yaw).toFloat()
        )
    }

    fun project(corner: Vec3, yawDeg: Float, pitchDeg: Float): GizmoPoint {
        val right = rightAxis(yawDeg)
        val up = upAxis(yawDeg, pitchDeg)
        return GizmoPoint(
            x = corner.dot(right),
            y = corner.dot(up),
            depth = corner.dot(eyeDirection(yawDeg, pitchDeg))
        )
    }

    fun projectAll(yawDeg: Float, pitchDeg: Float): List<GizmoPoint> =
        CORNERS.map { project(it, yawDeg, pitchDeg) }

    /**
     * Preset the current angles are sitting on, or null while the user is freely
     * orbiting. The exact polar shots win first, then Iso, then the four level
     * shots, because that is the order the eye reads a near-axis view in.
     */
    fun nearestPreset(yawDeg: Float, pitchDeg: Float): CameraPreset? {
        val wrappedYaw = VoxelCamera.wrapDegrees(yawDeg)
        if (abs(pitchDeg - VoxelCamera.MAX_PITCH_DEG) <= 1f) return CameraPreset.TOP
        if (abs(pitchDeg - VoxelCamera.MIN_PITCH_DEG) <= 1f) return CameraPreset.BOTTOM

        val isoYawDelta = angularDelta(wrappedYaw, VoxelCamera.ISO_YAW_DEG)
        if (abs(pitchDeg - VoxelCamera.ISO_PITCH_DEG) <= POLAR_TOLERANCE_DEG &&
            isoYawDelta <= POLAR_TOLERANCE_DEG
        ) {
            return CameraPreset.ISO
        }
        if (abs(pitchDeg) > AXIS_TOLERANCE_DEG) return null

        // Compare absolute deltas: the signed delta of a wrap-around angle is
        // always the most negative one, which would snap every view to Left.
        val nearestSide = SIDE_PRESETS.minByOrNull {
            abs(angularDelta(wrappedYaw, it.first))
        } ?: return null
        return if (abs(angularDelta(wrappedYaw, nearestSide.first)) <= AXIS_TOLERANCE_DEG) {
            nearestSide.second
        } else {
            null
        }
    }

    /** Shortest signed distance between two yaw angles, in degrees. */
    fun angularDelta(fromDeg: Float, toDeg: Float): Float {
        var delta = (toDeg - fromDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }
}

/**
 * Compact orientation gizmo: a wireframe cube that mirrors the live camera and
 * can be dragged to orbit. Tapping it reveals the eight preset shots, so the
 * corner stays a 64 dp square until the user asks for more.
 */
@Composable
fun VoxelCameraCube(
    vm: VoxelViewModel,
    onReticleResync: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val activePreset = vm.cameraPreset
        ?: VoxelCameraCubeMath.nearestPreset(vm.cameraYawDeg, vm.cameraPitchDeg)
    val accent = StudioColors.AccentPrimary
    val ink = StudioColors.TextPrimary

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(StudioColors.Panel.copy(alpha = 0.92f))
                .border(
                    1.dp,
                    if (expanded) StudioColors.AccentPrimary else StudioColors.Border,
                    RoundedCornerShape(10.dp)
                )
                .pointerInput(Unit) {
                    detectTapGestures { expanded = !expanded }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        vm.orientCamera(
                            vm.cameraYawDeg - dragAmount.x * DEGREES_PER_PIXEL,
                            vm.cameraPitchDeg + dragAmount.y * DEGREES_PER_PIXEL
                        )
                        onReticleResync()
                    }
                }
        ) {
            val points = VoxelCameraCubeMath.projectAll(vm.cameraYawDeg, vm.cameraPitchDeg)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(9.dp)
            ) {
                val radius = size.minDimension / 2f
                val centre = Offset(size.width / 2f, size.height / 2f)
                fun screen(point: GizmoPoint) = Offset(
                    centre.x + point.x * radius,
                    centre.y - point.y * radius
                )
                for ((from, to) in VoxelCameraCubeMath.EDGES) {
                    val a = points[from]
                    val b = points[to]
                    // Nearer edges read brighter than the ones behind the cube.
                    val depth = (a.depth + b.depth) / 2f
                    val alpha = (0.35f + 0.5f * ((depth + 1f) / 2f)).coerceIn(0.2f, 0.95f)
                    drawLine(
                        color = accent.copy(alpha = alpha),
                        start = screen(a),
                        end = screen(b),
                        strokeWidth = if (depth > 0f) 2.4f else 1.4f,
                        cap = StrokeCap.Round
                    )
                }
                drawCircle(
                    color = ink.copy(alpha = 0.25f),
                    radius = radius * 0.18f,
                    center = centre,
                    style = Stroke(width = 1.2f)
                )
            }
        }

        Text(
            activePreset?.label ?: "Free",
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            maxLines = 1,
            color = if (vm.cameraPreset != null) StudioColors.AccentPrimary else StudioColors.TextMuted
        )

        if (expanded) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (row in PRESET_ROWS) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (preset in row) {
                            HudButton(
                                label = preset.label,
                                active = activePreset == preset,
                                onClick = {
                                    vm.applyCameraPreset(preset)
                                    onReticleResync()
                                    expanded = false
                                },
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                }
                HudButton(
                    label = "Fit",
                    active = vm.cameraPreset == CameraPreset.FIT,
                    onClick = {
                        vm.fitCamera()
                        onReticleResync()
                        expanded = false
                    },
                    modifier = Modifier.size(width = 88.dp, height = 44.dp)
                )
            }
        }
    }
}

private val PRESET_ROWS = listOf(
    listOf(CameraPreset.ISO, CameraPreset.FRONT, CameraPreset.BACK),
    listOf(CameraPreset.LEFT, CameraPreset.RIGHT, CameraPreset.TOP),
    listOf(CameraPreset.BOTTOM)
)

/** Cube drag sensitivity: a full 64 dp swipe across the gizmo turns ~180 degrees. */
private const val DEGREES_PER_PIXEL = 2.8f
