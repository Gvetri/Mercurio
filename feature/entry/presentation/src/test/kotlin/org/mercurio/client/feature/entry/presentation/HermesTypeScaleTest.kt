package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSpacing
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("MagicNumber")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HermesTypeScaleTest {
    private val base = HermesLightTokens

    @Test
    fun default_settings_reproduce_the_sixteen_role_contract() {
        val scale = buildHermesTypeScale(base, TextSettings(), systemFontScale = 1f)

        assertSame(base.typography, scale.typography)
        assertSame(MercurioCodeStyle, scale.codeStyle)
        assertRole(scale.typography.bodyLarge, IbmPlexSans, 16f, 24f, FontWeight.Normal)
        assertRole(scale.typography.labelLarge, IbmPlexMono, 14f, 20f, FontWeight.Medium)
        assertRole(scale.codeStyle, IbmPlexMono, 14f, 21f, FontWeight.Normal)
    }

    @Test
    fun the_text_step_multiplies_every_role_including_labels() {
        TextScale.entries.forEach { step ->
            val scale = buildHermesTypeScale(base, TextSettings(textScale = step), systemFontScale = 1f)

            assertRole(scale.typography.bodyLarge, IbmPlexSans, 16f * step.factor, 24f * step.factor, FontWeight.Normal)
            assertRole(
                scale.typography.labelLarge,
                IbmPlexMono,
                14f * step.factor,
                20f * step.factor,
                FontWeight.Medium,
            )
            assertRole(
                scale.typography.displaySmall,
                IbmPlexSans,
                32f * step.factor,
                40f * step.factor,
                FontWeight.Medium,
            )
        }
    }

    @Test
    fun the_code_step_multiplies_the_code_style_only() {
        CodeScale.entries.forEach { step ->
            val scale = buildHermesTypeScale(base, TextSettings(codeScale = step), systemFontScale = 1f)

            assertRole(scale.codeStyle, IbmPlexMono, 14f * step.factor, 21f * step.factor, FontWeight.Normal)
            assertRole(scale.typography.bodyLarge, IbmPlexSans, 16f, 24f, FontWeight.Normal)
            assertRole(scale.typography.labelLarge, IbmPlexMono, 14f, 20f, FontWeight.Medium)
        }
    }

    @Test
    fun the_spacing_step_moves_prose_roles_and_keeps_display_and_headline_ratios() {
        val compact = buildHermesTypeScale(base, TextSettings(spacing = TextSpacing.Compact), systemFontScale = 1f)
        val relaxed = buildHermesTypeScale(base, TextSettings(spacing = TextSpacing.Relaxed), systemFontScale = 1f)

        assertRole(compact.typography.bodyLarge, IbmPlexSans, 16f, 21.6f, FontWeight.Normal)
        assertRole(compact.typography.titleLarge, IbmPlexSans, 22f, 25.2f, FontWeight.Medium)
        assertRole(compact.typography.displayLarge, IbmPlexSans, 40f, 48f, FontWeight.Medium)
        assertRole(compact.typography.headlineMedium, IbmPlexSans, 26f, 34f, FontWeight.Medium)
        assertRole(compact.typography.labelLarge, IbmPlexMono, 14f, 20f, FontWeight.Medium)
        assertRole(relaxed.typography.bodyLarge, IbmPlexSans, 16f, 26.4f, FontWeight.Normal)
        assertRole(relaxed.typography.titleMedium, IbmPlexSans, 18f, 28.6f, FontWeight.Medium)
    }

    @Test
    fun the_text_font_choice_moves_the_prose_roles_and_the_code_font_the_mono_roles() {
        val system =
            buildHermesTypeScale(
                base,
                TextSettings(textFont = TextFont.SystemSans, codeFont = CodeFont.SystemMono),
                systemFontScale = 1f,
            )
        val monoProse = buildHermesTypeScale(base, TextSettings(textFont = TextFont.PlexMono), systemFontScale = 1f)

        assertSame(FontFamily.SansSerif, system.typography.bodyLarge.fontFamily)
        assertSame(FontFamily.SansSerif, system.typography.titleLarge.fontFamily)
        assertSame(FontFamily.Monospace, system.typography.labelLarge.fontFamily)
        assertSame(FontFamily.Monospace, system.codeStyle.fontFamily)
        assertSame(IbmPlexMono, monoProse.typography.bodyLarge.fontFamily)
        assertSame(IbmPlexMono, monoProse.typography.labelLarge.fontFamily)
    }

    @Test
    fun the_code_font_choice_keeps_prose_in_the_text_family() {
        val scale = buildHermesTypeScale(base, TextSettings(codeFont = CodeFont.SystemMono), systemFontScale = 1f)

        assertSame(IbmPlexSans, scale.typography.bodyLarge.fontFamily)
        assertSame(FontFamily.Monospace, scale.codeStyle.fontFamily)
    }

    @Test
    fun the_cap_holds_the_combined_scale_at_two_and_a_half() {
        assertEquals(1.4f, cappedTextStep(systemFontScale = 1f, step = 1.4f), 0f)
        assertEquals(0.9f, cappedTextStep(systemFontScale = 1f, step = 0.9f), 0f)
        assertEquals(1.12f, cappedTextStep(systemFontScale = 2f, step = 1.12f), 0f)
        assertEquals(1f, cappedTextStep(systemFontScale = 2f, step = 1f), 0f)
        assertEquals(1.25f, cappedTextStep(systemFontScale = 2f, step = 1.4f), 0f)
        assertEquals(1.25f, cappedTextStep(systemFontScale = 2f, step = 1.25f), 0f)
        assertEquals(1f, cappedTextStep(systemFontScale = 2.5f, step = 1f), 0f)
        assertEquals(1f, cappedTextStep(systemFontScale = 2.5f, step = 1.4f), 0f)
        assertEquals(5f / 6f, cappedTextStep(systemFontScale = 3f, step = 1f), 1e-6f)
        assertEquals(5f / 6f, cappedTextStep(systemFontScale = 3f, step = 1.4f), 1e-6f)
        assertEquals(25f / 30f, cappedTextStep(systemFontScale = 3f, step = 0.9f), 1e-6f)
    }

    @Test
    fun a_system_scale_above_the_cap_lowers_the_default_step_inside_the_builder() {
        val scale = buildHermesTypeScale(base, TextSettings(), systemFontScale = 3f)

        assertRole(scale.typography.bodyLarge, IbmPlexSans, 16f * 5f / 6f, 24f * 5f / 6f, FontWeight.Normal)
        assertRole(scale.typography.labelLarge, IbmPlexMono, 14f * 5f / 6f, 20f * 5f / 6f, FontWeight.Medium)
        assertRole(scale.codeStyle, IbmPlexMono, 14f * 5f / 6f, 21f * 5f / 6f, FontWeight.Normal)
    }

    @Test
    fun a_high_system_scale_lowers_the_step_inside_the_builder() {
        val scale =
            buildHermesTypeScale(
                base,
                TextSettings(textScale = TextScale.OneHundredForty, codeScale = CodeScale.OneHundredTwentyFive),
                systemFontScale = 2f,
            )

        assertRole(scale.typography.bodyLarge, IbmPlexSans, 20f, 30f, FontWeight.Normal)
        assertRole(scale.codeStyle, IbmPlexMono, 17.5f, 26.25f, FontWeight.Normal)
    }

    @Test
    fun the_combined_cap_composition_matches_the_approved_250_percent_witness() {
        val scale =
            buildHermesTypeScale(
                base,
                TextSettings(textScale = TextScale.OneHundredTwentyFive, codeScale = CodeScale.OneHundredTwentyFive),
                systemFontScale = 2f,
            )

        assertRole(scale.typography.bodyLarge, IbmPlexSans, 20f, 30f, FontWeight.Normal)
        assertRole(scale.codeStyle, IbmPlexMono, 17.5f, 26.25f, FontWeight.Normal)
        assertRole(scale.typography.labelLarge, IbmPlexMono, 17.5f, 25f, FontWeight.Medium)
    }

    private fun assertRole(
        style: TextStyle,
        family: FontFamily,
        size: Float,
        lineHeight: Float,
        weight: FontWeight,
    ) {
        assertSame(family, style.fontFamily)
        assertEquals(size, style.fontSize.value, 0.001f)
        assertEquals(lineHeight, style.lineHeight.value, 0.001f)
        assertEquals(weight, style.fontWeight)
    }
}
