package org.mercurio.client.feature.entry.domain

/** At most this many cached messages exist in the store; the bound is fixed, not configurable. */
const val HISTORY_CACHE_MAX_MESSAGES: Int = 5_000

/** Cached content older than this many days leaves the store; the bound is fixed, not configurable. */
const val HISTORY_CACHE_MAX_AGE_DAYS: Int = 7

/**
 * Stores conversation content on the device so already-loaded transcripts and the loaded
 * Session list stay readable offline.
 *
 * The store is device-local, namespaced per connection id, bounded by
 * [HISTORY_CACHE_MAX_MESSAGES] messages with content no older than
 * [HISTORY_CACHE_MAX_AGE_DAYS] days, and evicts the oldest content first, deterministically.
 * Two profiles on one host never share a namespace. It is never authoritative: a cleared store
 * re-populates from later successful reads, and a write only ever replaces the cached copy of
 * the addressed content.
 *
 * Mutations suspend and serialize through one mutex, because each one is a read-modify-write of
 * the whole record set. Reads are lock-free: the storage commits one immutable blob atomically,
 * so a reader observes either the previous or the next complete record.
 */
interface HistoryCacheStore {
    /** Cached messages for the addressed Session, oldest cached first; empty when nothing is cached. */
    fun read(key: HistoryCacheKey): List<GatewayHistoryMessage>

    /** Replaces the cached messages of the addressed Session with [messages]. */
    suspend fun write(
        key: HistoryCacheKey,
        messages: List<GatewayHistoryMessage>,
    )

    /** Cached Session-list entries for the connection, in cached order; empty when nothing is cached. */
    fun readSessionList(connectionId: ConnectionId): List<Session>

    /** Replaces the cached Session-list entries of the connection with [sessions]. */
    suspend fun writeSessionList(
        connectionId: ConnectionId,
        sessions: List<Session>,
    )

    /** Purges every cached record this store holds for the connection (connection removal). */
    suspend fun clearForConnection(connectionId: ConnectionId)

    /** Re-keys the legacy endpoint-scoped records of [endpoint] to [connectionId]; idempotent. */
    suspend fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) = Unit

    /** Empties the store completely, removing cached content and the key that protects it. */
    suspend fun clear()
}
