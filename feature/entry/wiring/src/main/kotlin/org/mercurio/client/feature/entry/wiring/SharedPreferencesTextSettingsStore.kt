package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSettingsStore
import org.mercurio.client.feature.entry.domain.TextSpacing

/**
 * SharedPreferences-backed persistence for the five Appearance → Text values.
 *
 * Each field is stored under its own key with the enum's persisted key as the value. A field the
 * store does not hold, or holds with a name no value carries, loads as that field's default, so a
 * corrupt or older-build value degrades one field and never the whole selection.
 */
class SharedPreferencesTextSettingsStore(
    context: Context,
) : TextSettingsStore {
    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(): TextSettings =
        TextSettings(
            textFont = TextFont.fromPersistedKey(preferences.getString(KEY_TEXT_FONT, null)) ?: TextFont.PlexSans,
            codeFont = CodeFont.fromPersistedKey(preferences.getString(KEY_CODE_FONT, null)) ?: CodeFont.PlexMono,
            textScale = TextScale.fromPersistedKey(preferences.getString(KEY_TEXT_SCALE, null)) ?: TextScale.Hundred,
            codeScale = CodeScale.fromPersistedKey(preferences.getString(KEY_CODE_SCALE, null)) ?: CodeScale.Hundred,
            spacing = TextSpacing.fromPersistedKey(preferences.getString(KEY_SPACING, null)) ?: TextSpacing.Normal,
        )

    override fun save(settings: TextSettings) {
        check(
            preferences
                .edit()
                .putString(KEY_TEXT_FONT, settings.textFont.persistedKey)
                .putString(KEY_CODE_FONT, settings.codeFont.persistedKey)
                .putString(KEY_TEXT_SCALE, settings.textScale.persistedKey)
                .putString(KEY_CODE_SCALE, settings.codeScale.persistedKey)
                .putString(KEY_SPACING, settings.spacing.persistedKey)
                .commit(),
        ) {
            "Could not persist the text settings."
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "text_settings"
        const val KEY_TEXT_FONT = "text_font"
        const val KEY_CODE_FONT = "code_font"
        const val KEY_TEXT_SCALE = "text_scale"
        const val KEY_CODE_SCALE = "code_scale"
        const val KEY_SPACING = "spacing"
    }
}
