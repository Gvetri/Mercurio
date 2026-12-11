package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.domain.ErrorReportingConsent
import org.mercurio.client.feature.entry.domain.TextSettings

internal fun EntryStateHolder.restoredUiState(
    entryState: EntryState,
    consent: ErrorReportingConsent?,
): EntryUiState =
    entryState
        .toUiState()
        .copy(
            runStatusNotifications = restoredRunStatusNotificationState(),
            autoLoadImages = imageLoadingSettingsStore?.loadEnabled() ?: true,
            textSettings = textSettingsStore?.load() ?: TextSettings(),
            isErrorReportingConsentRequired = consent == ErrorReportingConsent.Undecided,
            errorReportingConsent = consent ?: ErrorReportingConsent.Undecided,
            isErrorReportingConfigured = isErrorReportingConfigured,
            appLock = restoredAppLockState(),
        )

internal suspend fun EntryStateHolder.applyStartupState() {
    try {
        val loadStartupEntryState = loadEntryState ?: return
        val restored = runCatchingSuspend { loadStartupEntryState() }.getOrDefault(initialState)
        val consent = errorReportingConsentStore?.read()
        updateRunRecoveryEndpoint?.invoke(restored.configuredEndpoint)
        errorReportingFactory?.let { factory ->
            errorReporting = factory(consent ?: ErrorReportingConsent.Undecided)
        }
        mutableUiState.value = restoredUiState(restored, consent)
    } finally {
        startupApplied.complete(Unit)
    }
}
