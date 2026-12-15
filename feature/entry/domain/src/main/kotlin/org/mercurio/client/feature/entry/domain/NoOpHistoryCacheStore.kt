package org.mercurio.client.feature.entry.domain

/** In-memory default used when no persisted history cache store is provided. */
object NoOpHistoryCacheStore : HistoryCacheStore {
    override fun read(key: HistoryCacheKey): List<GatewayHistoryMessage> = emptyList()

    override suspend fun write(
        key: HistoryCacheKey,
        messages: List<GatewayHistoryMessage>,
    ) = Unit

    override fun readSessionList(connectionId: ConnectionId): List<Session> = emptyList()

    override suspend fun writeSessionList(
        connectionId: ConnectionId,
        sessions: List<Session>,
    ) = Unit

    override suspend fun clearForConnection(connectionId: ConnectionId) = Unit

    override suspend fun clear() = Unit
}
