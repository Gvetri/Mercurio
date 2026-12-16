package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.ModelGatewayPort
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.NightlyArtifact
import org.mercurio.client.feature.entry.domain.NightlyUpdateOffer
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunControlAvailability
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.toRunPresentationState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class EntryStateHolder(
    initialState: EntryState,
    internal val verifyGatewayConnection: VerifyGatewayConnection? = null,
    internal val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    internal val sessionGatewayFactory: ((endpoint: String, bearerCredential: String) -> SessionGatewayPort)? = null,
    internal val runGatewayFactory: ((endpoint: String, bearerCredential: String) -> RunGatewayPort)? = null,
    dependencies: EntryStateHolderDependencies = EntryStateHolderDependencies(),
) {
    internal val initialState = initialState
    internal val loadEntryState = dependencies.loadEntryState
    internal val savedConnectionReverifier = dependencies.savedConnectionReverifier
    internal val errorReportingFactory = dependencies.errorReportingFactory
    internal val runRecoveryRegistry = dependencies.runRecoveryRegistry
    internal val activeConnectionId = dependencies.activeConnectionId
    internal val migrateLegacyScopedData = dependencies.migrateLegacyScopedData
    internal val updateRunRecoveryConnection = dependencies.updateRunRecoveryConnection
    internal val persistRunRecoveryEntry = dependencies.persistRunRecoveryEntry
    internal val removeRunRecoveryEntry = dependencies.removeRunRecoveryEntry
    internal val removeGatewayConnectionUseCase = dependencies.removeGatewayConnectionUseCase
    internal val runSubmissionUncertaintyStore = dependencies.runSubmissionUncertaintyStore
    internal val sessionDraftStore = dependencies.sessionDraftStore
    internal val modelSelectionStore = dependencies.modelSelectionStore
    internal val historyCacheStore = dependencies.historyCacheStore
    internal val onRunSubmissionCompleted = dependencies.onRunSubmissionCompleted
    internal val onRunSubmissionSettled = dependencies.onRunSubmissionSettled
    internal val requestRunStatusNotificationPermission = dependencies.requestRunStatusNotificationPermission
    internal val runStatusNotificationSettingsStore = dependencies.runStatusNotificationSettingsStore
    internal val imageLoadingSettingsStore = dependencies.imageLoadingSettingsStore
    internal val textSettingsStore = dependencies.textSettingsStore
    internal val runStatusNotificationPermission = dependencies.runStatusNotificationPermission
    internal val runStatusNotifier = dependencies.runStatusNotifier
    internal val localDiagnostics = dependencies.localDiagnostics
    internal var errorReporting = dependencies.errorReporting
    internal val errorReportingConsentStore = dependencies.errorReportingConsentStore
    internal val isErrorReportingConfigured = dependencies.isErrorReportingConfigured
    internal val appLock = dependencies.appLock
    internal val checkForNightlyUpdate = dependencies.checkForNightlyUpdate
    internal val downloadNightlyUpdate = dependencies.downloadNightlyUpdate
    internal val installNightlyUpdate = dependencies.installNightlyUpdate
    internal val recoverNightlyUpdate = dependencies.recoverNightlyUpdate
    internal val requestInstallPermissionSettings = dependencies.requestInstallPermissionSettings
    internal val requestAppRestart = dependencies.requestAppRestart
    internal val sendTimeoutMillis = dependencies.sendTimeoutMillis
    internal val stopReconcileTimeoutMillis = dependencies.stopReconcileTimeoutMillis
    internal val stateChangeDispatcher = dependencies.stateChangeDispatcher
    internal val savedConnectionRepository = dependencies.savedConnectionRepository
    internal val savedConnectionVerifier = dependencies.savedConnectionVerifier
    internal val addSavedGatewayConnection = dependencies.addSavedGatewayConnection
    internal val updateSavedGatewayConnection = dependencies.updateSavedGatewayConnection
    internal val switchGatewayConnection = dependencies.switchGatewayConnection
    internal val removeSavedGatewayConnection = dependencies.removeSavedGatewayConnection
    internal val probeDashboardStatus = dependencies.probeDashboardStatus
    internal val signInToDashboard = dependencies.signInToDashboard
    internal val loadDashboardProfiles = dependencies.loadDashboardProfiles
    internal val signOutOfDashboard = dependencies.signOutOfDashboard

    internal val startupApplied = CompletableDeferred<Unit>()

    init {
        require(sendTimeoutMillis > 0) { "sendTimeoutMillis must be positive." }
    }

    internal var mutableUiState: MutableStateFlow<EntryUiState> =
        MutableStateFlow(
            if (loadEntryState == null) {
                restoredUiState(initialState, errorReportingConsentStore?.read())
            } else {
                initialState.toUiState()
            },
        )
    val uiState: StateFlow<EntryUiState> = mutableUiState.asStateFlow()

    internal val persistenceScope: CoroutineScope = CoroutineScope(scope.coroutineContext + SupervisorJob())
    internal var verificationJob: Job? = null
    internal var reverificationJob: Job? = null
    internal var discoveryJob: Job? = null
    internal var discoveryGeneration = 0L
    internal var dashboardAuthJob: Job? = null
    internal var dashboardAuthGeneration = 0L
    internal var detailDashboardAuthJob: Job? = null
    internal var detailDashboardGeneration = 0L
    internal var detailDashboardAuthContext: DetailDashboardAuthContext? = null
    internal var lastDashboardProfilesKey: String? = null
    internal var lastDashboardProfiles: List<DashboardProfile> = emptyList()
    internal var updateCheckJob: Job? = null
    internal var updateDownloadJob: Job? = null
    internal var updateDownloadOffer: NightlyUpdateOffer? = null
    internal var updateInstallArtifact: NightlyArtifact? = null

    @Volatile
    internal var updateDownloadGeneration = 0L

    @Volatile
    internal var updateCheckGeneration = 0L
    internal var credentialBeforeRotation: String? = null

    @Volatile
    internal var pendingRemovalJob: Job? = null
    internal var gatewaySwitchJob: Job? = null
    internal var gatewayUpdateJob: Job? = null
    internal var gatewayRemovalJob: Job? = null
    internal var sessionJob: Job? = null
    internal var recoveryJob: Job? = null
    internal var sessionGateway: SessionGatewayPort? = null
    internal var runGateway: RunGatewayPort? = null
    internal var catalogGateway: ModelGatewayPort? = null
    internal var runControl: RunControlAvailability = RunControlAvailability.NONE
    internal var runsIdempotencyEnabled = false
    internal var toolProgressEvents = false
    internal var reasoningStreaming = false

    internal val promptStates = mutableMapOf<SessionId, MutableMap<String, PendingPromptUiState>>()
    internal val stopReconcileJobs = ConcurrentHashMap<SessionId, Job>()
    internal val localDiagnosticsClearInFlight = AtomicBoolean(false)
    internal var sessionRequestGeneration = 0L
    internal var connectionGeneration = 0L
    internal val mutationJobs = ConcurrentHashMap<SessionId, Job>()
    internal var nextMutationAttemptId = 0L
    internal val mutationOwners = ConcurrentHashMap<SessionId, SessionMutationRequest>()
    internal val runJobs = ConcurrentHashMap<SessionId, Job>()
    internal val sessionDrafts = ConcurrentHashMap<SessionId, String>()
    internal var pendingSharedText: String? = null
    internal val sessionDraftRevisions = ConcurrentHashMap<SessionId, Long>()
    internal val sessionSendErrors = mutableMapOf<SessionId, MessageSendErrorCategory>()
    internal val pendingRunDrafts = mutableMapOf<SessionId, PendingDraft>()
    internal val pendingDisconnectedRecoveryEntries = ConcurrentHashMap<ConnectionId, MutableSet<RunRecoveryEntry>>()
    internal val connectionRecoveryJobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    internal val connectionRecoverySessionCounts: MutableMap<SessionId, Int> = ConcurrentHashMap()
    internal val connectionRecoveryFailedSessions: MutableSet<SessionId> = ConcurrentHashMap.newKeySet()
    internal val recoverySessionCounts = ConcurrentHashMap<SessionId, Int>()
    internal var nextRecoveryClaimId = 0L
    internal var nextComposerFocusRequestId = 0L
    internal var inboundLinkListRequestInterrupted = false
    internal var isForeground = false
    internal var hasEnteredForeground = false
    internal var isUnlockPromptPending = false
    internal val recoveryClaims = ConcurrentHashMap<RecoveryEntryKey, RecoveryClaim>()
    internal val recoveryReconciledRunIds: MutableSet<RunId> = ConcurrentHashMap.newKeySet()
    internal val recoveryHandledEntries: MutableSet<RecoveryEntryKey> = ConcurrentHashMap.newKeySet()
    internal var recoveryLoadPending = false
    internal var recoveryLoadFailed = false
    internal val pendingCreateSessions = mutableMapOf<RecoverySessionKey, PendingCreateState>()
    internal val pendingCreateStarted = mutableSetOf<RecoverySessionKey>()

    internal val sessionRuns = mutableMapOf<SessionId, List<Run>>()
    internal val submittedRunInputs = mutableMapOf<RunId, String>()
    internal val submittedRunModelSelections = mutableMapOf<RunId, ModelSelection>()
    internal val unresolvedLocalRunIds = mutableMapOf<RecoverySessionKey, MutableSet<RunId>>()
    internal val unresolvedLocalRunAttempts = mutableMapOf<RecoverySessionKey, MutableMap<RunId, String>>()
    internal val authoritativeSessionHistoryGenerations = mutableMapOf<SessionId, Long>()
    internal val authoritativeSessionRuns = mutableMapOf<SessionId, List<Run>>()
    internal val runObservationJobs = mutableMapOf<SessionId, Job>()
    internal val runObservations = mutableMapOf<SessionId, RunEventObservation>()
    internal val runObservationRunIds = mutableMapOf<SessionId, RunId>()
    internal val pendingRunObservationRequests = mutableMapOf<SessionId, ObserverStartRequest>()
    internal val runObservationStates = mutableMapOf<SessionId, MutableMap<RunId, RunObservationState>>()
    internal val unresolvedSubmissionSessions = mutableSetOf<SessionId>()
    internal val ambiguousSubmissionSessions = mutableSetOf<SessionId>()
    internal val recoveryUnavailableSessions = mutableSetOf<SessionId>()
    internal val unresolvedSessionMutations = mutableMapOf<RecoverySessionKey, SessionMutationUiState>()
    internal val uncertainSendDrafts = mutableMapOf<SessionId, PendingDraft>()
    internal val uncertainSubmissionRunIds = mutableMapOf<SessionId, RunId>()
    internal val uncertainSubmissionAttemptIds = mutableMapOf<SessionId, String>()
    internal val pendingTimedOutSends = ConcurrentHashMap<SessionId, TimedOutSendRecovery>()
    internal val reconcilingSessions = mutableMapOf<SessionId, Long>()
    internal val unknownResolutionAttempts = mutableMapOf<Pair<SessionId, RunId>, Long>()
    internal val notifiedTerminalRunIds = mutableSetOf<Pair<ConnectionId, RunId>>()

    internal val stateChangeCommands = Channel<StateChangeCommand>(Channel.UNLIMITED)

    init {
        if (loadEntryState == null) {
            startupApplied.complete(Unit)
        } else {
            submitStateChange { applyStartupState() }
        }
        recoverNightlyUpdate?.let { recover ->
            submitStateChange { runNightlyUpdateRecovery(recover) }
        }
        val marker = StateChangeConsumerMarker()
        val stateChangeContext = stateChangeDispatcher?.let { dispatcher -> marker + dispatcher } ?: marker
        scope.launch(stateChangeContext) { consumeStateChanges() }
    }

    /**
     * Enqueues the event on the state-change consumer. The consumer applies the event in order
     * with every other queued state change, so UI events cannot race an in-flight asynchronous
     * result application.
     */
    fun onEvent(event: EntryUiEvent) {
        submitStateChange { dispatchEvent(event) }
    }

    private suspend fun dispatchEvent(event: EntryUiEvent) {
        when (event) {
            is EntryUiEvent.Intake,
            is EntryUiEvent.AppLock,
            is EntryUiEvent.ErrorReportingConsentEvent,
            is EntryUiEvent.AppLifecycle,
            -> dispatchHostEvent(event)
            is EntryUiEvent.Connection -> dispatchConnectionEvent(event)
            is EntryUiEvent.SessionNavigation,
            is EntryUiEvent.SessionMutation,
            is EntryUiEvent.SessionPinAndDelete,
            -> dispatchSessionEvent(event)
            is EntryUiEvent.Run -> dispatchRunEvent(event)
            is EntryUiEvent.ModelPicker -> handleModelPickerEvent(event)
            is EntryUiEvent.Settings -> dispatchSettingsEvent(event)
            is EntryUiEvent.Diagnostics -> dispatchDiagnosticsEvent(event)
            is GatewayUiEvent -> dispatchGatewayUiEvent(event)
        }
    }

    private fun dispatchSessionEvent(event: EntryUiEvent) {
        when {
            event is EntryUiEvent.SessionNavigation -> dispatchSessionNavigationEvent(event)
            event is EntryUiEvent.SessionMutation -> dispatchSessionMutationEvent(event)
            event is EntryUiEvent.SessionPinAndDelete -> dispatchSessionPinDeleteEvent(event)
        }
    }

    private fun dispatchHostEvent(event: EntryUiEvent) {
        when {
            event is EntryUiEvent.Intake -> dispatchIntakeEvent(event)
            event is EntryUiEvent.AppLock -> dispatchAppLockEvent(event)
            event is EntryUiEvent.ErrorReportingConsentEvent -> recordErrorReportingConsent(event.decision)
            event is EntryUiEvent.AppLifecycle -> applyAppLifecycleEvent(event)
        }
    }

    internal fun OpenSessionUiState.withRunSnapshot(
        knownRuns: List<Run>,
        latestObservation: RunObservationState?,
    ): OpenSessionUiState {
        val latestRunState = latestObservation?.state ?: knownRuns.latestRun()?.toRunPresentationState()
        return copy(
            latestRun = knownRuns.latestRun(),
            activeRuns = knownRuns.activeRuns(),
            latestRunState = latestRunState,
            latestRunRetryAvailable = latestRunRetryAvailable(knownRuns, latestRunState),
            activeResponse = observedMessageUiState(latestObservation),
        )
    }

    /**
     * Enqueues the holder teardown behind the commands already queued. The consumer applies
     * every event enqueued before this call, then releases the connection state, clears the
     * removal confirmation so a closed holder never reports an open dialog, and cancels the
     * holder scope.
     */
    fun close() {
        submitStateChange { releaseForClose() }
    }

    suspend fun awaitStartupApplied() {
        startupApplied.await()
    }

    private fun releaseForClose() {
        mutableUiState.value = mutableUiState.value.copy(isRemoveConfirmationOpen = false)
        val released = releaseConnectionState()
        released.jobs.forEach(Job::cancel)
        released.observations.forEach(RunEventObservation::close)
        persistPendingCreatesOffThread(released.pendingCreates)
        scope.cancel()
    }
}

private fun EntryStateHolder.dispatchConnectionEvent(event: EntryUiEvent.Connection) {
    when (event) {
        is EntryUiEvent.AddGatewayConnectionClicked,
        is EntryUiEvent.ChangeGatewayCredentialClicked,
        is EntryUiEvent.CancelGatewayCredentialChangeClicked,
        is EntryUiEvent.CloseGatewayConnectionSetupClicked,
        -> dispatchConnectionSetupEvent(event)
        is EntryUiEvent.EndpointChanged -> updateEndpoint(event.value)
        is EntryUiEvent.BearerCredentialChanged -> updateBearerCredential(event.value)
        is EntryUiEvent.VerifyGatewayConnectionClicked,
        is EntryUiEvent.TryAgainClicked,
        -> verifyConnection()
        is EntryUiEvent.RemoveGatewayConnectionClicked,
        is EntryUiEvent.ConfirmRemoveGatewayConnectionClicked,
        is EntryUiEvent.CancelRemoveGatewayConnectionClicked,
        -> dispatchRemoveConnectionEvent(event)
        is EntryUiEvent.RunStatusNotificationsToggleClicked -> toggleRunStatusNotifications()
        is EntryUiEvent.AutoLoadImagesToggleClicked -> toggleAutoLoadImages()
        is EntryUiEvent.RunStatusNotificationPermissionResult ->
            applyRunStatusNotificationPermissionResult(event.granted)
    }
}

private fun EntryStateHolder.dispatchConnectionSetupEvent(event: EntryUiEvent.Connection) {
    when {
        event is EntryUiEvent.AddGatewayConnectionClicked -> showConnectionSetup()
        event is EntryUiEvent.ChangeGatewayCredentialClicked -> showCredentialRotation()
        event is EntryUiEvent.CancelGatewayCredentialChangeClicked -> cancelCredentialRotation()
        event is EntryUiEvent.CloseGatewayConnectionSetupClicked -> closeGatewayConnectionSetup()
    }
}

private fun EntryStateHolder.dispatchRemoveConnectionEvent(event: EntryUiEvent) {
    when {
        event is EntryUiEvent.RemoveGatewayConnectionClicked -> requestRemoveGatewayConnection()
        event is EntryUiEvent.ConfirmRemoveGatewayConnectionClicked -> confirmRemoveGatewayConnection()
        event is EntryUiEvent.CancelRemoveGatewayConnectionClicked -> cancelRemoveGatewayConnection()
    }
}

private fun EntryStateHolder.dispatchSessionNavigationEvent(event: EntryUiEvent.SessionNavigation) {
    when (event) {
        is EntryUiEvent.RefreshSessionsClicked -> refreshSessions()
        is EntryUiEvent.RefreshSessionListClicked -> refreshSessionList()
        is EntryUiEvent.SessionSearchQueryChanged -> updateSearchQuery(event.value)
        is EntryUiEvent.ClearSessionSearchClicked -> clearSearch()
        is EntryUiEvent.LoadMoreSessionsClicked -> loadMoreSessions()
        is EntryUiEvent.SessionClicked -> openSession(event.sessionId)
        is EntryUiEvent.ReturnToSessionListClicked -> returnToSessionList()
    }
}

private fun EntryStateHolder.dispatchSessionMutationEvent(event: EntryUiEvent.SessionMutation) {
    when (event) {
        is EntryUiEvent.CreateSessionClicked -> showCreateSession()
        is EntryUiEvent.RenameSessionClicked -> showRenameSession(event.sessionId)
        is EntryUiEvent.RenameSessionTitleChanged -> updateRenameSessionTitle(event.sessionId, event.value)
        is EntryUiEvent.ConfirmRenameSessionClicked -> confirmRenameSession(event.sessionId)
        is EntryUiEvent.CancelRenameSessionClicked -> cancelRenameSession(event.sessionId)
    }
}

private fun EntryStateHolder.dispatchSessionPinDeleteEvent(event: EntryUiEvent.SessionPinAndDelete) {
    when (event) {
        is EntryUiEvent.PinSessionClicked -> pinSession(event.sessionId)
        is EntryUiEvent.UnpinSessionClicked -> unpinSession(event.sessionId)
        is EntryUiEvent.DeleteSessionClicked -> showDeleteSession(event.sessionId)
        is EntryUiEvent.ConfirmDeleteSessionClicked -> confirmDeleteSession(event.sessionId)
        is EntryUiEvent.CancelDeleteSessionClicked -> cancelDeleteSession(event.sessionId)
    }
}

private suspend fun EntryStateHolder.dispatchRunEvent(event: EntryUiEvent.Run) {
    when (event) {
        is EntryUiEvent.ComposerTextChanged -> updateComposerText(event.value)
        is EntryUiEvent.SendMessageClicked -> dispatchComposerAction()
        is EntryUiEvent.StopRunClicked -> requestRunStop()
        is EntryUiEvent.Prompt -> dispatchPromptEvent(event)
        is EntryUiEvent.DiscardUnresolvedSendClicked -> showDiscardUnresolvedSendConfirmation()
        is EntryUiEvent.ToggleLostSendOriginalClicked -> toggleLostSendOriginal()
        is EntryUiEvent.ConfirmDiscardUnresolvedSendClicked -> confirmDiscardUnresolvedSend()
        is EntryUiEvent.CancelDiscardUnresolvedSendClicked -> cancelDiscardUnresolvedSend()
        is EntryUiEvent.RetryRunClicked -> retryRun(event.runId)
    }
}

private fun EntryStateHolder.dispatchPromptEvent(event: EntryUiEvent.Prompt) {
    when (event) {
        is EntryUiEvent.ApprovalChoiceClicked -> answerApproval(event.promptId, event.choice)
        is EntryUiEvent.PermanentAllowConfirmed -> answerApproval(event.promptId, PERMANENT_ALLOW_CHOICE)
        is EntryUiEvent.PermanentAllowCancelled -> closePermanentAllowConfirmation(event.promptId)
        is EntryUiEvent.ClarificationOptionToggled -> toggleClarificationOption(event.promptId, event.option)
        is EntryUiEvent.ClarificationSkipClicked -> answerClarification(event.promptId, skip = true)
        is EntryUiEvent.ClarificationConfirmClicked -> answerClarification(event.promptId, skip = false)
    }
}

private suspend fun EntryStateHolder.dispatchSettingsEvent(event: EntryUiEvent.Settings) {
    when (event) {
        is EntryUiEvent.OpenSettingsClicked -> openSettings()
        is EntryUiEvent.CheckForUpdatesClicked -> checkForUpdates()
        is EntryUiEvent.DownloadUpdateClicked -> downloadUpdate()
        is EntryUiEvent.CancelUpdateDownloadClicked -> cancelUpdateDownload()
        is EntryUiEvent.OpenInstallPermissionSettingsClicked -> openInstallPermissionSettings()
        is EntryUiEvent.RestartToFinishClicked -> restartToFinish()
        is EntryUiEvent.CloseSettingsClicked -> closeSettings()
        is EntryUiEvent.ClearHistoryCacheClicked,
        is EntryUiEvent.ConfirmClearHistoryCacheClicked,
        is EntryUiEvent.CancelClearHistoryCacheClicked,
        -> dispatchSettingsHistoryEvent(event)
        is EntryUiEvent.TextFontChanged,
        is EntryUiEvent.CodeFontChanged,
        is EntryUiEvent.TextScaleChanged,
        is EntryUiEvent.CodeScaleChanged,
        is EntryUiEvent.TextSpacingChanged,
        is EntryUiEvent.ResetTextSettingsClicked,
        -> dispatchTextSettingsEvent(event)
    }
}

private suspend fun EntryStateHolder.dispatchSettingsHistoryEvent(event: EntryUiEvent.Settings) {
    when {
        event is EntryUiEvent.ClearHistoryCacheClicked -> requestClearHistoryCache()
        event is EntryUiEvent.ConfirmClearHistoryCacheClicked -> confirmClearHistoryCache()
        event is EntryUiEvent.CancelClearHistoryCacheClicked -> cancelClearHistoryCache()
    }
}

private fun EntryStateHolder.dispatchDiagnosticsEvent(event: EntryUiEvent.Diagnostics) {
    when (event) {
        is EntryUiEvent.OpenLocalDiagnosticsClicked -> openLocalDiagnostics()
        is EntryUiEvent.CloseLocalDiagnosticsClicked -> closeLocalDiagnostics()
        is EntryUiEvent.ExportDiagnosticsClicked -> exportLocalDiagnostics()
        is EntryUiEvent.ClearDiagnosticsClicked -> requestClearLocalDiagnostics()
        is EntryUiEvent.ConfirmClearDiagnosticsClicked -> confirmClearLocalDiagnostics()
        is EntryUiEvent.CancelClearDiagnosticsClicked -> cancelClearLocalDiagnostics()
    }
}
