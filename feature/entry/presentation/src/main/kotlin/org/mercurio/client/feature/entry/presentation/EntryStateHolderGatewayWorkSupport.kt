package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal fun EntryStateHolder.verifyActiveConnectionForSwitch(
    connection: SavedGatewayConnection,
): GatewayCapabilities =
    savedConnectionVerifier?.execute(connection)
        ?: throw GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)

internal suspend fun EntryStateHolder.applyUpdatedGatewayDetail(
    connectionId: ConnectionId,
    connection: SavedGatewayConnection,
) {
    applyStateChange {
        val current = mutableUiState.value
        val detail = current.gatewayDetail
        if (detail?.connectionId == connectionId) {
            mutableUiState.value =
                current.copy(
                    gatewayDetail = detail.afterUpdate(connection),
                    savedGateways = savedGatewayUiStates(),
                )
        }
    }
}

internal suspend fun EntryStateHolder.reconnectUpdatedActiveConnection(
    connectionId: ConnectionId,
    connection: SavedGatewayConnection,
    capabilities: GatewayCapabilities,
) {
    if (savedConnectionRepository?.activeConnection()?.id != connectionId) return
    if (mutableUiState.value.gatewayRoute !is GatewayRoute.Detail) return
    releaseForConnectionSwitch(connectionId)
    connectActiveGateway(connection, capabilities, navigateToSessions = false)
}

internal suspend fun EntryStateHolder.finishGatewayRemoval(
    removingActive: Boolean,
    nextActive: SavedGatewayConnection?,
) {
    if (!removingActive) {
        applyStateChange {
            mutableUiState.value =
                mutableUiState.value.copy(
                    gatewayRoute = GatewayRoute.List,
                    gatewayDetail = null,
                    savedGateways = savedGatewayUiStates(),
                )
        }
        return
    }
    if (nextActive == null) {
        applyStateChange { applyEmptyGatewayState() }
        return
    }
    applyStateChange {
        mutableUiState.value =
            mutableUiState.value.copy(
                gatewayRoute = GatewayRoute.List,
                gatewayDetail = null,
                savedGateways = savedGatewayUiStates(),
            )
    }
    val capabilities = verifyActiveConnectionForSwitch(nextActive)
    connectActiveGateway(nextActive, capabilities, navigateToSessions = true)
}

internal suspend fun EntryStateHolder.showGatewayDetailFailure(
    connectionId: ConnectionId,
    category: EntryErrorCategory,
) {
    applyStateChange {
        val current = mutableUiState.value
        val detail = current.gatewayDetail
        if (detail?.connectionId == connectionId) {
            mutableUiState.value =
                current.copy(
                    gatewayDetail =
                        detail.copy(
                            isVerifying = false,
                            isSaving = false,
                            errorCategory = category,
                        ),
                )
        }
    }
}
