package org.mercurio.client.feature.entry.domain

/** In-memory default used when no persisted selection store is provided. */
object NoOpModelSelectionStore : ModelSelectionStore {
    override fun read(connectionId: ConnectionId): ModelSelection? = null

    override fun write(
        connectionId: ConnectionId,
        selection: ModelSelection,
    ) = Unit

    override fun clear(connectionId: ConnectionId) = Unit

    override fun favorites(connectionId: ConnectionId): Set<String> = emptySet()

    override fun setFavorite(
        connectionId: ConnectionId,
        modelId: String,
        favorite: Boolean,
    ) = Unit

    override fun recents(connectionId: ConnectionId): List<String> = emptyList()

    override fun recordUse(
        connectionId: ConnectionId,
        modelId: String,
    ) = Unit
}
