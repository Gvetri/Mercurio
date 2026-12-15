package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.ConnectionId

internal fun EntryStateHolder.startGatewayDetailEdit() {
    val state = mutableUiState.value
    val detail = state.gatewayDetail
    if (detail == null || detail.isBusy()) return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(isEditing = true, errorCategory = null))
}

internal fun EntryStateHolder.cancelGatewayDetailEdit() {
    val state = mutableUiState.value
    val detail = state.gatewayDetail ?: return
    if (detail.isBusy()) return
    val connection =
        savedConnectionRepository
            ?.snapshot()
            ?.connections
            ?.firstOrNull { saved -> saved.id == detail.connectionId }
    val restored =
        if (connection == null) {
            detail.copy(isEditing = false, errorCategory = null)
        } else {
            detail.copy(
                machineLabel = connection.machineLabel,
                credential = connection.credential.orEmpty(),
                lastVerifiedLabel = formatLastVerifiedTime(connection.lastVerifiedAtMillis),
                isEditing = false,
                errorCategory = null,
            )
        }
    mutableUiState.value = state.copy(gatewayDetail = restored)
}

internal fun EntryStateHolder.updateGatewayDetailMachineLabel(value: String) {
    val state = mutableUiState.value
    val detail = state.gatewayDetail?.takeIf { candidate -> candidate.isEditing && !candidate.isBusy() } ?: return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(machineLabel = value, errorCategory = null))
}

internal fun EntryStateHolder.updateGatewayDetailCredential(value: String) {
    val state = mutableUiState.value
    val detail = state.gatewayDetail?.takeIf { candidate -> candidate.isEditing && !candidate.isBusy() } ?: return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(credential = value, errorCategory = null))
}

internal fun EntryStateHolder.saveGatewayDetailChanges() {
    val updateUseCase = updateSavedGatewayConnection ?: return
    val detail =
        mutableUiState.value.gatewayDetail?.takeIf { candidate -> candidate.isEditing && !candidate.isBusy() } ?: return
    val job = scope.launch(start = CoroutineStart.LAZY) { runGatewayDetailUpdate(updateUseCase, detail) }
    gatewayUpdateJob?.cancel()
    gatewayUpdateJob = job
    job.start()
}

internal fun EntryStateHolder.requestGatewayDetailRemoval() {
    val state = mutableUiState.value
    val detail = state.gatewayDetail ?: return
    if (detail.isBusy() || detail.isRemoveConfirmationOpen) return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(isRemoveConfirmationOpen = true))
}

internal fun EntryStateHolder.cancelGatewayDetailRemoval() {
    val state = mutableUiState.value
    val detail = state.gatewayDetail ?: return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(isRemoveConfirmationOpen = false))
}

internal fun EntryStateHolder.confirmGatewayDetailRemoval() {
    val removeUseCase = removeSavedGatewayConnection ?: return
    val state = mutableUiState.value
    val detail = state.gatewayDetail?.takeIf { candidate -> !candidate.isBusy() } ?: return
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(isRemoveConfirmationOpen = false))
    val job = scope.launch(start = CoroutineStart.LAZY) { runGatewayDetailRemoval(removeUseCase, detail.connectionId) }
    gatewayRemovalJob?.cancel()
    gatewayRemovalJob = job
    job.start()
}

internal fun EntryStateHolder.useGateway(connectionId: ConnectionId) {
    val switchUseCase = switchGatewayConnection ?: return
    val state = mutableUiState.value
    if (state.gatewayRoute != GatewayRoute.List || state.isBusy()) return
    val job = scope.launch(start = CoroutineStart.LAZY) { runGatewaySwitch(switchUseCase, connectionId) }
    gatewaySwitchJob?.cancel()
    gatewaySwitchJob = job
    job.start()
}

private fun EntryUiState.isBusy(): Boolean = isVerifying || isSaving

private fun GatewayDetailUiState.isBusy(): Boolean = isVerifying || isSaving
