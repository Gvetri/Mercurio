package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineDispatcher
import org.mercurio.client.feature.entry.application.AddSavedGatewayConnection
import org.mercurio.client.feature.entry.application.CheckForNightlyUpdate
import org.mercurio.client.feature.entry.application.DownloadNightlyUpdate
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.ErrorReporting
import org.mercurio.client.feature.entry.application.InstallNightlyUpdate
import org.mercurio.client.feature.entry.application.LoadDashboardProfiles
import org.mercurio.client.feature.entry.application.ProbeDashboardStatus
import org.mercurio.client.feature.entry.application.RecoverNightlyUpdate
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.RemoveSavedGatewayConnection
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignOutOfDashboard
import org.mercurio.client.feature.entry.application.SingleFlightConnectionReverifier
import org.mercurio.client.feature.entry.application.SwitchGatewayConnection
import org.mercurio.client.feature.entry.application.UpdateSavedGatewayConnection
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.ErrorReportingConsent
import org.mercurio.client.feature.entry.domain.ErrorReportingConsentStore
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpHistoryCacheStore
import org.mercurio.client.feature.entry.domain.NoOpModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpSessionDraftStore
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry
import org.mercurio.client.feature.entry.domain.RunStatusNotificationPermission
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore
import org.mercurio.client.feature.entry.domain.RunStatusNotifier
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.SessionDraftStore
import org.mercurio.client.feature.entry.domain.TextSettingsStore

data class EntryStateHolderDependencies(
    val loadEntryState: (suspend () -> EntryState)? = null,
    val savedConnectionReverifier: SingleFlightConnectionReverifier? = null,
    val errorReportingFactory: ((ErrorReportingConsent) -> ErrorReporting)? = null,
    val runRecoveryRegistry: RunRecoveryRegistry? = null,
    val activeConnectionId: (() -> ConnectionId?)? = null,
    val migrateLegacyScopedData: (suspend () -> Unit)? = null,
    val updateRunRecoveryConnection: ((ConnectionId?) -> Unit)? = null,
    val persistRunRecoveryEntry: (suspend (ConnectionId, RunRecoveryEntry) -> Unit)? = null,
    val removeRunRecoveryEntry: (suspend (ConnectionId, RunRecoveryEntry) -> Unit)? = null,
    val removeGatewayConnectionUseCase: RemoveGatewayConnection? = null,
    val runSubmissionUncertaintyStore: RunSubmissionUncertaintyStore = NoOpRunSubmissionUncertaintyStore,
    val sessionDraftStore: SessionDraftStore = NoOpSessionDraftStore,
    val modelSelectionStore: ModelSelectionStore = NoOpModelSelectionStore,
    val historyCacheStore: HistoryCacheStore = NoOpHistoryCacheStore,
    val onRunSubmissionCompleted: (suspend () -> Unit)? = null,
    val onRunSubmissionSettled: (suspend () -> Unit)? = null,
    val requestRunStatusNotificationPermission: (() -> Unit)? = null,
    val runStatusNotificationSettingsStore: RunStatusNotificationSettingsStore? = null,
    val imageLoadingSettingsStore: ImageLoadingSettingsStore? = null,
    val textSettingsStore: TextSettingsStore? = null,
    val runStatusNotificationPermission: RunStatusNotificationPermission? = null,
    val runStatusNotifier: RunStatusNotifier? = null,
    val localDiagnostics: LocalDiagnosticsPorts? = null,
    val errorReporting: ErrorReporting? = null,
    val errorReportingConsentStore: ErrorReportingConsentStore? = null,
    val isErrorReportingConfigured: Boolean = false,
    val appLock: AppLockPorts? = null,
    val checkForNightlyUpdate: CheckForNightlyUpdate? = null,
    val downloadNightlyUpdate: DownloadNightlyUpdate? = null,
    val installNightlyUpdate: InstallNightlyUpdate? = null,
    val recoverNightlyUpdate: RecoverNightlyUpdate? = null,
    val requestInstallPermissionSettings: (() -> Unit)? = null,
    val requestAppRestart: (() -> Unit)? = null,
    val sendTimeoutMillis: Long = DEFAULT_SEND_TIMEOUT_MILLIS,
    val stopReconcileTimeoutMillis: Long = DEFAULT_STOP_RECONCILE_TIMEOUT_MILLIS,
    val stateChangeDispatcher: CoroutineDispatcher? = null,
    val savedConnectionRepository: SavedGatewayConnectionRepository? = null,
    val savedConnectionVerifier: VerifySavedGatewayConnection? = null,
    val addSavedGatewayConnection: AddSavedGatewayConnection? = null,
    val updateSavedGatewayConnection: UpdateSavedGatewayConnection? = null,
    val switchGatewayConnection: SwitchGatewayConnection? = null,
    val removeSavedGatewayConnection: RemoveSavedGatewayConnection? = null,
    val probeDashboardStatus: ProbeDashboardStatus? = null,
    val signInToDashboard: SignInToDashboard? = null,
    val loadDashboardProfiles: LoadDashboardProfiles? = null,
    val signOutOfDashboard: SignOutOfDashboard? = null,
)
