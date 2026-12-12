package org.mercurio.client.feature.entry.presentation

/**
 * Opens and closes the failed text the conflict notice keeps. The control exists only while the
 * composer holds text other than the failed text, so the toggle refuses a state that would hide
 * nothing, and it never touches the composer's new text.
 */
internal fun EntryStateHolder.toggleLostSendOriginal() {
    val state = mutableUiState.value
    val current = state.sessionList
    val opened = current?.openedSession?.takeIf { session -> session.lostSendCopy() == ChatLostSendCopy.CONFLICT }
    val lost = opened?.lostSend
    if (current != null && opened != null && lost != null) {
        mutableUiState.value =
            state.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.copy(lostSend = lost.copy(originalVisible = !lost.originalVisible)),
                    ),
            )
    }
}
