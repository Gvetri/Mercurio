package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.ModelCatalog
import org.mercurio.client.feature.entry.domain.ModelCatalogEntry
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.ModelEffortOptions
import org.mercurio.client.feature.entry.domain.ModelGatewayPort
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpModelSelectionStore
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult

internal const val PICKER_ENDPOINT = "https://gateway.example/profile"
internal val PICKER_SESSION_ID = SessionId("session-1")

internal fun pickerCapabilities(surface: ModelCatalogSurface? = ModelCatalogSurface.RUN_MODELS): GatewayCapabilities {
    val endpoints = PublicBetaGatewayCapabilityManifest.current.requiredEndpoints.toMutableMap()
    if (surface != null) {
        endpoints[surface.endpoint] = GatewayEndpoint(surface.method, surface.path)
    }
    return GatewayCapabilities(endpoints)
}

internal fun pickerCatalog(): ModelCatalog =
    ModelCatalog(
        surface = ModelCatalogSurface.RUN_MODELS,
        defaultModel = "alpha",
        entries =
            listOf(
                ModelCatalogEntry("alpha", "First Model", "opencode-go", null),
                ModelCatalogEntry("beta", "Second Model", "opencode-go", null),
            ),
    )

internal fun pickerEffortCatalog(): ModelCatalog =
    ModelCatalog(
        surface = ModelCatalogSurface.RUN_MODELS,
        defaultModel = "alpha",
        entries =
            listOf(
                ModelCatalogEntry(
                    "alpha",
                    "First Model",
                    "opencode-go",
                    ModelEffortOptions(
                        listOf("low", "medium", "high"),
                        "medium",
                    ),
                ),
                ModelCatalogEntry("beta", "Second Model", "opencode-go", null),
                ModelCatalogEntry("gamma", "Third Model", null, null),
                ModelCatalogEntry("delta", "Fourth Model", null, null),
            ),
    )

internal class PickerFakeGateway(
    private val delegate: RetryFakeGateway,
    var catalogResult: Result<ModelCatalog> =
        Result.failure(GatewayException(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE)),
) : SessionGatewayPort by delegate,
    RunGatewayPort by delegate,
    ModelGatewayPort {
    var fetchCount = 0
    val fetchedSurfaces = mutableListOf<ModelCatalogSurface>()

    override fun fetchModelCatalog(surface: ModelCatalogSurface): ModelCatalog {
        fetchCount += 1
        fetchedSurfaces += surface
        return catalogResult.getOrThrow()
    }
}

internal class FakePickerSelectionStore(
    var selection: ModelSelection? = null,
    private var favorites: Set<String> = emptySet(),
    private var recents: List<String> = emptyList(),
) : ModelSelectionStore {
    val writes = mutableListOf<Pair<ConnectionId, ModelSelection>>()
    val clears = mutableListOf<ConnectionId>()
    val favoriteCalls = mutableListOf<Triple<ConnectionId, String, Boolean>>()
    val useLog = mutableListOf<Pair<ConnectionId, String>>()

    override fun read(connectionId: ConnectionId): ModelSelection? = selection

    override fun write(
        connectionId: ConnectionId,
        selection: ModelSelection,
    ) {
        writes += connectionId to selection
        this.selection = selection
    }

    override fun clear(connectionId: ConnectionId) {
        clears += connectionId
        selection = null
    }

    override fun favorites(connectionId: ConnectionId): Set<String> = favorites

    override fun setFavorite(
        connectionId: ConnectionId,
        modelId: String,
        favorite: Boolean,
    ) {
        favoriteCalls += Triple(connectionId, modelId, favorite)
        favorites = if (favorite) favorites + modelId else favorites - modelId
    }

    override fun recents(connectionId: ConnectionId): List<String> = recents

    override fun recordUse(
        connectionId: ConnectionId,
        modelId: String,
    ) {
        useLog += connectionId to modelId
        recents = (listOf(modelId) + recents.filterNot { it == modelId }).take(5)
    }
}

internal val PICKER_CREATED_SESSION_ID = SessionId("created-session")

internal class PickerCreateFakeGateway(
    var catalogResult: Result<ModelCatalog> = Result.success(pickerCatalog()),
) : SessionGatewayPort,
    RunGatewayPort,
    ModelGatewayPort {
    var fetchCount = 0
    private var created: Session? = null

    override fun fetchModelCatalog(surface: ModelCatalogSurface): ModelCatalog {
        fetchCount += 1
        return catalogResult.getOrThrow()
    }

    override suspend fun listSessions(request: SessionListRequest): SessionPage =
        SessionPage(listOfNotNull(created), null)

    override suspend fun createSession(title: String?): Session =
        Session(PICKER_CREATED_SESSION_ID, title, "Preview", pinned = false).also { created = it }

    override suspend fun openSession(sessionId: SessionId): Session = created ?: error("session was never created")

    override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory =
        SessionHistory(sessionId, emptyList())

    override suspend fun renameSession(
        sessionId: SessionId,
        title: String,
    ): Session = error("not used")

    override suspend fun deleteSession(sessionId: SessionId): Unit = error("not used")

    override suspend fun pinSession(sessionId: SessionId): SessionPinResult = error("not used")

    override suspend fun unpinSession(sessionId: SessionId): SessionPinResult = error("not used")

    override suspend fun createRun(
        sessionId: SessionId,
        input: String,
    ): Run = error("not used")

    override suspend fun getRunStatus(runId: RunId): Run = error("not used")

    override suspend fun observeRun(runId: RunId): RunEventObservation = error("not used")
}

internal fun pickerHolder(
    gateway: Any,
    capabilities: GatewayCapabilities = pickerCapabilities(ModelCatalogSurface.RUN_MODELS),
    store: ModelSelectionStore = NoOpModelSelectionStore,
): EntryStateHolder = pickerHolder(gateway, store = store) { capabilities }

internal fun pickerHolder(
    gateway: Any,
    store: ModelSelectionStore = NoOpModelSelectionStore,
    capabilitiesProvider: () -> GatewayCapabilities,
): EntryStateHolder =
    EntryStateHolder(
        initialState = EntryState(isGatewayConnectionConfigured = false),
        verifyGatewayConnection =
            VerifyGatewayConnection(
                DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
            ) { _, _ -> capabilitiesProvider() },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        sessionGatewayFactory = { _, _ -> gateway as SessionGatewayPort },
        runGatewayFactory = { _, _ -> gateway as RunGatewayPort },
        dependencies =
            EntryStateHolderDependencies(
                removeGatewayConnectionUseCase =
                    RemoveGatewayConnection(
                        DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
                    ),
                modelSelectionStore = store,
            ),
    )

internal suspend fun EntryStateHolder.connectAndOpenPickerSession(gateway: RetryFakeGateway) {
    connectRetryGateway(this, gateway)
    onEvent(EntryUiEvent.SessionClicked(PICKER_SESSION_ID))
    awaitRetryState(this) { it.sessionList?.openedSession?.session?.id == PICKER_SESSION_ID }
}

internal suspend fun awaitPickerState(
    holder: EntryStateHolder,
    predicate: (ModelPickerUiState) -> Boolean,
) {
    awaitRetryState(holder) { predicate(it.sessionList?.modelPicker ?: ModelPickerUiState()) }
}
