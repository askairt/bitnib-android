package com.bitnib.studio.voxel.render

import android.opengl.GLES30
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Every GLSL ES 3.0 source the voxel viewport uses, plus the small program
 * wrapper that caches uniform locations.
 *
 * The pass structure these sources implement is:
 * 1. shadow depth pass (depth-only FBO, orthographic sun),
 * 2. main opaque Cook-Torrance GGX PBR pass,
 * 3. translucent glass/water FX pass,
 * 4. bright-pass, separable blur and ACES composite to the destination FBO.
 */
internal object VoxelShaders {

    /** Palette LUT is 256 x 3: colour, PBR params, material type. */
    const val LUT_ROW_COLOR = 0.16666667f
    const val LUT_ROW_PARAMS = 0.5f
    const val LUT_ROW_TYPE = 0.83333333f

    const val POST_VERTEX = """#version 300 es
out vec2 vUv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
"""

    const val SKY_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform highp vec3 uForward;
uniform highp vec3 uRight;
uniform highp vec3 uUp;
uniform float uTanHalfFov;
uniform float uAspect;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uGroundColor;
uniform vec3 uDiscDir;
uniform vec3 uDiscColor;
uniform float uDiscSize;
out vec4 fragColor;
void main() {
    vec2 ndc = vUv * 2.0 - 1.0;
    vec3 dir = normalize(uForward + uRight * (ndc.x * uAspect * uTanHalfFov) + uUp * (ndc.y * uTanHalfFov));
    vec3 zenith = pow(max(uZenithColor, vec3(0.0)), vec3(2.2));
    vec3 horizon = pow(max(uHorizonColor, vec3(0.0)), vec3(2.2));
    vec3 ground = pow(max(uGroundColor, vec3(0.0)), vec3(2.2));
    float h = clamp(dir.y, -1.0, 1.0);
    vec3 sky = mix(horizon, zenith, pow(clamp(h, 0.0, 1.0), 0.55));
    if (h < 0.0) sky = mix(horizon, ground, clamp(-h * 2.2, 0.0, 1.0));
    vec3 discVec = normalize(uDiscDir);
    float alignment = max(dot(dir, discVec), 0.0);
    float disc = smoothstep(1.0 - uDiscSize * 1.6, 1.0 - uDiscSize * 0.5, alignment);
    float glow = pow(alignment, 28.0) * 0.4 + pow(alignment, 6.0) * 0.06;
    vec3 discLinear = pow(max(uDiscColor, vec3(0.0)), vec3(2.2));
    fragColor = vec4(sky + discLinear * (disc * 2.4 + glow), 1.0);
}
"""

    const val SHADOW_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uLightViewProj;
void main() {
    gl_Position = uLightViewProj * vec4(aPos, 1.0);
}
"""

    const val SHADOW_FRAGMENT = """#version 300 es
precision mediump float;
void main() {
}
"""

    const val VOXEL_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in float aAttr;
uniform mat4 uViewProj;
uniform mat4 uLightViewProj;
out highp vec3 vWorldPos;
out vec3 vNormal;
out float vAo;
out highp vec3 vShadowCoord;
flat out int vSlot;
void main() {
    int attr = floatBitsToInt(aAttr);
    int slot = attr & 0xFF;
    int ao = (attr >> 8) & 0x3;
    int face = (attr >> 10) & 0x7;
    vec3 n = vec3(0.0, 1.0, 0.0);
    if (face == 0) n = vec3(1.0, 0.0, 0.0);
    else if (face == 1) n = vec3(-1.0, 0.0, 0.0);
    else if (face == 2) n = vec3(0.0, 1.0, 0.0);
    else if (face == 3) n = vec3(0.0, -1.0, 0.0);
    else if (face == 4) n = vec3(0.0, 0.0, 1.0);
    else if (face == 5) n = vec3(0.0, 0.0, -1.0);
    vNormal = n;
    vAo = float(ao) / 3.0;
    vSlot = slot;
    vWorldPos = aPos;
    vShadowCoord = (uLightViewProj * vec4(aPos, 1.0)).xyz;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    /** Shared PBR body for the opaque and translucent passes. */
    private const val PBR_COMMON = """
const float PI = 3.14159265359;
const float LUT_ROW_COLOR = 0.16666667;
const float LUT_ROW_PARAMS = 0.5;
const float LUT_ROW_TYPE = 0.83333333;

float ggxDistribution(float ndh, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float d = ndh * ndh * (a2 - 1.0) + 1.0;
    return a2 / max(PI * d * d, 1e-5);
}

float ggxGeometry(float ndv, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return ndv / max(ndv * (1.0 - k) + k, 1e-5);
}

vec3 fresnelSchlick(float cosTheta, vec3 f0) {
    return f0 + (1.0 - f0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

float sampleShadow(float ndl) {
    if (uShadowEnabled < 0.5) return 1.0;
    if (vShadowCoord.x < 0.0 || vShadowCoord.x > 1.0 ||
        vShadowCoord.y < 0.0 || vShadowCoord.y > 1.0 || vShadowCoord.z > 1.0) return 1.0;
    float bias = max(uShadowBias * (1.0 - ndl), uShadowBias * 0.3);
    float sum = 0.0;
    for (int y = -1; y <= 1; ++y) {
        for (int x = -1; x <= 1; ++x) {
            vec2 offset = vec2(float(x), float(y)) * uShadowTexel;
            float depth = texture(uShadowMap, vShadowCoord.xy + offset).r;
            sum += (vShadowCoord.z - bias) <= depth ? 1.0 : 0.0;
        }
    }
    float shadow = sum / 9.0;
    float dist = length(vWorldPos - uShadowCenter);
    return mix(1.0, shadow, 1.0 - smoothstep(uShadowRadius * 0.8, uShadowRadius * 1.25, dist));
}
"""

    private const val PBR_UNIFORMS = """
uniform sampler2D uPalette;
uniform highp vec3 uCameraPos;
uniform highp vec3 uSunDir;
uniform highp vec3 uSunColor;
uniform highp vec3 uSkyColor;
uniform highp vec3 uGroundColor;
uniform highp vec3 uBounceColor;
uniform highp vec3 uBounceDir;
uniform highp vec3 uFogColor;
uniform float uFogDensity;
uniform float uAoEnabled;
uniform float uAoStrength;
uniform float uUnlit;
uniform float uRimStrength;
uniform float uEmissionBoost;
uniform float uShadowEnabled;
uniform float uShadowTexel;
uniform float uShadowBias;
uniform highp vec3 uShadowCenter;
uniform float uShadowRadius;
uniform float uTime;
uniform sampler2D uShadowMap;
"""

    const val VOXEL_FRAGMENT = """#version 300 es
precision highp float;
precision highp sampler2D;
in highp vec3 vWorldPos;
in vec3 vNormal;
in float vAo;
in highp vec3 vShadowCoord;
flat in int vSlot;
$PBR_UNIFORMS
out vec4 fragColor;
$PBR_COMMON

void main() {
    float u = (float(vSlot) + 0.5) / 256.0;
    vec3 albedo = pow(max(texture(uPalette, vec2(u, LUT_ROW_COLOR)).rgb, vec3(0.0)), vec3(2.2));
    vec4 params = texture(uPalette, vec2(u, LUT_ROW_PARAMS));
    float opacity = params.a;
    if (opacity < 0.01) discard;
    float roughness = clamp(params.r, 0.045, 1.0);
    float metallic = clamp(params.g, 0.0, 1.0);
    float emission = params.b;

    vec3 N = normalize(vNormal);
    float aoFloor = mix(0.62, 0.30, clamp(uAoStrength, 0.0, 1.0));
    float ao = mix(1.0, mix(aoFloor, 1.0, clamp(vAo, 0.0, 1.0)), uAoEnabled);

    vec3 result;
    if (uUnlit > 0.5) {
        float faceShade = 0.80 + 0.14 * max(N.y, 0.0) +
            0.06 * max(dot(N, normalize(vec3(0.45, 0.72, 0.52))), 0.0);
        result = albedo * faceShade * ao;
    } else {
        vec3 V = normalize(uCameraPos - vWorldPos);
        vec3 L = normalize(uSunDir);
        vec3 H = normalize(L + V);
        float ndl = max(dot(N, L), 0.0);
        float ndv = max(dot(N, V), 1e-4);
        float ndh = max(dot(N, H), 0.0);
        float vdh = max(dot(V, H), 0.0);
        vec3 f0 = mix(vec3(0.04), albedo, metallic);
        vec3 f = fresnelSchlick(vdh, f0);
        float distribution = ggxDistribution(ndh, roughness);
        float geometry = ggxGeometry(ndv, roughness) * ggxGeometry(max(ndl, 1e-4), roughness);
        vec3 specular = (distribution * geometry * f) / max(4.0 * ndv * ndl, 1e-3);
        vec3 kd = (vec3(1.0) - f) * (1.0 - metallic);
        float shadow = sampleShadow(ndl);
        vec3 sunLinear = pow(max(uSunColor, vec3(0.0)), vec3(2.2));
        vec3 direct = (kd * albedo / PI + specular) * sunLinear * ndl * shadow;

        vec3 skyLinear = pow(max(uSkyColor, vec3(0.0)), vec3(2.2));
        vec3 groundLinear = pow(max(uGroundColor, vec3(0.0)), vec3(2.2));
        vec3 irradiance = mix(groundLinear, skyLinear, N.y * 0.5 + 0.5);
        vec3 ambientDiffuse = albedo * irradiance * (1.0 - metallic) * 1.15;
        vec3 ambientSpecular = f0 * irradiance * (1.0 - roughness) * 0.28;

        vec3 bounceLinear = pow(max(uBounceColor, vec3(0.0)), vec3(2.2));
        float bounceTerm = 0.30 + 0.70 * max(dot(N, normalize(uBounceDir)), 0.0);
        float rim = pow(clamp(1.0 - ndv, 0.0, 1.0), 3.0) * uRimStrength *
            (0.25 + 0.75 * max(N.y * 0.5 + 0.5, 0.0));
        vec3 emissive = albedo * emission * uEmissionBoost;

        result = direct + (ambientDiffuse + ambientSpecular) * ao +
            bounceLinear * bounceTerm * ao * (1.0 - metallic) + vec3(rim) + emissive;
    }

    if (uFogDensity > 0.0) {
        float dist = length(uCameraPos - vWorldPos);
        float fogAmount = 1.0 - exp(-pow(dist * uFogDensity, 2.0));
        result = mix(result, pow(max(uFogColor, vec3(0.0)), vec3(2.2)), clamp(fogAmount, 0.0, 0.92));
    }
    fragColor = vec4(result, opacity);
}
"""

    const val TRANSLUCENT_FRAGMENT = """#version 300 es
precision highp float;
precision highp sampler2D;
in highp vec3 vWorldPos;
in vec3 vNormal;
in float vAo;
in highp vec3 vShadowCoord;
flat in int vSlot;
$PBR_UNIFORMS
out vec4 fragColor;
$PBR_COMMON

void main() {
    float u = (float(vSlot) + 0.5) / 256.0;
    vec3 albedo = pow(max(texture(uPalette, vec2(u, LUT_ROW_COLOR)).rgb, vec3(0.0)), vec3(2.2));
    vec4 params = texture(uPalette, vec2(u, LUT_ROW_PARAMS));
    float materialType = floor(texture(uPalette, vec2(u, LUT_ROW_TYPE)).r * 255.0 + 0.5);
    float opacity = params.a;
    if (opacity < 0.02) discard;
    float roughness = clamp(params.r, 0.02, 0.45);

    vec3 N = normalize(vNormal);
    if (materialType > 2.5 && materialType < 3.5) {
        // WATER: a light time-driven normal ripple reads as a moving surface.
        vec3 ripple = vec3(
            sin(vWorldPos.x * 1.7 + uTime * 2.1) + 0.5 * sin(vWorldPos.x * 3.3 - uTime * 1.4),
            0.0,
            cos(vWorldPos.z * 1.9 + uTime * 2.6) + 0.5 * cos(vWorldPos.z * 3.1 + uTime * 1.9)
        );
        N = normalize(N + ripple * 0.11);
    }

    vec3 V = normalize(uCameraPos - vWorldPos);
    vec3 L = normalize(uSunDir);
    vec3 H = normalize(L + V);
    float ndv = max(dot(N, V), 1e-4);
    float ndl = max(dot(N, L), 0.0);
    float ndh = max(dot(N, H), 0.0);
    vec3 f0 = vec3(0.04);
    float fresnel = fresnelSchlick(ndv, f0).r;
    float shadow = sampleShadow(ndl);

    vec3 skyLinear = pow(max(uSkyColor, vec3(0.0)), vec3(2.2));
    vec3 groundLinear = pow(max(uGroundColor, vec3(0.0)), vec3(2.2));
    vec3 R = reflect(-V, N);
    vec3 reflection = mix(groundLinear, skyLinear, clamp(R.y * 0.5 + 0.5, 0.0, 1.0));

    vec3 sunLinear = pow(max(uSunColor, vec3(0.0)), vec3(2.2));
    vec3 tint = albedo * (sunLinear * ndl * 0.45 * shadow + mix(groundLinear, skyLinear, N.y * 0.5 + 0.5) * 0.55);
    float glint = pow(ndh, mix(420.0, 24.0, roughness)) * (1.0 - roughness);
    vec3 color = tint + reflection * fresnel * 1.25 + sunLinear * glint * shadow * 2.2;
    color *= 1.0 - fresnel * 0.35;

    if (uFogDensity > 0.0) {
        float dist = length(uCameraPos - vWorldPos);
        float fogAmount = 1.0 - exp(-pow(dist * uFogDensity, 2.0));
        color = mix(color, pow(max(uFogColor, vec3(0.0)), vec3(2.2)), clamp(fogAmount, 0.0, 0.85));
    }
    float alpha = clamp(opacity + fresnel * 0.5, 0.06, 0.97);
    fragColor = vec4(color, alpha);
}
"""

    const val BRIGHT_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform float uThreshold;
uniform float uKnee;
out vec4 fragColor;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    float l = max(max(c.r, c.g), c.b);
    float soft = clamp(l - uThreshold + uKnee, 0.0, 2.0 * uKnee);
    soft = soft * soft / (4.0 * uKnee + 1e-4);
    float contribution = max(soft, l - uThreshold) / max(l, 1e-4);
    fragColor = vec4(c * contribution, 1.0);
}
"""

    const val BLUR_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSource;
uniform vec2 uStep;
out vec4 fragColor;
void main() {
    vec3 sum = texture(uSource, vUv).rgb * 0.227027;
    sum += texture(uSource, vUv + uStep * 1.0).rgb * 0.1945946;
    sum += texture(uSource, vUv - uStep * 1.0).rgb * 0.1945946;
    sum += texture(uSource, vUv + uStep * 2.0).rgb * 0.1216216;
    sum += texture(uSource, vUv - uStep * 2.0).rgb * 0.1216216;
    sum += texture(uSource, vUv + uStep * 3.0).rgb * 0.0540540;
    sum += texture(uSource, vUv - uStep * 3.0).rgb * 0.0540540;
    sum += texture(uSource, vUv + uStep * 4.0).rgb * 0.0162162;
    sum += texture(uSource, vUv - uStep * 4.0).rgb * 0.0162162;
    fragColor = vec4(sum, 1.0);
}
"""

    const val COMPOSITE_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform sampler2D uBloom;
uniform float uBloomStrength;
uniform float uExposure;
uniform float uToneMap;
out vec4 fragColor;
vec3 acesFilm(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}
void main() {
    vec4 scene = texture(uScene, vUv);
    vec3 color = scene.rgb * uExposure + texture(uBloom, vUv).rgb * uBloomStrength;
    if (uToneMap > 0.5) color = acesFilm(color);
    color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));
    fragColor = vec4(color, scene.a);
}
"""

    const val LINE_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
uniform mat4 uViewProj;
out vec4 vColor;
void main() {
    vColor = aColor;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    /** Overlay colours arrive as sRGB bytes, so decode them for the linear scene buffer. */
    const val LINE_FRAGMENT = """#version 300 es
precision mediump float;
in vec4 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(pow(max(vColor.rgb, vec3(0.0)), vec3(2.2)), vColor.a);
}
"""

    const val FLAT_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
void main() {
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val FLAT_FRAGMENT = """#version 300 es
precision mediump float;
uniform vec4 uColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(pow(max(uColor.rgb, vec3(0.0)), vec3(2.2)), uColor.a);
}
"""
}

/**
 * One linked program with a uniform-location cache. Locations are only resolved
 * on the GL thread, and never for a name the compiler dropped.
 */
internal class GlProgram(val id: Int, val tag: String) {
    private val locations = HashMap<String, Int>()

    fun use() {
        GLES30.glUseProgram(id)
    }

    fun location(name: String): Int = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun uniform1f(name: String, value: Float) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform1f(slot, value)
    }

    fun uniform1i(name: String, value: Int) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform1i(slot, value)
    }

    fun uniform2f(name: String, x: Float, y: Float) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform2f(slot, x, y)
    }

    fun uniform3f(name: String, value: FloatArray) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform3f(slot, value[0], value[1], value[2])
    }

    fun uniform3f(name: String, x: Float, y: Float, z: Float) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform3f(slot, x, y, z)
    }

    fun uniform4f(name: String, value: FloatArray) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniform4f(slot, value[0], value[1], value[2], value[3])
    }

    fun uniformMatrix4(name: String, value: FloatArray) {
        val slot = location(name)
        if (slot >= 0) GLES30.glUniformMatrix4fv(slot, 1, false, value, 0)
    }

    fun release() {
        if (id != 0) GLES30.glDeleteProgram(id)
        locations.clear()
    }

    companion object {
        /** Compiles and links a pair, throwing with the driver log on failure. */
        fun build(tag: String, vertexSource: String, fragmentSource: String): GlProgram {
            val vertexShader = compileShader(tag, GLES30.GL_VERTEX_SHADER, vertexSource)
            val fragmentShader = compileShader(tag, GLES30.GL_FRAGMENT_SHADER, fragmentSource)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vertexShader)
            GLES30.glAttachShader(program, fragmentShader)
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                GLES30.glDeleteShader(vertexShader)
                GLES30.glDeleteShader(fragmentShader)
                throw IllegalStateException("$tag program link failed: $log")
            }
            GLES30.glDeleteShader(vertexShader)
            GLES30.glDeleteShader(fragmentShader)
            return GlProgram(program, tag)
        }

        private fun compileShader(tag: String, type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("$tag shader compile failed: $log")
            }
            return shader
        }
    }
}

/** GL error drain + one-shot logging, so a clean logcat is provable. */
internal object VoxelGl {
    const val TAG = "BitnibVoxelGL"

    private val loggedOnce = ConcurrentHashMap.newKeySet<String>()
    private val probeCounts = ConcurrentHashMap<String, Int>()

    /**
     * Drains the GL error queue, logging the first occurrence of each error per
     * [phase]. The first frames are checked in full; after that the probe backs
     * off to every 900th call so the check never becomes a per-frame stall.
     */
    fun check(phase: String) {
        val seen = probeCounts.merge(phase, 1) { current, _ -> current + 1 } ?: 1
        if (seen > FULL_PROBE_CALLS && seen % BACKOFF_INTERVAL != 0) return
        var error = GLES30.glGetError()
        var guard = 0
        while (error != GLES30.GL_NO_ERROR && guard < 8) {
            val message = "GL error 0x${Integer.toHexString(error)} during $phase"
            if (loggedOnce.add("$phase:$error")) {
                Log.e(TAG, message)
            }
            error = GLES30.glGetError()
            guard++
        }
    }

    fun logOnce(key: String, message: String) {
        if (loggedOnce.add(key)) {
            Log.i(TAG, message)
        }
    }

    fun logError(key: String, message: String) {
        if (loggedOnce.add(key)) {
            Log.e(TAG, message)
        }
    }

    private const val FULL_PROBE_CALLS = 300
    private const val BACKOFF_INTERVAL = 900
}
