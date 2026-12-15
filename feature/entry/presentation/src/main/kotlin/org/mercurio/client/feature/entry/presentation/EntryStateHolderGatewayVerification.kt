package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.AddSavedGatewayConnection
import org.mercurio.client.feature.entry.application.AddSavedGatewayConnectionRequest
import org.mercurio.client.feature.entry.application.SavedGatewayConnectionVerification
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.LocalDiagnosticEventType
import org.mercurio.client.feature.entry.domain.LocalDiagnosticStatus
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal fun EntryStateHolder.startProfileAwareVerification(): Boolean {
    val addUseCase = addSavedGatewayConnection
    val state = mutableUiState.value
    if (addUseCase == null || state.isChangingCredential) return false
    if (!state.blocksVerification()) {
        verificationJob?.cancel()
        reverificationJob?.cancel()
        reverificationJob = null
        val requestConnectionGeneration = connectionGeneration
        mutableUiState.value = state.copy(isVerifying = true, errorCategory = null)
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                runProfileAwareVerification(addUseCase, state, requestConnectionGeneration)
            }
        verificationJob = job
        job.start()
    }
    return true
}

internal suspend fun EntryStateHolder.runProfileAwareVerification(
    addUseCase: AddSavedGatewayConnection,
    state: EntryUiState,
    requestConnectionGeneration: Long,
) {
    try {
        pendingRemovalJob?.join()
        val previousConnectionId = savedConnectionRepository?.activeConnection()?.id
        val result = verifyProfileAwareTarget(addUseCase, state)
        connectProfileAwareGateway(result, state, previousConnectionId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: GatewayException) {
        showFailure(error.category.toUserFacingCategory(), requestConnectionGeneration)
    } catch (_: GatewayConnectionPersistenceException) {
        showFailure(EntryErrorCategory.CREDENTIAL_STORAGE_FAILED, requestConnectionGeneration)
    } catch (_: Exception) {
        showFailure(EntryErrorCategory.GATEWAY_REQUEST_FAILED, requestConnectionGeneration)
    }
}

private fun EntryStateHolder.verifyProfileAwareTarget(
    addUseCase: AddSavedGatewayConnection,
    state: EntryUiState,
): SavedGatewayConnectionVerification {
    val active = savedConnectionRepository?.activeConnection()
    val normalizedEndpoint = runCatching { normalizeGatewayEndpoint(state.endpoint) }.getOrNull()
    val requestedProfile = state.profileName.trim().ifEmpty { SavedGatewayConnection.DEFAULT_PROFILE_NAME }
    val reconnectTarget =
        active?.takeIf { connection ->
            state.gatewayRoute != GatewayRoute.Add &&
                state.isGatewayConnectionConfigured &&
                connection.apiOrigin == normalizedEndpoint &&
                (state.profileName.isBlank() || connection.profileName == requestedProfile)
        }
    val verifier = savedConnectionVerifier
    return if (reconnectTarget != null && verifier != null) {
        val updated = reconnectTarget.copy(credential = state.bearerCredential)
        SavedGatewayConnectionVerification(updated, verifier.execute(updated))
    } else {
        val discovery = state.gatewayDiscovery as? GatewayDiscoveryUiState.Available
        addUseCase.execute(
            AddSavedGatewayConnectionRequest(
                endpoint = state.endpoint,
                profileName = state.profileName,
                machineLabel = state.machineLabel,
                bearerCredential = state.bearerCredential,
                installId = discovery?.installId,
                dashboardOrigin = discovery?.dashboardOrigin,
            ),
        )
    }
}

private suspend fun EntryStateHolder.connectProfileAwareGateway(
    result: SavedGatewayConnectionVerification,
    state: EntryUiState,
    previousConnectionId: ConnectionId?,
) {
    val connection = result.connection
    val credential = connection.credential ?: throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
    val addingFromList = state.gatewayRoute == GatewayRoute.Add
    val generation =
        if (addingFromList) {
            verificationJob = null
            releaseForConnectionSwitch(previousConnectionId)
        } else {
            connectionGeneration
        }
    val endpointState = mutableUiState.value.copy(endpoint = connection.apiOrigin, bearerCredential = credential)
    val gateway = connectVerifiedGateway(endpointState, connection.apiOrigin, generation, result.capabilities) ?: return
    applyStateChange {
        if (connectionGeneration == generation) {
            discoveryJob?.cancel()
            discoveryJob = null
            discoveryGeneration += 1
            val current = mutableUiState.value
            mutableUiState.value =
                current.copy(
                    endpoint = connection.apiOrigin,
                    bearerCredential = credential,
                    gatewayRoute = if (addingFromList) null else current.gatewayRoute,
                    gatewayDetail = null,
                    isSettingsOpen = if (addingFromList) false else current.isSettingsOpen,
                    profileName = "",
                    machineLabel = "",
                    gatewayDiscovery = GatewayDiscoveryUiState.Idle,
                    savedGateways = savedGatewayUiStates(),
                )
        }
    }
    recordDiagnostic(LocalDiagnosticEventType.GATEWAY_CONNECTION_VERIFICATION, LocalDiagnosticStatus.SUCCEEDED)
    flushPendingRecoveryEntries(connectionScopeId(connection.apiOrigin))
    startRunRecovery(generation)
    loadInitialSessions(gateway)
}
