package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.ProbeDashboardStatus
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

internal fun EntryStateHolder.dispatchGatewayDiscoveryEvent(event: GatewayUiEvent.Discovery) {
    when (event) {
        is GatewayUiEvent.Discovery.RetryProfileDiscoveryClicked -> retryProfileDiscovery()
        is GatewayUiEvent.Discovery.DiscoveredProfileSelected -> updateGatewayProfile(event.profileName)
        is GatewayUiEvent.Discovery.ChooseAnotherProfileClicked -> chooseAnotherProfile()
    }
}

internal fun EntryStateHolder.retryProfileDiscovery() {
    val state = mutableUiState.value
    if (state.isVerifying || state.isSaving) return
    refreshGatewayDiscovery()
}

internal fun EntryStateHolder.chooseAnotherProfile() {
    val state = mutableUiState.value
    mutableUiState.value = state.copy(profileName = "", errorCategory = null)
}

internal fun EntryStateHolder.refreshGatewayDiscovery() {
    val state = mutableUiState.value
    val origin = runCatching { normalizeGatewayEndpoint(state.endpoint) }.getOrNull()
    discoveryJob?.cancel()
    discoveryJob = null
    discoveryGeneration += 1
    resetDashboardAuth()
    val fresh = mutableUiState.value
    val probe = probeDashboardStatus
    if (origin == null || probe == null) {
        if (fresh.gatewayDiscovery != GatewayDiscoveryUiState.Idle) {
            mutableUiState.value = fresh.copy(gatewayDiscovery = GatewayDiscoveryUiState.Idle)
        }
        return
    }
    val generation = discoveryGeneration
    mutableUiState.value = fresh.copy(gatewayDiscovery = GatewayDiscoveryUiState.Loading)
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runGatewayDiscoveryProbe(probe, origin, generation)
        }
    discoveryJob = job
    job.start()
}

internal suspend fun EntryStateHolder.runGatewayDiscoveryProbe(
    probe: ProbeDashboardStatus,
    origin: String,
    generation: Long,
) {
    val result =
        try {
            probe.execute(origin)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DashboardStatusProbeResult.Unavailable
        }
    applyStateChange { applyGatewayDiscoveryResult(result, generation) }
}

internal fun EntryStateHolder.clearGatewayDiscovery() {
    discoveryJob?.cancel()
    discoveryJob = null
    discoveryGeneration += 1
    resetDashboardAuth()
    val state = mutableUiState.value
    if (state.gatewayDiscovery != GatewayDiscoveryUiState.Idle) {
        mutableUiState.value = state.copy(gatewayDiscovery = GatewayDiscoveryUiState.Idle)
    }
}

private fun EntryStateHolder.applyGatewayDiscoveryResult(
    result: DashboardStatusProbeResult,
    generation: Long,
) {
    if (discoveryGeneration != generation) return
    val state = mutableUiState.value
    mutableUiState.value = state.copy(gatewayDiscovery = result.toGatewayDiscoveryUiState())
    resolveDashboardAuthForDiscovery(result)
}

private fun DashboardStatusProbeResult.toGatewayDiscoveryUiState(): GatewayDiscoveryUiState =
    when (this) {
        is DashboardStatusProbeResult.Available ->
            GatewayDiscoveryUiState.Available(
                dashboardOrigin = dashboardOrigin,
                installId = status.installId,
                version = status.version,
                gatewayMode = status.gatewayMode,
                profiles = status.profiles,
                gatewayRunning = status.gatewayRunning,
                authFlows = status.authFlows,
            )
        is DashboardStatusProbeResult.UngatedRefused -> GatewayDiscoveryUiState.UngatedRefused
        DashboardStatusProbeResult.Unavailable -> GatewayDiscoveryUiState.Unavailable
    }
