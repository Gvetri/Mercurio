package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.ConnectionReverificationOutcome

internal fun EntryStateHolder.reverifySavedConnection() {
    val reverifier = savedConnectionReverifier ?: return
    val state = mutableUiState.value
    val verificationPending = state.isVerifying || state.isSaving
    val revertPending = state.isChangingCredential || reverificationJob?.isActive == true
    if (verificationPending || revertPending) {
        return
    }
    val requestGeneration = connectionGeneration
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            applyReverificationOutcome(reverifier.reverifyActiveConnection(), requestGeneration)
        }
    reverificationJob = job
    job.start()
}

internal suspend fun EntryStateHolder.applyReverificationOutcome(
    outcome: ConnectionReverificationOutcome,
    requestGeneration: Long,
) {
    when (outcome) {
        ConnectionReverificationOutcome.Verified ->
            applyReverificationState(requestGeneration) { state -> state.copy(errorCategory = null) }
        is ConnectionReverificationOutcome.Failed ->
            applyReverificationState(requestGeneration) { state ->
                state.copy(errorCategory = outcome.category.toUserFacingCategory())
            }
        ConnectionReverificationOutcome.StorageFailed ->
            applyReverificationState(requestGeneration) { state ->
                state.copy(errorCategory = EntryErrorCategory.CREDENTIAL_STORAGE_FAILED)
            }
        ConnectionReverificationOutcome.Skipped,
        ConnectionReverificationOutcome.NoActiveConnection,
        -> Unit
    }
}

private suspend fun EntryStateHolder.applyReverificationState(
    requestGeneration: Long,
    transform: (EntryUiState) -> EntryUiState,
) {
    applyStateChange {
        if (connectionGeneration == requestGeneration) {
            mutableUiState.value = transform(mutableUiState.value)
        }
    }
}
