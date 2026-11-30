package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore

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
