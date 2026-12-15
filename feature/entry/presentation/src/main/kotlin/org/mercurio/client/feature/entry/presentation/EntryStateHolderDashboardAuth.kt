package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.DashboardSignInResult
import org.mercurio.client.feature.entry.application.LoadDashboardProfilesResult
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignInToDashboardRequest
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.feature.entry.domain.InstanceIdentity

internal fun EntryStateHolder.dispatchGatewayDashboardAuthEvent(event: GatewayUiEvent.DashboardAuth) {
    when (event) {
        is GatewayUiEvent.DashboardAuth.SignInClicked -> startAddDashboardSignIn()
        is GatewayUiEvent.DashboardAuth.CancelSignInClicked -> cancelDashboardSignIn()
        is GatewayUiEvent.DashboardAuth.SignOutClicked -> signOutDashboardOfAddForm()
        is GatewayUiEvent.DashboardAuth.DetailSignInClicked -> startDetailDashboardSignIn()
        is GatewayUiEvent.DashboardAuth.DetailSignOutClicked -> signOutDashboardOfDetail()
    }
}

internal fun EntryStateHolder.startAddDashboardSignIn() {
    val state = mutableUiState.value
    if (state.dashboardAuth is DashboardAuthUiState.WaitingForBrowser) return
    val discovery = state.gatewayDiscovery as? GatewayDiscoveryUiState.Available
    val start =
        discovery
            ?.let(::addDashboardSignInRequest)
            ?.let { request -> signInToDashboard?.let { signIn -> SignInStart(signIn, request) } }
            ?: return
    dashboardAuthJob?.cancel()
    dashboardAuthGeneration += 1
    val generation = dashboardAuthGeneration
    mutableUiState.value = state.copy(dashboardAuth = DashboardAuthUiState.WaitingForBrowser)
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runAddDashboardSignIn(start.signIn, start.request, generation)
        }
    dashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.cancelDashboardSignIn() {
    val state = mutableUiState.value
    if (state.dashboardAuth == DashboardAuthUiState.WaitingForBrowser) {
        dashboardAuthJob?.cancel()
        dashboardAuthJob = null
        dashboardAuthGeneration += 1
        mutableUiState.value = state.copy(dashboardAuth = DashboardAuthUiState.SignedOut)
    }
    cancelDetailDashboardSignIn()
}

internal fun EntryStateHolder.signOutDashboardOfAddForm() {
    val state = mutableUiState.value
    val discovery = state.gatewayDiscovery as? GatewayDiscoveryUiState.Available
    val signOut = signOutOfDashboard
    if (discovery == null || signOut == null || state.dashboardAuth !is DashboardAuthUiState.SignedIn) return
    val instanceKey = InstanceIdentity(installId = discovery.installId, origin = discovery.dashboardOrigin).key
    dashboardAuthJob?.cancel()
    dashboardAuthGeneration += 1
    val generation = dashboardAuthGeneration
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            runCatching { signOut.execute(instanceKey) }
            applyStateChange {
                clearLastDashboardProfiles()
                if (dashboardAuthGeneration == generation) {
                    setAddDashboardAuth(DashboardAuthUiState.SignedOut)
                }
            }
        }
    dashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.resolveDashboardAuthForDiscovery(result: DashboardStatusProbeResult) {
    dashboardAuthJob?.cancel()
    dashboardAuthJob = null
    dashboardAuthGeneration += 1
    val generation = dashboardAuthGeneration
    val available = result as? DashboardStatusProbeResult.Available
    val instance =
        available
            ?.takeIf { value -> DashboardAuthFlow.NATIVE_PKCE in value.status.authFlows }
            ?.let { value -> InstanceIdentity(installId = value.status.installId, origin = value.dashboardOrigin) }
    val loader = loadDashboardProfiles
    setAddDashboardAuth(DashboardAuthUiState.Hidden)
    if (instance == null) return
    if (loader == null) {
        setAddDashboardAuth(DashboardAuthUiState.SignedOut)
        return
    }
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            val loaded = runCatching { loader.execute(instance.key) }.getOrNull()
            applyStateChange {
                if (dashboardAuthGeneration == generation) {
                    if (loaded is LoadDashboardProfilesResult.Loaded) {
                        rememberDashboardProfiles(instance.key, loaded.profiles)
                    }
                    setAddDashboardAuth(loaded.toDashboardAuthUiState(lastDashboardProfilesFor(instance.key)))
                }
            }
        }
    dashboardAuthJob = job
    job.start()
}

internal fun EntryStateHolder.resetDashboardAuth() {
    dashboardAuthJob?.cancel()
    dashboardAuthJob = null
    dashboardAuthGeneration += 1
    setAddDashboardAuth(DashboardAuthUiState.Hidden)
}

private suspend fun EntryStateHolder.runAddDashboardSignIn(
    signIn: SignInToDashboard,
    request: SignInToDashboardRequest,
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
    applyStateChange { applyAddDashboardSignInResult(result, request.instance.key, generation) }
}

private fun EntryStateHolder.applyAddDashboardSignInResult(
    result: DashboardSignInResult,
    instanceKey: String,
    generation: Long,
) {
    if (dashboardAuthGeneration != generation) return
    if (result is DashboardSignInResult.SignedIn) {
        rememberDashboardProfiles(instanceKey, result.profiles)
    }
    setAddDashboardAuth(result.toDashboardAuthUiState())
}

private fun addDashboardSignInRequest(discovery: GatewayDiscoveryUiState.Available): SignInToDashboardRequest? =
    if (DashboardAuthFlow.NATIVE_PKCE in discovery.authFlows) {
        SignInToDashboardRequest(
            instance = InstanceIdentity(installId = discovery.installId, origin = discovery.dashboardOrigin),
            dashboardOrigin = discovery.dashboardOrigin,
            authFlows = discovery.authFlows,
        )
    } else {
        null
    }

private fun EntryStateHolder.setAddDashboardAuth(auth: DashboardAuthUiState) {
    val state = mutableUiState.value
    if (state.dashboardAuth != auth) {
        mutableUiState.value = state.copy(dashboardAuth = auth)
    }
}

private data class SignInStart(
    val signIn: SignInToDashboard,
    val request: SignInToDashboardRequest,
)
