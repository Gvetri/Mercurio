package org.mercurio.client.feature.entry.wiring

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.ErrorReporter
import org.mercurio.client.feature.entry.application.ErrorReporting
import org.mercurio.client.feature.entry.application.LoadEntryState
import org.mercurio.client.feature.entry.application.NoOpErrorReporter
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.UNKNOWN_CLIENT_VERSION
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayClient
import org.mercurio.client.feature.entry.data.EndpointScopedRunRecoveryRegistry
import org.mercurio.client.feature.entry.data.HttpLinkPreviewPort
import org.mercurio.client.feature.entry.data.HttpMessageImagePort
import org.mercurio.client.feature.entry.data.RollingLocalDiagnosticsBuffer
import org.mercurio.client.feature.entry.data.defaultLinkPreviewHttpTransport
import org.mercurio.client.feature.entry.data.defaultMessageImageHttpTransport
import org.mercurio.client.feature.entry.domain.ErrorReportingConsent
import org.mercurio.client.feature.entry.domain.ErrorReportingConsentStore
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.InstalledBuildProvider
import org.mercurio.client.feature.entry.domain.LinkPreviewPort
import org.mercurio.client.feature.entry.domain.MessageImagePort
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import org.mercurio.client.feature.entry.presentation.EntryStateHolder
import org.mercurio.client.feature.entry.presentation.EntryStateHolderDependencies
import org.mercurio.client.feature.entry.presentation.LocalDiagnosticsPorts
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.ContinuationInterceptor

object EntryWiring {
    fun createMessageImagePort(): MessageImagePort = HttpMessageImagePort(defaultMessageImageHttpTransport())

    fun createMessageImageExport(context: Context): AndroidMessageImageExport = AndroidMessageImageExport(context)

    fun createLinkPreviewPort(): LinkPreviewPort = HttpLinkPreviewPort(defaultLinkPreviewHttpTransport())

    @Suppress("LongMethod")
    fun createEntryStateHolder(
        context: Context,
        overrides: EntryWiringOverrides = EntryWiringOverrides(),
        hostActions: EntryHostActions = EntryHostActions(),
    ): EntryStateHolder {
        val repository = buildStoredGatewayConnectionRepository(context, overrides)
        val recoveryEndpoint = AtomicReference<String?>(null)
        val runRecoveryRegistry = buildRunRecoveryRegistry(context, recoveryEndpoint)
        val installedBuildProvider = resolveInstalledBuildProvider(context, overrides)
        val installedBuild = installedBuildProvider.installedBuild()
        val clientVersion = installedBuild.versionNameOr(UNKNOWN_CLIENT_VERSION)
        val verifyGatewayConnection = buildVerifyGatewayConnection(repository, overrides)
        val gatewayClientFactory = profileAwareGatewayClientFactory(repository)
        val runSubmissionUncertaintyStore = SharedPreferencesRunSubmissionUncertaintyStore(context)
        val sessionDraftStore = SharedPreferencesSessionDraftStore(context)
        val modelSelectionStore = SharedPreferencesModelSelectionStore(context)
        val historyCacheStore = overrides.historyCacheStore ?: buildHistoryCacheStore(context)
        val localDiagnosticsBuffer = buildLocalDiagnosticsBuffer(context)
        val errorReportingConsentStore =
            overrides.errorReportingConsentStore ?: SharedPreferencesErrorReportingConsentStore(context)
        return EntryStateHolder(
            initialState =
                EntryState(
                    clientVersion = clientVersion,
                    buildNumber = installedBuild.versionCode,
                    installSource = installedBuild.installSource,
                ),
            verifyGatewayConnection = verifyGatewayConnection,
            scope = entryScope(overrides.coroutineScope),
            sessionGatewayFactory = overrides.sessionGatewayFactory ?: gatewayClientFactory,
            runGatewayFactory = overrides.runGatewayFactory ?: gatewayClientFactory,
            dependencies =
                EntryStateHolderDependencies(
                    loadEntryState = { LoadEntryState(repository, installedBuildProvider).execute() },
                    savedConnectionReverifier = buildSavedConnectionReverifier(repository, overrides),
                    errorReportingFactory = { consent ->
                        buildErrorReporting(
                            context = context,
                            overrides = overrides,
                            clientVersion = clientVersion,
                            consentStore = errorReportingConsentStore,
                            consent = consent,
                        )
                    },
                    runRecoveryRegistry = runRecoveryRegistry,
                    updateRunRecoveryEndpoint = recoveryEndpoint::set,
                    persistRunRecoveryEntry = { endpoint, entry ->
                        runRecoveryRegistry.saveForEndpoint(endpoint, entry)
                    },
                    removeRunRecoveryEntry = { endpoint, entry ->
                        runRecoveryRegistry.removeForEndpoint(endpoint, entry)
                    },
                    removeGatewayConnectionUseCase =
                        buildConnectionRemovalUseCase(
                            repository,
                            runRecoveryRegistry,
                            localDiagnosticsBuffer,
                        ) { endpoint ->
                            endpoint?.let { runSubmissionUncertaintyStore.clearEndpoint(it) }
                            endpoint?.let(sessionDraftStore::clearEndpoint)
                            endpoint?.let(modelSelectionStore::clearEndpoint)
                            endpoint?.let { historyCacheStore.clearEndpoint(it) }
                        },
                    localDiagnostics = buildDiagnosticsPorts(context, localDiagnosticsBuffer, clientVersion),
                    errorReportingConsentStore = errorReportingConsentStore,
                    isErrorReportingConfigured = resolvedSentryDsn(overrides.sentryDsn).isNotBlank(),
                    runSubmissionUncertaintyStore = runSubmissionUncertaintyStore,
                    sessionDraftStore = sessionDraftStore,
                    modelSelectionStore = modelSelectionStore,
                    historyCacheStore = historyCacheStore,
                    runStatusNotificationSettingsStore =
                        resolvedRunStatusNotificationSettingsStore(context, overrides),
                    imageLoadingSettingsStore = resolvedImageLoadingSettingsStore(context, overrides),
                    textSettingsStore = resolvedTextSettingsStore(context, overrides),
                    runStatusNotificationPermission = AndroidRunStatusNotificationPermission(context),
                    runStatusNotifier = SystemRunStatusNotifier(context),
                    requestRunStatusNotificationPermission = hostActions.requestRunStatusNotificationPermission,
                    appLock = appLockPorts(context, overrides, hostActions.requestAppUnlock),
                    checkForNightlyUpdate = buildCheckForNightlyUpdate(overrides, installedBuildProvider),
                    downloadNightlyUpdate = buildDownloadNightlyUpdate(context, overrides),
                    installNightlyUpdate = buildInstallNightlyUpdate(context, overrides),
                    recoverNightlyUpdate = buildRecoverNightlyUpdate(context, overrides),
                    requestInstallPermissionSettings = hostActions.requestInstallPermissionSettings,
                    requestAppRestart = hostActions.requestAppRestart,
                    stateChangeDispatcher = stateChangeDispatcher(overrides.coroutineScope),
                ),
        )
    }

    /** Binds the saved-connection repository for this installation without building the state holder. */
    fun createSavedConnectionRepository(
        context: Context,
        overrides: EntryWiringOverrides = EntryWiringOverrides(),
    ): SavedGatewayConnectionRepository = buildStoredGatewayConnectionRepository(context, overrides)

    /** Binds the error-reporting port for this installation, without building the state holder. */
    fun createErrorReporting(
        context: Context,
        overrides: EntryWiringOverrides = EntryWiringOverrides(),
    ): ErrorReporting {
        val consentStore =
            overrides.errorReportingConsentStore ?: SharedPreferencesErrorReportingConsentStore(context)
        return buildErrorReporting(
            context = context,
            overrides = overrides,
            clientVersion =
                resolveInstalledBuildProvider(context, overrides)
                    .installedBuild()
                    .versionNameOr(UNKNOWN_CLIENT_VERSION),
            consentStore = consentStore,
            consent = consentStore.read(),
        )
    }

    private fun entryScope(
        coroutineScope: CoroutineScope?,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): CoroutineScope = coroutineScope ?: CoroutineScope(SupervisorJob() + ioDispatcher)

    private fun stateChangeDispatcher(
        coroutineScope: CoroutineScope?,
        confinedDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    ): CoroutineDispatcher =
        coroutineScope?.coroutineContext?.get(ContinuationInterceptor) as? CoroutineDispatcher
            ?: confinedDispatcher
}

private fun resolveInstalledBuildProvider(
    context: Context,
    overrides: EntryWiringOverrides,
): InstalledBuildProvider = overrides.installedBuildProvider ?: AndroidInstalledBuildProvider(context)

private fun buildLocalDiagnosticsBuffer(context: Context): RollingLocalDiagnosticsBuffer =
    RollingLocalDiagnosticsBuffer(
        FileLocalDiagnosticsStorage(context),
        onRecordFailure = ::reportLocalDiagnosticsRecordFailure,
    )

private fun buildRunRecoveryRegistry(
    context: Context,
    recoveryEndpoint: AtomicReference<String?>,
): EndpointScopedRunRecoveryRegistry =
    EndpointScopedRunRecoveryRegistry(
        endpointProvider = recoveryEndpoint::get,
        storageForEndpoint = { endpoint ->
            SharedPreferencesRunRecoveryStorage(context) { endpoint }
        },
    )

private fun buildErrorReporting(
    context: Context,
    overrides: EntryWiringOverrides,
    clientVersion: String,
    consentStore: ErrorReportingConsentStore,
    consent: ErrorReportingConsent,
): ErrorReporting {
    val config =
        sentryReportingConfig(
            clientVersion = clientVersion,
            consent = consent,
            dsn = overrides.sentryDsn,
        )
    val backend = overrides.sentryBackend ?: defaultSentryBackend
    return ErrorReporting(
        reporter = overrides.errorReporter ?: reporterFor(context, config, backend, consentStore),
        release = config.release,
        environment = config.environment,
    )
}

private fun reporterFor(
    context: Context,
    config: SentryReportingConfig,
    backend: SentryBackend,
    consentStore: ErrorReportingConsentStore,
): ErrorReporter = if (config.isEnabled) backend.start(context, config, consentStore::read) else NoOpErrorReporter

private fun buildVerifyGatewayConnection(
    repository: GatewayConnectionRepository,
    overrides: EntryWiringOverrides,
): VerifyGatewayConnection =
    VerifyGatewayConnection(repository) { endpoint, bearerCredential ->
        overrides.capabilityDiscovery?.invoke(endpoint, bearerCredential)
            ?: DefaultGatewayClient(endpoint, bearerCredential).discoverCapabilities()
    }

private fun buildConnectionRemovalUseCase(
    repository: GatewayConnectionRepository,
    runRecoveryRegistry: EndpointScopedRunRecoveryRegistry,
    localDiagnosticsBuffer: RollingLocalDiagnosticsBuffer,
    onEndpointRemoved: suspend (String?) -> Unit,
): RemoveGatewayConnection =
    RemoveGatewayConnection(repository) { endpoint ->
        runRecoveryRegistry.clearForEndpoint(endpoint)
        onEndpointRemoved(endpoint)
        localDiagnosticsBuffer.clear()
    }

private fun buildDiagnosticsPorts(
    context: Context,
    buffer: RollingLocalDiagnosticsBuffer,
    clientVersion: String,
): LocalDiagnosticsPorts =
    LocalDiagnosticsPorts(
        recorder = buffer,
        store = buffer,
        exporter =
            AndroidLocalDiagnosticsExporter(
                context = context,
                buffer = buffer,
                clientVersion = clientVersion,
            ),
    )

private const val LOCAL_DIAGNOSTICS_LOG_TAG = "LocalDiagnostics"

private val localDiagnosticsRecordFailureReported = AtomicBoolean(false)

private fun reportLocalDiagnosticsRecordFailure(error: Throwable) {
    if (localDiagnosticsRecordFailureReported.compareAndSet(false, true)) {
        Log.w(
            LOCAL_DIAGNOSTICS_LOG_TAG,
            "Local diagnostics recording failed; recording stays disabled until a later attempt succeeds.",
            error,
        )
    }
}
