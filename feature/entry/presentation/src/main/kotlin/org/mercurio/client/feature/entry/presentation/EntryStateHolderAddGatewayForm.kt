package org.mercurio.client.feature.entry.presentation

internal fun EntryStateHolder.updateGatewayProfile(value: String) {
    val state = mutableUiState.value
    if (state.isVerifying || state.isSaving) return
    mutableUiState.value = state.copy(profileName = value, errorCategory = null)
}

internal fun EntryStateHolder.updateGatewayMachineLabel(value: String) {
    val state = mutableUiState.value
    if (state.isVerifying || state.isSaving) return
    mutableUiState.value = state.copy(machineLabel = value, errorCategory = null)
}
