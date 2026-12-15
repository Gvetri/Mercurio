package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId

internal fun EntryStateHolder.dispatchGatewayUiEvent(event: GatewayUiEvent) {
    when (event) {
        is GatewayUiEvent.Navigation -> dispatchGatewayNavigationEvent(event)
        is GatewayUiEvent.AddForm -> dispatchGatewayAddFormEvent(event)
        is GatewayUiEvent.Detail -> dispatchGatewayDetailEvent(event)
        is GatewayUiEvent.Discovery -> dispatchGatewayDiscoveryEvent(event)
        is GatewayUiEvent.DashboardAuth -> dispatchGatewayDashboardAuthEvent(event)
    }
}

private fun EntryStateHolder.dispatchGatewayNavigationEvent(event: GatewayUiEvent.Navigation) {
    when (event) {
        is GatewayUiEvent.Navigation.OpenGatewaysClicked -> openGateways()
        is GatewayUiEvent.Navigation.CloseGatewaysClicked -> closeGateways()
        is GatewayUiEvent.Navigation.OpenGatewayDetailClicked -> openGatewayDetail(event.connectionId)
        is GatewayUiEvent.Navigation.CloseGatewayDetailClicked -> closeGatewayDetail()
        is GatewayUiEvent.Navigation.AddGatewayClicked -> showAddGateway()
        is GatewayUiEvent.Navigation.CloseGatewayAddClicked -> closeGatewayAdd()
        is GatewayUiEvent.Navigation.UseGatewayClicked -> useGateway(event.connectionId)
    }
}

private fun EntryStateHolder.dispatchGatewayAddFormEvent(event: GatewayUiEvent.AddForm) {
    when (event) {
        is GatewayUiEvent.AddForm.GatewayProfileChanged -> updateGatewayProfile(event.value)
        is GatewayUiEvent.AddForm.GatewayMachineLabelChanged -> updateGatewayMachineLabel(event.value)
    }
}

private fun EntryStateHolder.dispatchGatewayDetailEvent(event: GatewayUiEvent.Detail) {
    when (event) {
        is GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked -> startGatewayDetailEdit()
        is GatewayUiEvent.Detail.GatewayDetailCancelEditClicked -> cancelGatewayDetailEdit()
        is GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged -> updateGatewayDetailMachineLabel(event.value)
        is GatewayUiEvent.Detail.GatewayDetailCredentialChanged -> updateGatewayDetailCredential(event.value)
        is GatewayUiEvent.Detail.GatewayDetailSaveClicked -> saveGatewayDetailChanges()
        is GatewayUiEvent.Detail.GatewayDetailRemoveClicked -> requestGatewayDetailRemoval()
        is GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked -> confirmGatewayDetailRemoval()
        is GatewayUiEvent.Detail.CancelRemoveGatewayClicked -> cancelGatewayDetailRemoval()
    }
}

internal fun EntryStateHolder.openGateways() {
    val state = mutableUiState.value
    if (!state.isSettingsOpen || state.gatewayRoute != null) return
    mutableUiState.value =
        state.copy(
            gatewayRoute = GatewayRoute.List,
            gatewayDetail = null,
            savedGateways = savedGatewayUiStates(),
        )
}

internal fun EntryStateHolder.closeGateways() {
    mutableUiState.value = mutableUiState.value.copy(gatewayRoute = null, gatewayDetail = null)
}

internal fun EntryStateHolder.openGatewayDetail(connectionId: ConnectionId) {
    val state = mutableUiState.value
    val snapshot = savedConnectionRepository?.snapshot()
    val connection = snapshot?.connections?.firstOrNull { saved -> saved.id == connectionId }
    if (snapshot == null || connection == null) return
    val activeId = snapshot.activeConnectionId
    val unreachable = connection.id == activeId && state.errorCategory != null
    mutableUiState.value =
        state.copy(
            gatewayRoute = GatewayRoute.Detail(connectionId),
            gatewayDetail = connection.toGatewayDetailUiState(activeId, unreachable),
            savedGateways = savedGatewayUiStates(),
        )
    resolveDetailDashboardAuth(connectionId)
}

internal fun EntryStateHolder.closeGatewayDetail() {
    val state = mutableUiState.value
    val detail = state.gatewayDetail
    if (detail?.isVerifying == true || detail?.isSaving == true) return
    resetDetailDashboardAuth()
    mutableUiState.value =
        state.copy(
            gatewayRoute = GatewayRoute.List,
            gatewayDetail = null,
            savedGateways = savedGatewayUiStates(),
        )
}

internal fun EntryStateHolder.showAddGateway() {
    val state = mutableUiState.value
    if (!state.isSettingsOpen || state.isVerifying || state.isSaving) return
    clearGatewayDiscovery()
    mutableUiState.value =
        mutableUiState.value.copy(
            gatewayRoute = GatewayRoute.Add,
            gatewayDetail = null,
            connectionSetupRequested = true,
            isChangingCredential = false,
            endpoint = "",
            bearerCredential = "",
            profileName = "",
            machineLabel = "",
            errorCategory = null,
            savedGateways = savedGatewayUiStates(),
        )
}

internal fun EntryStateHolder.closeGatewayAdd() {
    val state = mutableUiState.value
    if (state.isVerifying || state.isSaving) return
    clearGatewayDiscovery()
    val active = savedConnectionRepository?.activeConnection()
    val current = mutableUiState.value
    mutableUiState.value =
        current.copy(
            gatewayRoute = GatewayRoute.List,
            gatewayDetail = null,
            connectionSetupRequested = false,
            endpoint = if (current.isConnected) active?.apiOrigin.orEmpty() else "",
            bearerCredential = if (current.isConnected) active?.credential.orEmpty() else "",
            profileName = "",
            machineLabel = "",
            errorCategory = null,
            savedGateways = savedGatewayUiStates(),
        )
}

internal fun EntryStateHolder.savedGatewayUiStates(): List<SavedGatewayUiState> {
    val snapshot = savedConnectionRepository?.snapshot() ?: return emptyList()
    return snapshot.connections.map { connection -> connection.toSavedGatewayUiState(snapshot.activeConnectionId) }
}
