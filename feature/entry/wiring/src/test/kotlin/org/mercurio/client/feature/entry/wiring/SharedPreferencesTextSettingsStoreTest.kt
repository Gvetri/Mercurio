package org.mercurio.client.feature.entry.wiring

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSpacing
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesTextSettingsStoreTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun a_fresh_install_loads_the_five_defaults() {
        assertEquals(TextSettings(), newStore().load())
    }

    @Test
    fun every_choice_survives_a_new_store_instance() {
        TextFont.entries.forEach { font ->
            val settings = TextSettings(textFont = font)
            newStore().save(settings)
            assertEquals(font, newStore().load().textFont)
        }
        CodeFont.entries.forEach { font ->
            val settings = TextSettings(codeFont = font)
            newStore().save(settings)
            assertEquals(font, newStore().load().codeFont)
        }
        TextScale.entries.forEach { step ->
            val settings = TextSettings(textScale = step)
            newStore().save(settings)
            assertEquals(step, newStore().load().textScale)
        }
        CodeScale.entries.forEach { step ->
            val settings = TextSettings(codeScale = step)
            newStore().save(settings)
            assertEquals(step, newStore().load().codeScale)
        }
        TextSpacing.entries.forEach { step ->
            val settings = TextSettings(spacing = step)
            newStore().save(settings)
            assertEquals(step, newStore().load().spacing)
        }
    }

    @Test
    fun saving_the_defaults_after_a_change_restores_them() {
        newStore().save(TextSettings(textFont = TextFont.SystemSans, spacing = TextSpacing.Relaxed))
        val defaults = TextSettings()

        newStore().save(defaults)

        assertEquals(defaults, newStore().load())
    }

    @Test
    fun a_value_left_by_an_older_build_survives_when_it_is_still_valid() {
        writeRaw("code_font", "system-mono")

        assertEquals(CodeFont.SystemMono, newStore().load().codeFont)
        assertEquals(TextSettings(codeFont = CodeFont.SystemMono), newStore().load())
    }

    @Test
    fun an_unknown_value_loads_the_default_for_that_field_alone() {
        writeRaw("text_font", "comic-sans")
        writeRaw("spacing", "relaxed")

        assertEquals(TextFont.PlexSans, newStore().load().textFont)
        assertEquals(TextSpacing.Relaxed, newStore().load().spacing)
    }

    @Test
    fun a_corrupt_scale_loads_the_default_and_keeps_the_valid_fields() {
        writeRaw("text_scale", "")
        writeRaw("code_scale", "112")

        assertEquals(TextScale.Hundred, newStore().load().textScale)
        assertEquals(CodeScale.OneHundredTwelve, newStore().load().codeScale)
    }

    private fun writeRaw(
        key: String,
        value: String,
    ) {
        context
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, value)
            .commit()
    }

    private fun newStore(): SharedPreferencesTextSettingsStore = SharedPreferencesTextSettingsStore(context)

    private companion object {
        const val PREFERENCES_NAME = "text_settings"
    }
}
