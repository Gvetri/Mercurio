package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.DashboardSignInResult
import org.mercurio.client.feature.entry.application.LoadDashboardProfilesResult
import org.mercurio.client.feature.entry.application.ProbeDashboardStatus
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignInToDashboardRequest
import org.mercurio.client.feature.entry.application.SignOutOfDashboard
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

internal fun EntryStateHolder.resolveDetailDashboardAuth(connectionId: ConnectionId) {
    resetDetailDashboardAuth()
    val detail = mutableUiState.value.gatewayDetail?.takeIf { value -> value.connectionId == connectionId }
    val connection = savedConnectionRepository?.connections()?.firstOrNull { saved -> saved.id == connectionId }
    val probe = probeDashboardStatus
    if (detail == null || connection == null || probe == null) return
    val generation = detailDashboardGeneration
    val origin = connection.dashboardOrigin ?: connection.apiOrigin
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runDetailDashboardProbe(connectionId, origin, probe, generation)
        }
    detailDashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.resetDetailDashboardAuth() {
    detailDashboardAuthJob?.cancel()
    detailDashboardAuthJob = null
    detailDashboardGeneration += 1
    detailDashboardAuthContext = null
}

internal fun EntryStateHolder.startDetailDashboardSignIn() {
    val state = mutableUiState.value
    val detail =
        state.gatewayDetail?.takeIf { value -> value.dashboardAuth != DashboardAuthUiState.WaitingForBrowser }
            ?: return
    val start = detailSignInStart() ?: return
    detailDashboardAuthJob?.cancel()
    detailDashboardGeneration += 1
    val generation = detailDashboardGeneration
    mutableUiState.value =
        state.copy(gatewayDetail = detail.copy(dashboardAuth = DashboardAuthUiState.WaitingForBrowser))
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runDetailDashboardSignIn(start.signIn, start.request, detail.connectionId, generation)
        }
    detailDashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.signOutDashboardOfDetail() {
    val state = mutableUiState.value
    val detail =
        state.gatewayDetail?.takeIf { value -> value.dashboardAuth is DashboardAuthUiState.SignedIn } ?: return
    val start =
        signOutOfDashboard?.let { signOut ->
            detailDashboardAuthContext?.let { context -> DetailSignOutStart(signOut, context) }
        } ?: return
    detailDashboardAuthJob?.cancel()
    detailDashboardGeneration += 1
    val generation = detailDashboardGeneration
    val connectionId = detail.connectionId
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runCatching { start.signOut.execute(start.context.instance.key) }
            applyStateChange {
                clearLastDashboardProfiles()
                applyDetailDashboardAuth(connectionId, generation, DashboardAuthUiState.SignedOut)
            }
        }
    detailDashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.cancelDetailDashboardSignIn() {
    val state = mutableUiState.value
    val detail =
        state.gatewayDetail?.takeIf { value -> value.dashboardAuth == DashboardAuthUiState.WaitingForBrowser } ?: return
    detailDashboardAuthJob?.cancel()
    detailDashboardAuthJob = null
    detailDashboardGeneration += 1
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(dashboardAuth = DashboardAuthUiState.SignedOut))
}

private suspend fun EntryStateHolder.runDetailDashboardProbe(
    connectionId: ConnectionId,
    origin: String,
    probe: ProbeDashboardStatus,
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
    val available = result as? DashboardStatusProbeResult.Available
    val flows = available?.status?.authFlows?.takeIf { value -> DashboardAuthFlow.NATIVE_PKCE in value }
    val connection = savedConnectionRepository?.connections()?.firstOrNull { saved -> saved.id == connectionId }
    if (available == null || flows == null || connection == null) return
    val context =
        DetailDashboardAuthContext(
            instance = connection.instance,
            dashboardOrigin = connection.dashboardOrigin ?: available.dashboardOrigin,
            authFlows = flows,
            gatewayMode = available.status.gatewayMode,
            gatewayRunning = available.status.gatewayRunning,
        )
    val loader = loadDashboardProfiles
    val loaded =
        if (loader == null) {
            null
        } else {
            runCatching { loader.execute(context.instance.key) }.getOrNull()
        }
    applyStateChange { applyDetailProbeResult(connectionId, context, loaded, generation) }
}

private fun EntryStateHolder.applyDetailProbeResult(
    connectionId: ConnectionId,
    context: DetailDashboardAuthContext,
    loaded: LoadDashboardProfilesResult?,
    generation: Long,
) {
    val state = mutableUiState.value
    val detail = state.gatewayDetail?.takeIf { value -> value.connectionId == connectionId } ?: return
    if (detailDashboardGeneration != generation) return
    if (loaded is LoadDashboardProfilesResult.Loaded) {
        rememberDashboardProfiles(context.instance.key, loaded.profiles)
    }
    detailDashboardAuthContext = context
    mutableUiState.value =
        state.copy(
            gatewayDetail =
                detail.copy(
                    dashboardAuth = loaded.toDashboardAuthUiState(lastDashboardProfilesFor(context.instance.key)),
                    dashboardGatewayMode = context.gatewayMode,
                    dashboardGatewayRunning = context.gatewayRunning,
                ),
        )
}

private suspend fun EntryStateHolder.runDetailDashboardSignIn(
    signIn: SignInToDashboard,
    request: SignInToDashboardRequest,
    connectionId: ConnectionId,
    generation: Long,
) {
    val result =
        try {
            signIn.execute(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DashboardSignInResult.Failed
        }
    applyStateChange {
        applyDetailDashboardAuth(connectionId, generation, result.toDashboardAuthUiState(), request.instance.key)
    }
}

private fun EntryStateHolder.applyDetailDashboardAuth(
    connectionId: ConnectionId,
    generation: Long,
    auth: DashboardAuthUiState,
    instanceKey: String? = null,
) {
    val state = mutableUiState.value
    val detail = state.gatewayDetail?.takeIf { value -> value.connectionId == connectionId } ?: return
    if (detailDashboardGeneration != generation) return
    if (instanceKey != null && auth is DashboardAuthUiState.SignedIn) {
        rememberDashboardProfiles(instanceKey, auth.profiles)
    }
    mutableUiState.value = state.copy(gatewayDetail = detail.copy(dashboardAuth = auth))
}

private fun EntryStateHolder.detailSignInStart(): DetailSignInStart? =
    detailDashboardAuthContext
        ?.takeIf { context -> DashboardAuthFlow.NATIVE_PKCE in context.authFlows }
        ?.let { context ->
            signInToDashboard?.let { signIn ->
                DetailSignInStart(
                    signIn,
                    SignInToDashboardRequest(context.instance, context.dashboardOrigin, context.authFlows),
                )
            }
        }

private data class DetailSignInStart(
    val signIn: SignInToDashboard,
    val request: SignInToDashboardRequest,
)

private data class DetailSignOutStart(
    val signOut: SignOutOfDashboard,
    val context: DetailDashboardAuthContext,
)
