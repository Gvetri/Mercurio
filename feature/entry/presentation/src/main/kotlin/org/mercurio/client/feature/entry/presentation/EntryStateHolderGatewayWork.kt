package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveSavedGatewayConnection
import org.mercurio.client.feature.entry.application.SwitchGatewayConnection
import org.mercurio.client.feature.entry.application.UpdateSavedGatewayConnection
import org.mercurio.client.feature.entry.application.UpdateSavedGatewayConnectionRequest
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.LocalDiagnosticEventType
import org.mercurio.client.feature.entry.domain.LocalDiagnosticStatus
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal suspend fun EntryStateHolder.runGatewaySwitch(
    switchUseCase: SwitchGatewayConnection,
    connectionId: ConnectionId,
) {
    try {
        pendingRemovalJob?.join()
        val previousConnectionId = savedConnectionRepository?.activeConnection()?.id
        releaseForConnectionSwitch(previousConnectionId)
        val connection = switchUseCase.execute(connectionId)
        val capabilities = verifyActiveConnectionForSwitch(connection)
        connectActiveGateway(connection, capabilities, navigateToSessions = true)
    } catch (error: CancellationException) {
        throw error
    } catch (error: GatewayException) {
        showGatewaySwitchFailure(error.category.toUserFacingCategory())
    } catch (_: GatewayConnectionPersistenceException) {
        showGatewaySwitchFailure(EntryErrorCategory.CREDENTIAL_STORAGE_FAILED)
    } catch (_: Exception) {
        showGatewaySwitchFailure(EntryErrorCategory.GATEWAY_REQUEST_FAILED)
    }
}

internal suspend fun EntryStateHolder.runGatewayDetailUpdate(
    updateUseCase: UpdateSavedGatewayConnection,
    detail: GatewayDetailUiState,
) {
    applyStateChange {
        val current = mutableUiState.value.gatewayDetail
        if (current?.connectionId == detail.connectionId) {
            mutableUiState.value =
                mutableUiState.value.copy(
                    gatewayDetail = current.copy(isVerifying = true, isSaving = false, errorCategory = null),
                )
        }
    }
    try {
        pendingRemovalJob?.join()
        val result =
            updateUseCase.execute(
                UpdateSavedGatewayConnectionRequest(
                    connectionId = detail.connectionId,
                    machineLabel = detail.machineLabel,
                    bearerCredential = detail.credential,
                ),
            )
        applyUpdatedGatewayDetail(detail.connectionId, result.connection)
        reconnectUpdatedActiveConnection(detail.connectionId, result.connection, result.capabilities)
    } catch (error: CancellationException) {
        throw error
    } catch (error: GatewayException) {
        showGatewayDetailFailure(detail.connectionId, error.category.toUserFacingCategory())
    } catch (_: GatewayConnectionPersistenceException) {
        showGatewayDetailFailure(detail.connectionId, EntryErrorCategory.CREDENTIAL_STORAGE_FAILED)
    } catch (_: Exception) {
        showGatewayDetailFailure(detail.connectionId, EntryErrorCategory.GATEWAY_REQUEST_FAILED)
    }
}

internal suspend fun EntryStateHolder.runGatewayDetailRemoval(
    removeUseCase: RemoveSavedGatewayConnection,
    connectionId: ConnectionId,
) {
    try {
        pendingRemovalJob?.join()
        val removingActive = savedConnectionRepository?.activeConnection()?.id == connectionId
        if (removingActive) releaseForConnectionSwitch(connectionId)
        removeUseCase.execute(connectionId)
        val nextActive = savedConnectionRepository?.activeConnection()
        finishGatewayRemoval(removingActive, nextActive)
    } catch (error: CancellationException) {
        throw error
    } catch (error: GatewayException) {
        showGatewaySwitchFailure(error.category.toUserFacingCategory())
    } catch (_: GatewayConnectionPersistenceException) {
        showGatewaySwitchFailure(EntryErrorCategory.CREDENTIAL_STORAGE_FAILED)
    } catch (_: Exception) {
        showGatewaySwitchFailure(EntryErrorCategory.GATEWAY_REQUEST_FAILED)
    }
}

internal suspend fun EntryStateHolder.releaseForConnectionSwitch(connectionId: ConnectionId?): Long {
    val released = releaseGatewayConnectionState(connectionId)
    released.jobs.forEach(Job::cancel)
    released.observations.forEach(RunEventObservation::close)
    persistPendingCreatesOffThread(released.pendingCreates)
    applyStateChange {
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList = null,
                isConnected = false,
            )
    }
    return connectionGeneration
}

internal suspend fun EntryStateHolder.connectActiveGateway(
    connection: SavedGatewayConnection,
    capabilities: GatewayCapabilities,
    navigateToSessions: Boolean,
) {
    val credential = connection.credential ?: throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
    val generation = connectionGeneration
    val endpointState = mutableUiState.value.copy(endpoint = connection.apiOrigin, bearerCredential = credential)
    val gateway = connectVerifiedGateway(endpointState, connection.apiOrigin, generation, capabilities) ?: return
    applyStateChange {
        if (connectionGeneration == generation) {
            val current = mutableUiState.value
            mutableUiState.value =
                current.copy(
                    endpoint = connection.apiOrigin,
                    bearerCredential = credential,
                    gatewayRoute = if (navigateToSessions) null else current.gatewayRoute,
                    gatewayDetail = if (navigateToSessions) null else current.gatewayDetail,
                    isSettingsOpen = if (navigateToSessions) false else current.isSettingsOpen,
                    savedGateways = savedGatewayUiStates(),
                )
        }
    }
    recordDiagnostic(LocalDiagnosticEventType.GATEWAY_CONNECTION_VERIFICATION, LocalDiagnosticStatus.SUCCEEDED)
    flushPendingRecoveryEntries(connectionScopeId(connection.apiOrigin))
    startRunRecovery(generation)
    loadInitialSessions(gateway)
}

internal suspend fun EntryStateHolder.showGatewaySwitchFailure(category: EntryErrorCategory) {
    recordDiagnostic(LocalDiagnosticEventType.GATEWAY_CONNECTION_VERIFICATION, LocalDiagnosticStatus.FAILED)
    applyStateChange {
        mutableUiState.value =
            mutableUiState.value.copy(
                isVerifying = false,
                isSaving = false,
                errorCategory = category,
                savedGateways = savedGatewayUiStates(),
            )
    }
}

internal fun EntryStateHolder.applyEmptyGatewayState() {
    val current = mutableUiState.value
    updateRunRecoveryConnection?.invoke(null)
    mutableUiState.value =
        EntryState()
            .toUiState()
            .copy(
                clientVersion = current.clientVersion,
                buildNumber = current.buildNumber,
                installSource = current.installSource,
                autoLoadImages = current.autoLoadImages,
                runStatusNotifications = current.runStatusNotifications,
                appLock = current.appLock,
                textSettings = current.textSettings,
                isErrorReportingConsentRequired = current.isErrorReportingConsentRequired,
                errorReportingConsent = current.errorReportingConsent,
                isErrorReportingConfigured = current.isErrorReportingConfigured,
                isSettingsOpen = true,
                gatewayRoute = GatewayRoute.List,
                gatewayDetail = null,
                savedGateways = emptyList(),
                errorCategory = null,
            )
}
