package com.bitnib.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSkillPacksTest {

    @Test
    fun emptySelectionAddsZeroText() {
        assertEquals("", AiSkillPacks.buildSection(emptySet()))
    }

    @Test
    fun fromIdsIgnoresUnknownAndStaleIds() {
        val parsed = AiSkillId.fromIds(listOf("sprites", "unknown_v0", "pixel_vfx", ""))
        assertEquals(setOf(AiSkillId.SPRITES, AiSkillId.PIXEL_VFX), parsed)
    }

    @Test
    fun eachSkillAvoidsUnavailableDesktopToolReferences() {
        val forbidden = listOf("blender", "python", ".py", ".lua", "aseprite_uv_toolkit", "webgl")
        for (skill in AiSkillId.entries) {
            val section = AiSkillPacks.buildSection(setOf(skill))
            assertTrue("Skill ${skill.id} should produce non-empty prompt", section.isNotBlank())
            val lower = section.lowercase()
            for (word in forbidden) {
                assertFalse(
                    "Skill ${skill.id} must not reference unavailable desktop tool '$word'",
                    lower.contains(word)
                )
            }
        }
    }

    @Test
    fun animAndVfxSkillsIncludeProceduralPrimitivesHint() {
        val spritesOnly = AiSkillPacks.buildSection(setOf(AiSkillId.SPRITES))
        assertFalse(spritesOnly.contains("wave_chain"))

        val animSection = AiSkillPacks.buildSection(setOf(AiSkillId.ANIM_REF))
        assertTrue(animSection.contains("wave_chain"))
        assertTrue(animSection.contains("durationsMs"))

        val vfxSection = AiSkillPacks.buildSection(setOf(AiSkillId.PIXEL_VFX))
        assertTrue(vfxSection.contains("particles"))
        assertTrue(vfxSection.contains("glow"))
    }
}
