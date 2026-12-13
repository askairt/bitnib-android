package com.bitnib.studio.voxel.render

import com.bitnib.studio.voxel.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

/** Shadow map resolution. `OFF` skips the whole depth pass. */
enum class ShadowQuality(val label: String, val resolution: Int) {
    OFF("Off", 0),
    MED("Med", 1024),
    HIGH("High", 2048);

    val isEnabled: Boolean get() = this != OFF

    /** Off -> Med -> High -> Off, for the HUD chip. */
    fun next(): ShadowQuality = entries[(ordinal + 1) % entries.size]
}

/**
 * ShaderMod moods. [CUSTOM] is the state a config lands in once a single toggle
 * is overridden, and is never offered as a chip.
 */
enum class ShaderPreset(
    val label: String,
    val chipLabel: String,
    val mood: String,
    /** Stable snake_case name the MCP `voxel_set_shader` tool uses. */
    val wireName: String
) {
    VANILLA("Vanilla", "Vanilla", "Crisp neutral daylight", "vanilla"),
    BSL_WARM("BSL-Warm", "BSL-Warm", "Golden-hour sun, warm bounce, soft fog", "bsl_warm"),
    NIGHT_EMISSIVE("Night-Emissive", "Night", "Moonlit blue ambient, strong emissive glow", "night_emissive"),
    TOY_CLAY("Toy-Clay", "Clay", "Matte studio key+rim, strong AO", "toy_clay"),
    UNLIT_FAST("Unlit-Fast", "Fast", "Flat albedo + subtle face shading (max FPS)", "unlit_fast"),
    CUSTOM("Custom", "Custom", "Individual overrides", "custom");

    val selectable: Boolean get() = this != CUSTOM

    companion object {
        /** The five presets the sheet offers, in HUD order. */
        val chips: List<ShaderPreset> = entries.filter { it.selectable }

        fun fromWireName(name: String?): ShaderPreset? {
            if (name.isNullOrBlank()) return null
            val clean = name.trim().lowercase().replace('-', '_')
            return entries.firstOrNull { it.wireName == clean || it.name.lowercase() == clean }
        }
    }
}

/**
 * Everything the Phase 3 render pipeline reads for a frame: which passes run,
 * the sun/moon placement, exposure, and the projection mode.
 *
 * The default is the [ShaderPreset.VANILLA] look, so a fresh document matches
 * the Phase 2 appearance as closely as the new PBR pipeline allows.
 */
data class ShaderModConfig(
    val preset: ShaderPreset = ShaderPreset.VANILLA,
    val shadows: ShadowQuality = ShadowQuality.MED,
    val aoEnabled: Boolean = true,
    val aoStrength: Float = 0.65f,
    val bloom: Boolean = false,
    val bloomStrength: Float = 0.6f,
    val waterGlassFx: Boolean = true,
    val skyAndFog: Boolean = true,
    val gridEnabled: Boolean = true,
    val orthographic: Boolean = false,
    val unlit: Boolean = false,
    val rimStrength: Float = 0f,
    val sunElevationDeg: Float = 52f,
    val sunAzimuthDeg: Float = 135f,
    val exposureEv: Float = 0f
) {
    val shadowsEnabled: Boolean get() = shadows.isEnabled && !unlit

    /** Bloom and shadows are pointless in the unlit path, so they fold away. */
    val bloomActive: Boolean get() = bloom && !unlit

    val waterGlassActive: Boolean get() = waterGlassFx && !unlit

    val fogDensity: Float get() = if (skyAndFog && !unlit) ShaderModMath.DEFAULT_FOG_DENSITY else 0f

    fun toneMapEnabled(): Boolean = !unlit

    fun exposureGain(): Float = ShaderModMath.exposureGain(exposureEv)

    /** Unit vector towards the sun (below the horizon at night). */
    fun sunDirection(): Vec3 = ShaderModMath.sunDirection(sunElevationDeg, sunAzimuthDeg)

    /** Unit vector towards whichever body lights the scene: sun by day, moon by night. */
    fun lightDirection(): Vec3 = ShaderModMath.lightDirection(sunElevationDeg, sunAzimuthDeg)

    /** Unit vector the warm/cool fill light arrives from (opposite the key, lifted). */
    fun bounceDirection(): Vec3 = ShaderModMath.bounceDirection(sunElevationDeg, sunAzimuthDeg)

    /**
     * Adopts a preset. Projection and grid are view preferences rather than
     * mood, so they survive a preset switch.
     */
    fun withPreset(next: ShaderPreset): ShaderModConfig {
        val base = ShaderModMath.presetDefaults(next)
        return base.copy(orthographic = orthographic, gridEnabled = gridEnabled)
    }

    fun withShadowQuality(quality: ShadowQuality): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, shadows = quality)

    fun withAo(enabled: Boolean): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, aoEnabled = enabled)

    fun withBloom(enabled: Boolean): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, bloom = enabled)

    fun withWaterGlassFx(enabled: Boolean): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, waterGlassFx = enabled)

    fun withSkyAndFog(enabled: Boolean): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, skyAndFog = enabled)

    fun withUnlit(enabled: Boolean): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, unlit = enabled)

    fun withGrid(enabled: Boolean): ShaderModConfig = copy(gridEnabled = enabled)

    fun withOrthographic(enabled: Boolean): ShaderModConfig = copy(orthographic = enabled)

    fun withSunElevation(degrees: Float): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, sunElevationDeg = degrees.coerceIn(MIN_SUN_ELEVATION, MAX_SUN_ELEVATION))

    fun withSunAzimuth(degrees: Float): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, sunAzimuthDeg = VoxelCamera.wrapDegrees(degrees))

    fun withExposure(ev: Float): ShaderModConfig =
        copy(preset = ShaderPreset.CUSTOM, exposureEv = ev.coerceIn(MIN_EXPOSURE_EV, MAX_EXPOSURE_EV))

    companion object {
        const val MIN_SUN_ELEVATION = -15f
        const val MAX_SUN_ELEVATION = 90f
        const val MIN_EXPOSURE_EV = -3f
        const val MAX_EXPOSURE_EV = 3f
    }
}

/**
 * Orthographic light frustum for the shadow depth pass. [viewProj] is
 * column-major, ready for `glUniformMatrix4fv(transpose = false)`.
 * [snappedX]/[snappedY] are the frustum centre quantised onto the shadow map's
 * texel lattice, in light-space units. Two frames whose inputs differ by less
 * than half a texel must produce identical values, or the shadow edges crawl.
 */
data class ShadowLightSpace(
    val viewProj: FloatArray,
    val texelWorldSize: Float,
    val radius: Float,
    val snappedX: Float,
    val snappedY: Float,
    val center: Vec3,
    val eye: Vec3
)

/**
 * Pure maths behind the ShaderMod. Every function here is deterministic and
 * side-effect free so the look of the sun, the shadow frustum and the sky can
 * be unit tested without a GL context.
 */
object ShaderModMath {

    const val DEFAULT_FOG_DENSITY = 0.0055f

    /** Slack added around the fitted light frustum so the snapped centre never clips. */
    const val SHADOW_MARGIN = 1.08f

    /** How far the light is pulled back, as a multiple of the fitted radius. */
    const val SHADOW_DISTANCE_SCALE = 2.6f

    /** Poisson-free 3x3 PCF kernel width in texels, mirrored by the shader. */
    const val SHADOW_PCF_TEXELS = 1f

    /**
     * Direction towards the sun for an elevation/azimuth pair. Matches the
     * camera's yaw convention: azimuth 0 looks down +Z, 90 down +X.
     */
    fun sunDirection(elevationDeg: Float, azimuthDeg: Float): Vec3 {
        val elevation = Math.toRadians(elevationDeg.toDouble()).toFloat()
        val azimuth = Math.toRadians(azimuthDeg.toDouble()).toFloat()
        val cosElevation = cos(elevation)
        return Vec3(cosElevation * sin(azimuth), sin(elevation), cosElevation * cos(azimuth))
    }

    fun isNight(elevationDeg: Float): Boolean = elevationDeg < 0f

    /**
     * Direction the key light arrives from: the sun while it is up, the moon
     * (its antipode) once the sun has set, so the scene is never lit from below.
     */
    fun lightDirection(elevationDeg: Float, azimuthDeg: Float): Vec3 {
        val sun = sunDirection(elevationDeg, azimuthDeg)
        return if (isNight(elevationDeg)) sun * -1f else sun
    }

    /** Soft fill opposite the key light, lifted off the ground plane. */
    fun bounceDirection(elevationDeg: Float, azimuthDeg: Float): Vec3 {
        val light = lightDirection(elevationDeg, azimuthDeg)
        val horizontal = Vec3(-light.x, 0f, -light.z)
        val blended = horizontal * 0.8f + Vec3(0f, 0.6f, 0f)
        return if (blended.length() < 1e-4f) Vec3(0f, 1f, 0f) else blended.normalized()
    }

    /** Screen-facing exposure multiplier: +1 EV doubles the light. */
    fun exposureGain(exposureEv: Float): Float = 2f.pow(exposureEv.coerceIn(-8f, 8f))

    // ---- Sky & light palette ----------------------------------------------

    /** Keyframe of the sky/ground gradient, sampled by elevation. */
    private class SkyAnchor(
        val elevation: Float,
        val zenith: FloatArray,
        val horizon: FloatArray,
        val ground: FloatArray
    )

    private val SKY_ANCHORS = listOf(
        SkyAnchor(
            -90f,
            floatArrayOf(0.010f, 0.020f, 0.055f),
            floatArrayOf(0.030f, 0.045f, 0.100f),
            floatArrayOf(0.030f, 0.035f, 0.060f)
        ),
        SkyAnchor(
            -14f,
            floatArrayOf(0.014f, 0.026f, 0.065f),
            floatArrayOf(0.038f, 0.055f, 0.115f),
            floatArrayOf(0.035f, 0.040f, 0.065f)
        ),
        SkyAnchor(
            -3f,
            floatArrayOf(0.050f, 0.090f, 0.200f),
            floatArrayOf(0.300f, 0.230f, 0.290f),
            floatArrayOf(0.080f, 0.070f, 0.090f)
        ),
        SkyAnchor(
            8f,
            floatArrayOf(0.200f, 0.320f, 0.600f),
            floatArrayOf(0.950f, 0.580f, 0.300f),
            floatArrayOf(0.240f, 0.170f, 0.120f)
        ),
        SkyAnchor(
            45f,
            floatArrayOf(0.260f, 0.440f, 0.800f),
            floatArrayOf(0.600f, 0.740f, 0.920f),
            floatArrayOf(0.240f, 0.220f, 0.200f)
        ),
        SkyAnchor(
            90f,
            floatArrayOf(0.220f, 0.400f, 0.780f),
            floatArrayOf(0.620f, 0.760f, 0.940f),
            floatArrayOf(0.250f, 0.230f, 0.210f)
        )
    )

    private fun lerp(a: FloatArray, b: FloatArray, t: Float): FloatArray =
        floatArrayOf(
            a[0] + (b[0] - a[0]) * t,
            a[1] + (b[1] - a[1]) * t,
            a[2] + (b[2] - a[2]) * t
        )

    private fun interpolate(elevationDeg: Float, pick: (SkyAnchor) -> FloatArray): FloatArray {
        val elevation = elevationDeg.coerceIn(-90f, 90f)
        for (index in 0 until SKY_ANCHORS.size - 1) {
            val low = SKY_ANCHORS[index]
            val high = SKY_ANCHORS[index + 1]
            if (elevation <= high.elevation) {
                val span = (high.elevation - low.elevation).coerceAtLeast(1e-3f)
                val t = ((elevation - low.elevation) / span).coerceIn(0f, 1f)
                return lerp(pick(low), pick(high), t)
            }
        }
        return pick(SKY_ANCHORS.last())
    }

    fun skyZenith(elevationDeg: Float): FloatArray = interpolate(elevationDeg) { it.zenith }

    fun skyHorizon(elevationDeg: Float): FloatArray = interpolate(elevationDeg) { it.horizon }

    fun groundColor(elevationDeg: Float): FloatArray = interpolate(elevationDeg) { it.ground }

    private val MOONLIGHT = floatArrayOf(0.460f, 0.560f, 0.880f)
    private val NOON_SUN = floatArrayOf(1.000f, 0.970f, 0.900f)
    private val GOLDEN_SUN = floatArrayOf(1.000f, 0.680f, 0.380f)
    private val NOON_BOUNCE = floatArrayOf(0.340f, 0.320f, 0.300f)
    private val GOLDEN_BOUNCE = floatArrayOf(0.520f, 0.310f, 0.170f)
    private val NIGHT_BOUNCE = floatArrayOf(0.090f, 0.120f, 0.230f)

    /** 1 at/below the horizon transition, 0 once the sun is clearly up. */
    fun nightFactor(elevationDeg: Float): Float = smoothstep(-2f, 6f, -elevationDeg)

    /** 1 at/below the golden-hour band, 0 once the sun is high. */
    fun goldenFactor(elevationDeg: Float): Float = 1f - smoothstep(4f, 32f, elevationDeg)

    /**
     * Key light colour, already sRGB: the shader linearises it. Night light is
     * the moon, which is deliberately cool so `Night-Emissive` reads blue
     * against the emissive glows instead of muddy orange.
     */
    fun sunColor(elevationDeg: Float): FloatArray {
        val day = lerp(NOON_SUN, GOLDEN_SUN, goldenFactor(elevationDeg))
        return lerp(day, MOONLIGHT, nightFactor(elevationDeg))
    }

    fun bounceColor(elevationDeg: Float): FloatArray {
        val day = lerp(NOON_BOUNCE, GOLDEN_BOUNCE, goldenFactor(elevationDeg))
        return lerp(day, NIGHT_BOUNCE, nightFactor(elevationDeg))
    }

    /** Colour of the visible sun/moon disc. */
    fun discColor(elevationDeg: Float): FloatArray =
        if (isNight(elevationDeg)) {
            floatArrayOf(0.86f, 0.90f, 0.98f)
        } else {
            sunColor(elevationDeg)
        }

    /** Cosine-radius of the disc: the moon reads smaller than the sun. */
    fun discSize(elevationDeg: Float): Float = if (isNight(elevationDeg)) 0.00022f else 0.00060f

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge1 - edge0 == 0f) return if (value < edge0) 0f else 1f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // ---- Shadow frustum ----------------------------------------------------

    /** Half-diagonal of the volume, which is the radius the light frustum fits. */
    fun boundingRadius(width: Int, height: Int, depth: Int): Float {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val d = depth.coerceAtLeast(1).toFloat()
        return kotlin.math.sqrt(w * w + h * h + d * d) * 0.5f
    }

    fun texelWorldSize(halfExtent: Float, resolution: Int): Float =
        (2f * halfExtent) / resolution.coerceAtLeast(1).toFloat()

    /** Quantises a light-space offset onto the shadow map's texel lattice. */
    fun snapToTexel(value: Float, texelWorldSize: Float): Float {
        if (texelWorldSize <= 1e-6f) return value
        return round(value / texelWorldSize) * texelWorldSize
    }

    /** Column-major `lookAt`, matching `glUniformMatrix4fv(transpose = false)`. */
    fun lookAt(eye: Vec3, center: Vec3, up: Vec3): FloatArray {
        val zAxis = (eye - center).normalized()
        val xAxis = up.cross(zAxis).normalized()
        val yAxis = zAxis.cross(xAxis)
        return floatArrayOf(
            xAxis.x, yAxis.x, zAxis.x, 0f,
            xAxis.y, yAxis.y, zAxis.y, 0f,
            xAxis.z, yAxis.z, zAxis.z, 0f,
            -xAxis.dot(eye), -yAxis.dot(eye), -zAxis.dot(eye), 1f
        )
    }

    /** Column-major orthographic projection. */
    fun orthographic(left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float): FloatArray {
        val width = (right - left).takeIf { abs(it) > 1e-6f } ?: 1e-6f
        val height = (top - bottom).takeIf { abs(it) > 1e-6f } ?: 1e-6f
        val depth = (far - near).takeIf { abs(it) > 1e-6f } ?: 1e-6f
        return floatArrayOf(
            2f / width, 0f, 0f, 0f,
            0f, 2f / height, 0f, 0f,
            0f, 0f, -2f / depth, 0f,
            -(right + left) / width, -(top + bottom) / height, -(far + near) / depth, 1f
        )
    }

    fun translation(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f
    )

    /** Transforms a point by a column-major matrix, ignoring the w divide for affine input. */
    fun transformPoint(matrix: FloatArray, point: Vec3): Vec3 = Vec3(
        matrix[0] * point.x + matrix[4] * point.y + matrix[8] * point.z + matrix[12],
        matrix[1] * point.x + matrix[5] * point.y + matrix[9] * point.z + matrix[13],
        matrix[2] * point.x + matrix[6] * point.y + matrix[10] * point.z + matrix[14]
    )

    /**
     * Fits an orthographic light frustum around a bounding sphere and snaps its
     * centre onto the shadow map's texel lattice.
     *
     * The centre is projected onto the light basis built by [lookAt], quantised
     * there, and rebuilt in world space; the frustum is then centred on the
     * snapped point. Because the window follows the snapped centre, the margin
     * only has to absorb the half-texel snap, and because the snap depends on
     * the volume and the sun - never on the camera - orbiting cannot make the
     * shadow grid crawl.
     */
    fun buildShadowLightSpace(
        center: Vec3,
        radius: Float,
        lightDirection: Vec3,
        resolution: Int
    ): ShadowLightSpace {
        val safeRadius = radius.coerceAtLeast(1f)
        val halfExtent = safeRadius * SHADOW_MARGIN
        val texel = texelWorldSize(halfExtent, resolution)
        val direction = lightDirection.normalized()
        val axis = if (direction.length() < 1e-4f) Vec3(0f, 1f, 0f) else direction
        val up = if (abs(axis.y) > 0.99f) Vec3(0f, 0f, -1f) else Vec3(0f, 1f, 0f)

        // Same basis lookAt uses, so the snapped point lands exactly on the
        // texel grid the shadow map will sample.
        val xAxis = up.cross(axis).normalized()
        val yAxis = axis.cross(xAxis).normalized()
        val snappedX = snapToTexel(center.dot(xAxis), texel)
        val snappedY = snapToTexel(center.dot(yAxis), texel)
        val snappedCenter = xAxis * snappedX + yAxis * snappedY + axis * center.dot(axis)

        val distance = safeRadius * SHADOW_DISTANCE_SCALE
        val eye = snappedCenter + axis * distance
        val view = lookAt(eye, snappedCenter, up)
        val projection = orthographic(
            -halfExtent, halfExtent, -halfExtent, halfExtent, 0.05f, distance + safeRadius * 1.5f
        )
        val viewProj = VoxelCamera.multiply(projection, view)
        return ShadowLightSpace(
            viewProj = viewProj,
            texelWorldSize = texel,
            radius = halfExtent,
            snappedX = snappedX,
            snappedY = snappedY,
            center = snappedCenter,
            eye = eye
        )
    }

    // ---- Turntable ---------------------------------------------------------

    /** Equally spaced yaw for turntable frame [frameIndex] of [frameCount]. */
    fun turntableYawDegrees(startYawDeg: Float, frameIndex: Int, frameCount: Int): Float {
        val count = frameCount.coerceAtLeast(1)
        return VoxelCamera.wrapDegrees(startYawDeg + 360f * frameIndex.toFloat() / count.toFloat())
    }

    /** Whole-turntable duration for a frame count and frame rate. */
    fun turntableDurationMs(frameCount: Int, fps: Int): Long =
        (frameCount.coerceAtLeast(1).toLong() * 1000L) / fps.coerceAtLeast(1).toLong()

    fun frameDurationMs(fps: Int): Int = 1000 / fps.coerceAtLeast(1)

    // ---- Presets -----------------------------------------------------------

    fun presetDefaults(preset: ShaderPreset): ShaderModConfig = when (preset) {
        ShaderPreset.VANILLA -> ShaderModConfig(
            preset = ShaderPreset.VANILLA,
            shadows = ShadowQuality.MED,
            aoEnabled = true,
            aoStrength = 0.65f,
            bloom = false,
            bloomStrength = 0.5f,
            waterGlassFx = true,
            skyAndFog = true,
            sunElevationDeg = 52f,
            sunAzimuthDeg = 135f,
            rimStrength = 0f,
            exposureEv = 0f
        )

        ShaderPreset.BSL_WARM -> ShaderModConfig(
            preset = ShaderPreset.BSL_WARM,
            shadows = ShadowQuality.HIGH,
            aoEnabled = true,
            aoStrength = 0.8f,
            bloom = true,
            bloomStrength = 0.7f,
            waterGlassFx = true,
            skyAndFog = true,
            sunElevationDeg = 9f,
            sunAzimuthDeg = 250f,
            rimStrength = 0.05f,
            exposureEv = 0.15f
        )

        ShaderPreset.NIGHT_EMISSIVE -> ShaderModConfig(
            preset = ShaderPreset.NIGHT_EMISSIVE,
            shadows = ShadowQuality.MED,
            aoEnabled = true,
            aoStrength = 0.7f,
            bloom = true,
            bloomStrength = 1.5f,
            waterGlassFx = true,
            skyAndFog = true,
            sunElevationDeg = -14f,
            sunAzimuthDeg = 300f,
            rimStrength = 0.12f,
            exposureEv = 0.55f
        )

        ShaderPreset.TOY_CLAY -> ShaderModConfig(
            preset = ShaderPreset.TOY_CLAY,
            shadows = ShadowQuality.MED,
            aoEnabled = true,
            aoStrength = 1f,
            bloom = false,
            bloomStrength = 0.4f,
            waterGlassFx = false,
            skyAndFog = false,
            sunElevationDeg = 62f,
            sunAzimuthDeg = 45f,
            rimStrength = 0.5f,
            exposureEv = 0.1f
        )

        ShaderPreset.UNLIT_FAST -> ShaderModConfig(
            preset = ShaderPreset.UNLIT_FAST,
            shadows = ShadowQuality.OFF,
            aoEnabled = false,
            aoStrength = 0f,
            bloom = false,
            bloomStrength = 0f,
            waterGlassFx = false,
            skyAndFog = false,
            sunElevationDeg = 52f,
            sunAzimuthDeg = 135f,
            rimStrength = 0f,
            exposureEv = 0f,
            unlit = true
        )

        ShaderPreset.CUSTOM -> ShaderModConfig(preset = ShaderPreset.CUSTOM)
    }
}
