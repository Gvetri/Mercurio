package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.LocalDiagnosticEventType
import org.mercurio.client.feature.entry.domain.LocalDiagnosticStatus
import org.mercurio.client.feature.entry.domain.ModelGatewayPort
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.modelCatalogSurface
import org.mercurio.client.feature.entry.domain.reasoningStreamingEnabled
import org.mercurio.client.feature.entry.domain.runControl
import org.mercurio.client.feature.entry.domain.runsIdempotencyEnabled
import org.mercurio.client.feature.entry.domain.toolProgressEventsEnabled
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GATEWAY_FACTS_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun EntryUiState.blocksVerification(): Boolean =
    !connectionSetupRequested ||
        isVerifying ||
        isSaving ||
        (isConnected && !isChangingCredential && gatewayRoute != GatewayRoute.Add)

internal suspend fun EntryStateHolder.runVerification(
    verifier: VerifyGatewayConnection,
    state: EntryUiState,
    requestConnectionGeneration: Long,
) {
    try {
        pendingRemovalJob?.join()
        val capabilities =
            verifier.executeWithoutPersistence(
                endpoint = state.endpoint,
                bearerCredential = state.bearerCredential,
            )
        val normalizedEndpoint = normalizeGatewayEndpoint(state.endpoint)
        if (!persistVerifiedCredential(verifier, state, requestConnectionGeneration, normalizedEndpoint)) return
        val gateway = connectVerifiedGateway(state, normalizedEndpoint, requestConnectionGeneration, capabilities)
        recordDiagnostic(
            LocalDiagnosticEventType.GATEWAY_CONNECTION_VERIFICATION,
            LocalDiagnosticStatus.SUCCEEDED,
        )
        flushPendingRecoveryEntries(connectionScopeId(normalizedEndpoint))
        startRunRecovery(requestConnectionGeneration)
        gateway?.let(::loadInitialSessions)
    } catch (error: CancellationException) {
        throw error
    } catch (error: GatewayException) {
        showFailure(error.category.toUserFacingCategory(), requestConnectionGeneration)
    } catch (_: GatewayConnectionPersistenceException) {
        showFailure(
            EntryErrorCategory.CREDENTIAL_STORAGE_FAILED,
            requestConnectionGeneration,
        )
    } catch (_: Exception) {
        showFailure(EntryErrorCategory.GATEWAY_REQUEST_FAILED, requestConnectionGeneration)
    }
}

internal suspend fun EntryStateHolder.persistVerifiedCredential(
    verifier: VerifyGatewayConnection,
    state: EntryUiState,
    requestConnectionGeneration: Long,
    normalizedEndpoint: String,
): Boolean {
    val canPersist =
        applyStateChange {
            if (connectionGeneration == requestConnectionGeneration) {
                mutableUiState.value = mutableUiState.value.copy(isVerifying = false, isSaving = true)
                true
            } else {
                false
            }
        }
    if (!canPersist) return false
    return run {
        val stillCurrent =
            connectionGeneration == requestConnectionGeneration
        if (!stillCurrent) {
            false
        } else {
            verifier.persist(
                endpoint = normalizedEndpoint,
                bearerCredential = state.bearerCredential,
            )
            true
        }
    }
}

internal suspend fun EntryStateHolder.connectVerifiedGateway(
    state: EntryUiState,
    normalizedEndpoint: String,
    requestConnectionGeneration: Long,
    capabilities: GatewayCapabilities,
): SessionGatewayPort? =
    applyStateChange {
        if (connectionGeneration != requestConnectionGeneration) {
            null
        } else {
            val gateway =
                sessionGatewayFactory?.invoke(
                    normalizedEndpoint,
                    state.bearerCredential,
                )
            updateRunRecoveryConnection?.invoke(connectionScopeId(normalizedEndpoint))
            sessionGateway = gateway
            runGateway =
                runGatewayFactory?.invoke(
                    normalizedEndpoint,
                    state.bearerCredential,
                ) ?: (gateway as? RunGatewayPort)
            catalogGateway = (runGateway as? ModelGatewayPort) ?: (gateway as? ModelGatewayPort)
            runControl = capabilities.runControl()
            runsIdempotencyEnabled = capabilities.runsIdempotencyEnabled()
            toolProgressEvents = capabilities.toolProgressEventsEnabled()
            reasoningStreaming = capabilities.reasoningStreamingEnabled()
            credentialBeforeRotation = null
            applyConnectedGatewayState(normalizedEndpoint, capabilities, gateway)
            gateway
        }
    }

private fun EntryStateHolder.applyConnectedGatewayState(
    normalizedEndpoint: String,
    capabilities: GatewayCapabilities,
    gateway: SessionGatewayPort?,
) {
    resetDashboardAuth()
    mutableUiState.value =
        mutableUiState.value.copy(
            endpoint = normalizedEndpoint,
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Resource(R.string.entry_supporting_connected),
            actionLabel = UiText.Resource(R.string.entry_action_connected),
            isChangingCredential = false,
            isVerifying = false,
            isSaving = false,
            isConnected = true,
            isGatewayConnectionConfigured = true,
            gatewayFacts =
                UiText.Resource(
                    R.string.gateway_facts_verified,
                    listOf(LocalTime.now().format(GATEWAY_FACTS_TIME_FORMAT)),
                ),
            errorCategory = null,
            inboundLinkNotice = null,
            gatewayDiscovery = GatewayDiscoveryUiState.Idle,
            sessionList =
                gateway?.let {
                    SessionListUiState(
                        isLoading = true,
                        showFirstUseGuidance = true,
                        modelPicker =
                            ModelPickerUiState(
                                capabilityKnown = true,
                                catalogSurface = capabilities.modelCatalogSurface(),
                            ),
                        runControl = capabilities.runControl(),
                        toolProgressEvents = toolProgressEvents,
                        reasoningStreaming = reasoningStreaming,
                    )
                },
        )
}

internal suspend fun EntryStateHolder.showFailure(
    category: EntryErrorCategory,
    requestConnectionGeneration: Long,
) {
    recordDiagnostic(
        LocalDiagnosticEventType.GATEWAY_CONNECTION_VERIFICATION,
        LocalDiagnosticStatus.FAILED,
    )
    applyStateChange {
        if (connectionGeneration == requestConnectionGeneration) {
            mutableUiState.value =
                mutableUiState.value.copy(
                    isVerifying = false,
                    isSaving = false,
                    errorCategory = category,
                )
        }
    }
}

internal fun EntryStateHolder.removeGatewayConnection() {
    val released = releaseGatewayConnection()
    released.jobs.forEach(Job::cancel)
    released.observations.forEach(RunEventObservation::close)
}

internal fun EntryStateHolder.releaseGatewayConnection(): ReleasedConnectionState {
    val connectionId = connectionScopeOrNull()
    credentialBeforeRotation = null
    val released =
        run {
            val releasedState = releaseGatewayConnectionState()
            updateRunRecoveryConnection?.invoke(null)
            val current = mutableUiState.value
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
                    )
            releasedState
        }
    val persistence =
        persistenceScope.launch(start = CoroutineStart.LAZY) {
            runCatchingSuspend { writePendingCreateMarkers(released.pendingCreates) }
            runCatchingSuspend { removeGatewayConnectionUseCase?.execute() }
            if (connectionId != null) {
                runCatchingSuspend { clearConnectionStores(connectionId) }
            }
        }
    pendingRemovalJob = persistence
    persistence.start()
    return released
}

internal fun EntryStateHolder.releaseGatewayConnectionState(
    connectionId: ConnectionId? = connectionScopeOrNull(),
): ReleasedConnectionState =
    run {
        rememberUnresolvedSessionMutations(connectionId ?: connectionScopeId())
        sessionRequestGeneration += 1
        connectionGeneration += 1
        val supersededJobs =
            listOfNotNull(
                verificationJob,
                reverificationJob,
                sessionJob,
                recoveryJob,
                discoveryJob,
                dashboardAuthJob,
                detailDashboardAuthJob,
            )
        verificationJob = null
        reverificationJob = null
        sessionJob = null
        recoveryJob = null
        discoveryJob = null
        dashboardAuthJob = null
        detailDashboardAuthJob = null
        dashboardAuthGeneration += 1
        detailDashboardGeneration += 1
        detailDashboardAuthContext = null
        discoveryGeneration += 1
        val pendingCreates = pendingCreateSnapshot()
        pendingCreateStarted.clear()
        pendingCreateSessions.clear()
        sessionGateway = null
        runGateway = null
        catalogGateway = null
        mutationOwners.clear()
        val connectionRecoveryJobsToCancel = connectionRecoveryJobs.toList()
        clearRecoveryState()
        clearSessionDraftAndRunState()
        val observationsToClose = runObservations.values.toList()
        val requestJobs = collectAndClearRequestJobs()
        ReleasedConnectionState(
            jobs = requestJobs + supersededJobs + connectionRecoveryJobsToCancel,
            observations = observationsToClose,
            pendingCreates = pendingCreates,
        )
    }
