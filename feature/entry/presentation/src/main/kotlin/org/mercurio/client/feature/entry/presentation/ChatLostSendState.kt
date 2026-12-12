package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunId

/**
 * The send the closed check handed back: the failed text, and whether the reader has opened the
 * original it keeps. The notice reads the composer, not this flag, to choose its copy: a composer
 * that still holds [text] was restored, and any other non-blank text means the failed text stays
 * behind the notice's one control.
 */
data class ChatLostSendState(
    val runId: RunId,
    val text: String,
    val originalVisible: Boolean = false,
)

/** The one notice's copy. There is no third variant: nothing is claimed that is not shown. */
internal enum class ChatLostSendCopy {
    RESTORED,
    CONFLICT,
}

/**
 * The copy the failure notice states now, or `null` when it has nothing to say: no failed send, or
 * a composer the reader has emptied, where neither copy is true.
 */
internal fun OpenSessionUiState.lostSendCopy(): ChatLostSendCopy? {
    val lost = lostSend ?: return null
    return when {
        composerText.isBlank() -> null
        composerText == lost.text -> ChatLostSendCopy.RESTORED
        else -> ChatLostSendCopy.CONFLICT
    }
}
