package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSettingsTest {
    @Test
    fun the_defaults_are_plex_sans_plex_mono_100_text_100_code_and_normal_spacing() {
        val settings = TextSettings()

        assertEquals(TextFont.PlexSans, settings.textFont)
        assertEquals(CodeFont.PlexMono, settings.codeFont)
        assertEquals(TextScale.Hundred, settings.textScale)
        assertEquals(CodeScale.Hundred, settings.codeScale)
        assertEquals(TextSpacing.Normal, settings.spacing)
        assertTrue(settings.isDefault)
    }

    @Test
    fun any_single_changed_value_stops_the_selection_being_default() {
        assertFalse(TextSettings(textFont = TextFont.SystemSans).isDefault)
        assertFalse(TextSettings(codeFont = CodeFont.SystemMono).isDefault)
        assertFalse(TextSettings(textScale = TextScale.Ninety).isDefault)
        assertFalse(TextSettings(codeScale = CodeScale.OneHundredTwelve).isDefault)
        assertFalse(TextSettings(spacing = TextSpacing.Relaxed).isDefault)
    }

    @Test
    fun a_copied_selection_keeps_the_other_four_fields() {
        val relaxed = TextSettings(spacing = TextSpacing.Relaxed)

        val changed = relaxed.copy(textScale = TextScale.OneHundredForty)

        assertEquals(TextScale.OneHundredForty, changed.textScale)
        assertEquals(TextSpacing.Relaxed, changed.spacing)
        assertEquals(TextFont.PlexSans, changed.textFont)
        assertEquals(CodeFont.PlexMono, changed.codeFont)
        assertEquals(CodeScale.Hundred, changed.codeScale)
    }

    @Test
    fun every_text_font_key_round_trips_and_an_unknown_or_absent_key_resolves_to_null() {
        for (font in TextFont.entries) {
            assertEquals(font, TextFont.fromPersistedKey(font.persistedKey))
        }

        assertNull(TextFont.fromPersistedKey("comic-sans"))
        assertNull(TextFont.fromPersistedKey(null))
    }

    @Test
    fun every_code_font_key_round_trips_and_an_unknown_or_absent_key_resolves_to_null() {
        for (font in CodeFont.entries) {
            assertEquals(font, CodeFont.fromPersistedKey(font.persistedKey))
        }

        assertNull(CodeFont.fromPersistedKey("system-sans"))
        assertNull(CodeFont.fromPersistedKey(null))
    }

    @Test
    fun the_text_steps_name_the_five_approved_percents_and_expose_their_factor() {
        assertEquals(5, TextScale.entries.size)
        for (scale in TextScale.entries) {
            assertEquals(scale, TextScale.fromPersistedKey(scale.persistedKey))
            assertEquals(scale.percent / 100f, scale.factor)
        }
        assertEquals(1.4f, TextScale.OneHundredForty.factor)
        assertEquals(0.9f, TextScale.Ninety.factor)

        assertNull(TextScale.fromPersistedKey("150"))
        assertNull(TextScale.fromPersistedKey(null))
    }

    @Test
    fun the_code_steps_name_the_four_approved_percents_with_no_140_step() {
        assertEquals(4, CodeScale.entries.size)
        for (scale in CodeScale.entries) {
            assertEquals(scale, CodeScale.fromPersistedKey(scale.persistedKey))
            assertEquals(scale.percent / 100f, scale.factor)
        }
        assertEquals(1.25f, CodeScale.OneHundredTwentyFive.factor)

        assertNull(CodeScale.fromPersistedKey("140"))
        assertNull(CodeScale.fromPersistedKey(null))
    }

    @Test
    fun the_spacing_steps_name_their_line_height_scale_and_paragraph_gap() {
        assertEquals(0.9f, TextSpacing.Compact.lineHeightScale)
        assertEquals(4, TextSpacing.Compact.paragraphGapDp)
        assertEquals(1.0f, TextSpacing.Normal.lineHeightScale)
        assertEquals(8, TextSpacing.Normal.paragraphGapDp)
        assertEquals(1.1f, TextSpacing.Relaxed.lineHeightScale)
        assertEquals(12, TextSpacing.Relaxed.paragraphGapDp)
    }

    @Test
    fun every_spacing_key_round_trips_and_an_unknown_or_absent_key_resolves_to_null() {
        for (spacing in TextSpacing.entries) {
            assertEquals(spacing, TextSpacing.fromPersistedKey(spacing.persistedKey))
        }

        assertNull(TextSpacing.fromPersistedKey("loose"))
        assertNull(TextSpacing.fromPersistedKey(null))
    }
}
