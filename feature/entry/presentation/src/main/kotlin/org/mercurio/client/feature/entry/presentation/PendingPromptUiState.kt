package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.PendingControlKind

/**
 * One card in the transcript: the Gateway's pending prompt plus the reader's local answer
 * state. The control's own words are never copied into client copy; only [selectedChoices],
 * [sending], and [stale] belong to this client.
 *
 * A stale card keeps the control it arrived with, so the settled prompt stays readable after
 * the Gateway drops it from `pending_controls[]`.
 */
data class PendingPromptUiState(
    val control: PendingControl,
    val selectedChoices: Set<String> = emptySet(),
    val sending: Boolean = false,
    val stale: Boolean = false,
    val permanentAllowConfirmationOpen: Boolean = false,
) {
    val promptId: String
        get() = control.promptId

    /** The permanent choice that asks for an inline confirmation before it is sent. */
    val asksPermanentConfirmation: Boolean
        get() = control.kind == PendingControlKind.APPROVAL && PERMANENT_ALLOW_CHOICE in control.choices

    val confirmedChoices: List<String>
        get() = selectedChoices.filter { choice -> choice in control.choices }

    fun withSelection(
        choice: String,
        multiSelect: Boolean,
    ): PendingPromptUiState =
        copy(
            selectedChoices =
                when {
                    !multiSelect -> setOf(choice)
                    choice in selectedChoices -> selectedChoices - choice
                    else -> selectedChoices + choice
                },
        )
}

internal const val PERMANENT_ALLOW_CHOICE = "always"
