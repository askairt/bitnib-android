package com.bitnib.studio.ai

/**
 * Toggleable, token-efficient pixel-art skill packs distilled for Bitnib's in-app Android
 * MCP tools (no Blender/Lua/Python desktop script references).
 */
enum class AiSkillId(
    val id: String,
    val label: String,
    val shortLabel: String,
    val approxTokens: Int,
    val description: String,
    val promptText: String
) {
    SPRITES(
        id = "sprites",
        label = "Pixel Sprites",
        shortLabel = "Sprites",
        approxTokens = 200,
        description = "Silhouette-first 1× clarity, NES/16-bit limited palette, anti-banding.",
        promptText = """Skill: Pixel Sprites (NES / 16-bit Craft)
- Silhouette first: test readability at 1× zoom; exaggerate iconic props/poses over micro-noise.
- Strict limited palette: 4–12 colors total; reuse ramp colors across materials for cohesion.
- Anti-banding: never stack parallel 1 px stair-step stripes along outlines; break curves into clean clusters.
- Crisp 1 px outlines (sel-out tinted darks); avoid double-thick L-corners and orphan pixels.
- Fewer, punchier poses beat noisy detail — prefer bold value contrast between foreground and background."""
    ),
    ANIM_REF(
        id = "anim_ref",
        label = "Animation Craft",
        shortLabel = "Anim",
        approxTokens = 250,
        description = "12 FPS on twos, motion-first 3-pass planning, hitstop/smear timing, wave cloth.",
        promptText = """Skill: Pixel Animation Craft
- Default cadence: 12 FPS on twos (~83 ms/frame) via `render_procedural_animation`.
- Plan motion-first in 3 passes: (1) key poses & arcs, (2) anticipation/overshoot/settle, (3) secondary follow-through.
- Variable timing (`durationsMs`): hold anticipation/apex/hitstop longer (120–180 ms), snap action/1-cel smears fast (40–60 ms).
- Depth separation: darken back limbs/wings by 1 ramp step so silhouettes stay readable mid-cycle.
- Avoid stiff rectangle blocks — use layered ovals/capsules + `wave_chain` for scarves, capes, tails, and hair with `phaseLagDeg` (80–120°)."""
    ),
    PIXEL_VFX(
        id = "pixel_vfx",
        label = "Code-Driven VFX",
        shortLabel = "VFX",
        approxTokens = 250,
        description = "Multi-pass VFX, fire/energy ramp anatomy, cast glow, gather/snap/expand/dissipate.",
        promptText = """Skill: Code-Driven Pixel VFX
- Never settle for a single flat blob; build layered VFX in `render_procedural_animation`:
  1. Cast ambient light (`glow` with `dither: true`) on a base layer.
  2. Energy/fire anatomy: hot white-yellow core → saturated body → dark crimson/violet tendrils → rising embers (`particles`).
  3. 4-beat timing via `durationsMs`: gather (slow ~110 ms) → snap/flash (fast ~45 ms) → expand (~75 ms) → dissipate (~100 ms).
- Use deterministic `seed` on `particles` with gravity/drag and a 3–4 color `ramp` so sparks cool and shrink cleanly across frames.
- Verify with `export_png` on key frames and iterate if the core contrast or silhouette reads muddy."""
    ),
    MODULAR_ANIM(
        id = "modular_anim",
        label = "Modular Rig / Layers",
        shortLabel = "Modular",
        approxTokens = 180,
        description = "Motion-first 12 FPS, asymmetric landmarks, binary alpha, reusable layer slots.",
        promptText = """Skill: Modular Pixel Layers & Rig Thinking
- Split characters into clean, reusable semantic layers in `render_procedural_animation` (e.g., `BackLimb`, `Torso`, `Head`, `FrontLimb`, `Gear/Cape`, `FX`) with `linkStatic: true` on non-moving layers.
- Keep strict binary alpha (fully opaque or fully transparent) on character layers so silhouettes stay crisp when swapping colors or gear.
- Add clear asymmetric landmarks (pauldron, belt buckle, visor highlight, weapon hand) to track rotation and facing cleanly at 12 FPS.
- Keep palette keys semantic (`skin`, `cloth_base`, `cloth_shade`, `metal_hi`, `accent`) so recolors/variants are trivial."""
    );

    companion object {
        fun fromIds(ids: Collection<String>?): Set<AiSkillId> {
            if (ids.isNullOrEmpty()) return emptySet()
            return ids.mapNotNull { id -> entries.firstOrNull { it.id == id } }.toSet()
        }
    }
}

object AiSkillPacks {
    private const val PROCEDURAL_PRIMITIVES_HINT = """New `render_procedural_animation` primitives available:
- Top-level `"durationsMs": [140, 83, 50, 160]` for variable per-frame timing (holds, smears, hitstop).
- `{"type":"wave_chain","x":16,"y":12,"dx":-1.5,"dy":0.4,"segments":6,"amp":2.0,"cycles":1,"phaseLagDeg":100,"thicknessStart":3,"thicknessEnd":1,"color":"scarf","outline":"line"}`
- `{"type":"particles","x":16,"y":18,"count":12,"seed":7,"vxMin":-2,"vxMax":2,"vyMin":-5,"vyMax":-1,"gravity":6,"drag":0.92,"lifeFrames":6,"size":1,"ramp":["#FFF4A3","#FF6C11","#6B0A24"]}`
- `{"type":"glow","cx":16,"cy":16,"radius":10,"color":"#FF6C1166","dither":true}`"""

    fun buildSection(enabledSkills: Set<AiSkillId>): String {
        if (enabledSkills.isEmpty()) return ""
        return buildString {
            appendLine("Active Pixel Art Skill Packs:")
            // Stable enum order for deterministic prompts & better prompt caching.
            AiSkillId.entries.filter { it in enabledSkills }.forEach { skill ->
                appendLine()
                appendLine(skill.promptText)
            }
            if (AiSkillId.ANIM_REF in enabledSkills || AiSkillId.PIXEL_VFX in enabledSkills) {
                appendLine()
                appendLine(PROCEDURAL_PRIMITIVES_HINT)
            }
        }.trim()
    }
}
