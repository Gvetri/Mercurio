package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import org.mercurio.client.feature.entry.domain.TextSettings

internal fun EntryStateHolder.openSettings() {
    val state = mutableUiState.value
    val sessionList = state.sessionList
    if (sessionList == null || sessionList.createSession != null) return
    mutableUiState.update { current -> current.copy(isSettingsOpen = true) }
}

internal fun EntryStateHolder.closeSettings() {
    mutableUiState.update { current -> current.copy(isSettingsOpen = false) }
}

internal fun EntryStateHolder.toggleAutoLoadImages() {
    val previous = mutableUiState.getAndUpdate { current -> current.copy(autoLoadImages = !current.autoLoadImages) }
    imageLoadingSettingsStore?.saveEnabled(!previous.autoLoadImages)
}

/**
 * Applies [transform] to the five text values in one state transition and stores the result, so the
 * state holder is the only writer and the store the only copy of the selection.
 */
internal fun EntryStateHolder.updateTextSettings(transform: (TextSettings) -> TextSettings) {
    val previous =
        mutableUiState.getAndUpdate { current -> current.copy(textSettings = transform(current.textSettings)) }
    textSettingsStore?.save(transform(previous.textSettings))
}

/** Restores all five text values to their defaults in one transition and one store save. */
internal fun EntryStateHolder.resetTextSettings() {
    updateTextSettings { TextSettings() }
}

/** Routes the six Text-settings events onto the shared update and reset paths. */
internal fun EntryStateHolder.dispatchTextSettingsEvent(event: EntryUiEvent.Settings) {
    when {
        event is EntryUiEvent.TextFontChanged ->
            updateTextSettings { current ->
                current.copy(textFont = event.value)
            }
        event is EntryUiEvent.CodeFontChanged ->
            updateTextSettings { current ->
                current.copy(codeFont = event.value)
            }
        event is EntryUiEvent.TextScaleChanged ->
            updateTextSettings { current ->
                current.copy(textScale = event.value)
            }
        event is EntryUiEvent.CodeScaleChanged ->
            updateTextSettings { current ->
                current.copy(codeScale = event.value)
            }
        event is EntryUiEvent.TextSpacingChanged ->
            updateTextSettings { current ->
                current.copy(spacing = event.value)
            }
        event is EntryUiEvent.ResetTextSettingsClicked -> resetTextSettings()
    }
}
