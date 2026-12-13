package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunControlAvailability

internal data class SessionDetailState(
    val content: OpenSessionUiState,
    val mutation: SessionMutationUiState?,
    val modelPicker: ModelPickerUiState = ModelPickerUiState(),
    val runControl: RunControlAvailability = RunControlAvailability.NONE,
    val toolProgressEvents: Boolean = false,
    val reasoningStreaming: Boolean = false,
    val actionsEnabled: Boolean,
    val listRequestActive: Boolean,
    val listIsStale: Boolean,
    val listErrorCategory: SessionListErrorCategory?,
) {
    fun retryEnabled(canSubmit: Boolean): Boolean =
        actionsEnabled &&
            canSubmit &&
            !content.isRefreshing &&
            mutation?.pendingAction == null &&
            !content.isSending &&
            !content.isReconciliationInProgress &&
            !content.hasUnresolvedSubmission &&
            !listRequestActive
}
