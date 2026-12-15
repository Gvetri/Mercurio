package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.delay
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionId

internal fun connectionScopeFor(endpoint: String): ConnectionId =
    ConnectionId.forConnection(endpoint, SavedGatewayConnection.DEFAULT_PROFILE_NAME)

internal class RecordingHistoryCacheStore : HistoryCacheStore {
    val operations = mutableListOf<String>()
    private val transcripts = mutableMapOf<HistoryCacheKey, List<GatewayHistoryMessage>>()
    private val lists = mutableMapOf<ConnectionId, List<Session>>()

    override fun read(key: HistoryCacheKey): List<GatewayHistoryMessage> {
        operations += "read:${key.sessionId.value}"
        return transcripts[key].orEmpty()
    }

    override suspend fun write(
        key: HistoryCacheKey,
        messages: List<GatewayHistoryMessage>,
    ) {
        operations += "write:${key.sessionId.value}"
        transcripts[key] = messages
    }

    override fun readSessionList(connectionId: ConnectionId): List<Session> {
        operations += "readList"
        return lists[connectionId].orEmpty()
    }

    override suspend fun writeSessionList(
        connectionId: ConnectionId,
        sessions: List<Session>,
    ) {
        operations += "writeList:${sessions.joinToString(",") { it.id.value }}"
        lists[connectionId] = sessions
    }

    override suspend fun clearForConnection(connectionId: ConnectionId) {
        operations += "clearForConnection"
        lists.remove(connectionId)
        transcripts.keys.filter { it.connectionId == connectionId }.forEach(transcripts::remove)
    }

    override suspend fun clear() {
        operations += "clear"
        lists.clear()
        transcripts.clear()
    }

    fun cachedSessionList(endpoint: String): List<Session> = lists[connectionScopeFor(endpoint)].orEmpty()

    fun cachedTranscript(
        endpoint: String,
        sessionId: String,
    ): List<GatewayHistoryMessage> =
        transcripts[HistoryCacheKey(connectionScopeFor(endpoint), SessionId(sessionId))].orEmpty()

    fun writes(): List<String> = operations.filter { it.startsWith("write") }

    fun reads(): List<String> = operations.filter { it.startsWith("read") }
}

private const val TRANSCRIPT_AWAIT_SPINS = 250

internal suspend fun awaitCachedTranscriptMessage(
    cache: RecordingHistoryCacheStore,
    endpoint: String,
    sessionId: String,
    expectedMessageId: String,
) {
    repeat(TRANSCRIPT_AWAIT_SPINS) {
        val ids = cache.cachedTranscript(endpoint, sessionId).map(GatewayHistoryMessage::id)
        if (expectedMessageId in ids) return
        delay(1)
    }
    throw AssertionError("Timed out waiting for cached message $expectedMessageId.")
}
