package org.mercurio.client.feature.entry.domain

/**
 * Persists the per-connection Run model selection, favorite model IDs, and recently used
 * model IDs in the same tier as the composer draft store. Reads return the last stored
 * state for the addressed connection only; a cleared override returns to the server
 * default, which sends no Run-creation selection keys.
 */
interface ModelSelectionStore {
    /** The last override for the connection, or null when no override is set. */
    fun read(connectionId: ConnectionId): ModelSelection?

    fun write(
        connectionId: ConnectionId,
        selection: ModelSelection,
    )

    /** Removes the override so submissions use the server default again. */
    fun clear(connectionId: ConnectionId)

    /** Favorite model IDs for the connection; ordering is a presentation concern. */
    fun favorites(connectionId: ConnectionId): Set<String>

    fun setFavorite(
        connectionId: ConnectionId,
        modelId: String,
        favorite: Boolean,
    )

    /** Recently used model IDs, most-recent-first, bounded, without duplicates. */
    fun recents(connectionId: ConnectionId): List<String>

    /** Records a use so the model moves to the front of the recents list. */
    fun recordUse(
        connectionId: ConnectionId,
        modelId: String,
    )

    /** Purges every record this store holds for the connection (connection removal). */
    fun clearForConnection(connectionId: ConnectionId) = Unit

    /** Re-keys the legacy endpoint-scoped records of [endpoint] to [connectionId]; idempotent. */
    fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) = Unit
}
