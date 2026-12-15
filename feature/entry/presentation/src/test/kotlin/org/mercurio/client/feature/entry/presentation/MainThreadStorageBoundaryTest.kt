package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnection
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintySnapshot
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.SessionDraftKey
import org.mercurio.client.feature.entry.domain.SessionDraftStore
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

private const val SEND_CLAIM_AND_CLOSE_MARKER_ADDS = 2

internal class MainThreadStorageBoundaryTest {
    private val eventThread = Thread.currentThread()
    private val recorder = StorageCallRecorder()
    private val session = session("session-1")
    private val gateway = FakeGateway(listOf(session))
    private val uncertaintyStore = RecordingUncertaintyStore(recorder)
    private val draftStore = RecordingDraftStore(recorder)
    private val selectionStore = RecordingModelSelectionStore(recorder)
    private val repository = RecordingConnectionRepository(recorder)
    private val notificationSettingsStore = RecordingRunStatusNotificationSettingsStore(recorder)

    @Test
    fun a_send_keeps_run_storage_off_the_event_thread() =
        runBlocking {
            val holder = storageBoundaryHolder()
            try {
                open(holder, gateway, session.id)
                gateway.enqueueRun(activeRun())
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run once"))
                holder.awaitStateChangesApplied()
                recorder.assertOperationsRanOffThread(eventThread, "draft.write", "uncertainty.contains")
                recorder.reset()

                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitState(holder) { it.sessionList?.openedSession?.isSending == false }
                awaitState(holder) { it.sessionList?.openedSession?.latestRun != null }

                recorder.assertOperationsRanOffThread(
                    eventThread,
                    "draft.write",
                    "selection.read",
                    "uncertainty.add",
                    "recovery.save",
                )
            } finally {
                holder.close()
            }
        }

    @Test
    fun connection_removal_never_touches_storage_on_the_event_thread() =
        runBlocking {
            val holder = storageBoundaryHolder()
            try {
                connect(holder, gateway)
                recorder.reset()

                holder.onEvent(EntryUiEvent.RemoveGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.ConfirmRemoveGatewayConnectionClicked)
                awaitState(holder) { !it.isGatewayConnectionConfigured && it.sessionList == null }
                withTimeout(ASYNC_TEST_TIMEOUT_MILLIS) { selectionStore.cleared.await() }

                recorder.assertOperationsRanOffThread(
                    eventThread,
                    "repository.clear",
                    "uncertainty.clearForConnection",
                    "draft.clearForConnection",
                    "selection.clearForConnection",
                )
                recorder.assertOperationsNeverRan("notificationSettings.load", "notificationSettings.save")
            } finally {
                holder.close()
            }
        }

    @Test
    fun close_persists_a_pending_submission_off_the_event_thread() =
        runBlocking {
            val blockedGateway =
                FakeGateway(listOf(session)).apply {
                    enqueueRun(activeRun())
                    blockRunCreation = true
                }
            val holder = storageBoundaryHolder(blockedGateway)
            try {
                open(holder, blockedGateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run once"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                withTimeout(ASYNC_TEST_TIMEOUT_MILLIS) { blockedGateway.runStarted.await() }
                recorder.reset()

                holder.close()
                recorder.assertNoCallOn(eventThread)
                withTimeout(ASYNC_TEST_TIMEOUT_MILLIS) { uncertaintyStore.awaitAdds() }
                recorder.assertOperationsRanOffThread(eventThread, "uncertainty.add")
            } finally {
                blockedGateway.releaseRun.complete(Unit)
            }
        }

    @Test
    fun connection_removal_writes_the_pending_marker_before_it_purges() =
        runBlocking {
            val blockedGateway =
                FakeGateway(listOf(session)).apply {
                    enqueueRun(activeRun())
                    blockRunCreation = true
                }
            val holder = storageBoundaryHolder(blockedGateway)
            try {
                open(holder, blockedGateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run once"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                withTimeout(ASYNC_TEST_TIMEOUT_MILLIS) { blockedGateway.runStarted.await() }
                recorder.reset()

                holder.onEvent(EntryUiEvent.RemoveGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.ConfirmRemoveGatewayConnectionClicked)
                withTimeout(ASYNC_TEST_TIMEOUT_MILLIS) { selectionStore.cleared.await() }

                recorder.assertRanInOrder("uncertainty.add", "repository.clear", "uncertainty.clearForConnection")
            } finally {
                blockedGateway.releaseRun.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun model_picker_selection_never_touches_storage_on_the_event_thread() =
        runBlocking {
            val holder = storageBoundaryHolder()
            try {
                connect(holder, gateway)
                recorder.reset()

                holder.onEvent(EntryUiEvent.ModelPickerClicked)
                awaitState(holder) { it.sessionList?.modelPicker?.isPickerOpen == true }
                holder.onEvent(EntryUiEvent.ModelRowClicked("alpha"))
                awaitState(holder) { it.sessionList?.modelPicker?.selection?.model == "alpha" }

                recorder.assertOperationsRanOffThread(eventThread, "selection.read", "selection.write")
            } finally {
                holder.close()
            }
        }

    private fun storageBoundaryHolder(holderGateway: FakeGateway = gateway): EntryStateHolder =
        EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            verifyGatewayConnection =
                VerifyGatewayConnection(repository) { _, _ -> clientManifestCapabilities() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            sessionGatewayFactory = { _, _ -> holderGateway },
            runGatewayFactory = { _, _ -> holderGateway },
            dependencies =
                EntryStateHolderDependencies(
                    removeGatewayConnectionUseCase =
                        RemoveGatewayConnection(
                            repository,
                            removedConnectionId = { connectionScopeFor("https://gateway.example/profile") },
                        ) { connectionId ->
                            if (connectionId != null) {
                                uncertaintyStore.clearForConnection(connectionId)
                                draftStore.clearForConnection(connectionId)
                                selectionStore.clearForConnection(connectionId)
                            }
                        },
                    runSubmissionUncertaintyStore = uncertaintyStore,
                    sessionDraftStore = draftStore,
                    modelSelectionStore = selectionStore,
                    runStatusNotificationSettingsStore = notificationSettingsStore,
                    persistRunRecoveryEntry = { _, _ -> recorder.record("recovery.save") },
                ),
        )
}

private fun activeRun(): Run = Run(RunId("run-1"), SessionId("session-1"), "starting")

private class StorageCallRecorder {
    private val calls = CopyOnWriteArrayList<StorageCall>()

    fun record(operation: String) {
        calls += StorageCall(operation, Thread.currentThread())
    }

    fun reset() {
        calls.clear()
    }

    fun assertNoCallOn(thread: Thread) {
        val violations = calls.filter { it.thread === thread }
        assertTrue("storage ran on ${thread.name}: $violations", violations.isEmpty())
    }

    fun assertOperationsRanOffThread(
        thread: Thread,
        vararg operations: String,
    ) {
        operations.forEach { operation ->
            val matching = calls.filter { it.operation == operation }
            assertFalse("$operation never ran", matching.isEmpty())
            assertTrue("$operation ran on ${thread.name}", matching.none { it.thread === thread })
        }
    }

    fun assertOperationsNeverRan(vararg operations: String) {
        operations.forEach { operation ->
            val matching = calls.filter { it.operation == operation }
            assertTrue("$operation ran: $matching", matching.isEmpty())
        }
    }

    fun assertRanInOrder(vararg operations: String) {
        val indexes =
            operations.map { operation ->
                val index = calls.indexOfFirst { it.operation == operation }
                assertTrue("$operation never ran", index >= 0)
                index
            }
        assertTrue(
            "${operations.joinToString()} did not run in order: ${calls.map { it.operation }}",
            indexes == indexes.sorted(),
        )
    }

    private data class StorageCall(
        val operation: String,
        val thread: Thread,
    )
}

private class RecordingDraftStore(
    private val recorder: StorageCallRecorder,
) : SessionDraftStore {
    private val drafts = ConcurrentHashMap<SessionDraftKey, String>()

    override fun read(key: SessionDraftKey): String? {
        recorder.record("draft.read")
        return drafts[key]
    }

    override fun write(
        key: SessionDraftKey,
        text: String,
    ) {
        recorder.record("draft.write")
        drafts[key] = text
    }

    override fun remove(key: SessionDraftKey) {
        recorder.record("draft.remove")
        drafts.remove(key)
    }

    override fun clearForConnection(connectionId: ConnectionId) {
        recorder.record("draft.clearForConnection")
        drafts.keys.removeAll { key -> key.connectionId == connectionId }
    }
}

private class RecordingModelSelectionStore(
    private val recorder: StorageCallRecorder,
) : ModelSelectionStore {
    private var selection: ModelSelection? = null
    val cleared = CompletableDeferred<Unit>()

    override fun read(connectionId: ConnectionId): ModelSelection? {
        recorder.record("selection.read")
        return selection
    }

    override fun write(
        connectionId: ConnectionId,
        selection: ModelSelection,
    ) {
        recorder.record("selection.write")
        this.selection = selection
    }

    override fun clear(connectionId: ConnectionId) {
        recorder.record("selection.clear")
        selection = null
    }

    override fun favorites(connectionId: ConnectionId): Set<String> {
        recorder.record("selection.favorites")
        return emptySet()
    }

    override fun setFavorite(
        connectionId: ConnectionId,
        modelId: String,
        favorite: Boolean,
    ) {
        recorder.record("selection.setFavorite")
    }

    override fun recents(connectionId: ConnectionId): List<String> {
        recorder.record("selection.recents")
        return emptyList()
    }

    override fun recordUse(
        connectionId: ConnectionId,
        modelId: String,
    ) {
        recorder.record("selection.recordUse")
    }

    override fun clearForConnection(connectionId: ConnectionId) {
        recorder.record("selection.clearForConnection")
        selection = null
        cleared.complete(Unit)
    }
}

private class RecordingUncertaintyStore(
    private val recorder: StorageCallRecorder,
) : RunSubmissionUncertaintyStore {
    private val keys = ConcurrentHashMap.newKeySet<PendingRunSubmissionKey>()
    private val adds = Channel<Unit>(SEND_CLAIM_AND_CLOSE_MARKER_ADDS)

    suspend fun awaitAdds() {
        repeat(SEND_CLAIM_AND_CLOSE_MARKER_ADDS) { adds.receive() }
    }

    override suspend fun add(
        key: PendingRunSubmissionKey,
        knownRunIds: Set<RunId>,
        attemptId: String?,
    ): Boolean {
        recorder.record("uncertainty.add")
        keys += key
        adds.trySend(Unit)
        return true
    }

    override suspend fun remove(
        key: PendingRunSubmissionKey,
        attemptId: String?,
    ): Boolean {
        recorder.record("uncertainty.remove")
        return keys.remove(key)
    }

    override fun contains(key: PendingRunSubmissionKey): Boolean {
        recorder.record("uncertainty.contains")
        return key in keys
    }

    override suspend fun clearForConnection(connectionId: ConnectionId) {
        recorder.record("uncertainty.clearForConnection")
        keys.removeAll { key -> key.connectionId == connectionId }
    }

    override fun snapshot(key: PendingRunSubmissionKey): RunSubmissionUncertaintySnapshot? = null
}

private class RecordingConnectionRepository(
    private val recorder: StorageCallRecorder,
) : GatewayConnectionRepository {
    private var saved: GatewayConnection? = null

    override fun load(): GatewayConnection? {
        recorder.record("repository.load")
        return saved
    }

    override fun save(connection: GatewayConnection) {
        recorder.record("repository.save")
        saved = connection
    }

    override fun clear() {
        recorder.record("repository.clear")
        saved = null
    }
}

private class RecordingRunStatusNotificationSettingsStore(
    private val recorder: StorageCallRecorder,
) : RunStatusNotificationSettingsStore {
    private var enabled = false

    override fun loadEnabled(): Boolean {
        recorder.record("notificationSettings.load")
        return enabled
    }

    override fun saveEnabled(enabled: Boolean) {
        recorder.record("notificationSettings.save")
        this.enabled = enabled
    }
}
