package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore
import org.mercurio.client.feature.entry.domain.TextSettingsStore

internal fun resolvedRunStatusNotificationSettingsStore(
    context: Context,
    overrides: EntryWiringOverrides,
): RunStatusNotificationSettingsStore =
    overrides.runStatusNotificationSettingsStore
        ?: SharedPreferencesRunStatusNotificationSettingsStore(context)

internal fun resolvedImageLoadingSettingsStore(
    context: Context,
    overrides: EntryWiringOverrides,
): ImageLoadingSettingsStore =
    overrides.imageLoadingSettingsStore
        ?: SharedPreferencesImageLoadingSettingsStore(context)

internal fun resolvedTextSettingsStore(
    context: Context,
    overrides: EntryWiringOverrides,
): TextSettingsStore =
    overrides.textSettingsStore
        ?: SharedPreferencesTextSettingsStore(context)
