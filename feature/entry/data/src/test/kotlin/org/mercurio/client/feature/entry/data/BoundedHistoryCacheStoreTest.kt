package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.GatewayHistoryToolCall
import org.mercurio.client.feature.entry.domain.HISTORY_CACHE_MAX_MESSAGES
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import org.mercurio.client.feature.entry.domain.legacyEndpointStorageNamespace
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.Locale
import javax.crypto.spec.SecretKeySpec

class BoundedHistoryCacheStoreTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val storage = InMemoryHistoryCacheStorage()
    private val clock = MutableClock(FIRST_INSTANT)
    private val store = newStore()

    @Test
    fun messages_written_to_a_session_are_read_back_oldest_cached_first() =
        runBlocking<Unit> {
            val messages = historyMessages("alpha", 3)

            store.write(SessionKeyA, messages)

            assertEquals(messages, store.read(SessionKeyA))
            assertTrue(store.read(SessionKeyB).isEmpty())
        }

    @Test
    fun a_restarted_store_reads_the_same_cached_messages() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            val restored = newStore()

            assertEquals(historyMessages("alpha", 2), restored.read(SessionKeyA))
        }

    @Test
    fun writing_a_session_again_replaces_its_cached_messages() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            store.write(SessionKeyA, historyMessages("beta", 1))

            assertEquals(historyMessages("beta", 1), store.read(SessionKeyA))
        }

    @Test
    fun nullable_message_fields_round_trip_through_the_cache_record_format() =
        runBlocking<Unit> {
            val sparse = listOf(GatewayHistoryMessage(id = "m1", role = null, content = null))

            store.write(SessionKeyA, sparse)

            assertEquals(sparse, store.read(SessionKeyA))
        }

    @Test
    fun the_structured_history_fields_round_trip_to_a_restarted_store() =
        runBlocking<Unit> {
            val structured =
                listOf(
                    GatewayHistoryMessage(
                        id = "m7",
                        role = "assistant",
                        content = "Done",
                        timestamp = "1788897600.0",
                        toolCalls =
                            listOf(
                                GatewayHistoryToolCall("call-1", "read_file"),
                                GatewayHistoryToolCall(null, "delegate_task"),
                            ),
                        reasoning = "Checked the parser.",
                        reasoningContent = "Checked the parser.",
                    ),
                    GatewayHistoryMessage(
                        id = "m8",
                        role = "tool",
                        content = "exit code 0",
                        toolName = "terminal",
                        toolCallId = "call-1",
                        displayKind = "internal_notification",
                    ),
                )

            store.write(SessionKeyA, structured)

            assertEquals(structured, newStore().read(SessionKeyA))
        }

    @Test
    fun two_profiles_on_one_host_never_read_each_others_transcripts() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            assertTrue(store.read(BetaOnSameHostKey).isEmpty())

            store.write(BetaOnSameHostKey, historyMessages("beta", 1))

            assertEquals(historyMessages("alpha", 2), store.read(SessionKeyA))
            assertEquals(historyMessages("beta", 1), store.read(BetaOnSameHostKey))
            assertTrue(store.read(OtherConnectionKey).isEmpty())
        }

    @Test
    fun clearing_one_connection_purges_only_that_connections_records() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))
            store.write(BetaOnSameHostKey, historyMessages("beta", 2))
            store.write(OtherConnectionKey, historyMessages("gamma", 2))

            store.clearForConnection(DefaultConnectionA)

            assertTrue(store.read(SessionKeyA).isEmpty())
            assertEquals(historyMessages("beta", 2), store.read(BetaOnSameHostKey))
            assertEquals(historyMessages("gamma", 2), store.read(OtherConnectionKey))
        }

    @Test
    fun migrating_legacy_endpoint_records_attaches_them_to_the_default_connection_only() =
        runBlocking<Unit> {
            seedLegacyRecords()
            store.write(BetaOnSameHostKey, historyMessages("beta", 1))

            store.migrateLegacyEndpoint(ENDPOINT_A, DefaultConnectionA)

            assertEquals(historyMessages("alpha", 2), store.read(SessionKeyA))
            assertEquals(LegacySessionList, store.readSessionList(DefaultConnectionA))
            assertTrue(store.read(BetaOnSameHostKey).size == 1)
            assertEquals(historyMessages("beta", 1), store.read(BetaOnSameHostKey))
            assertTrue(legacySeeder().read(LegacySessionKeyA).isEmpty())
            assertTrue(legacySeeder().readSessionList(LegacyNamespaceConnection).isEmpty())
        }

    @Test
    fun the_legacy_migration_is_idempotent_and_drops_nothing() =
        runBlocking<Unit> {
            seedLegacyRecords()
            val before = persistedRecords()

            store.migrateLegacyEndpoint(ENDPOINT_A, DefaultConnectionA)
            val afterFirst = persistedRecords()
            store.migrateLegacyEndpoint(ENDPOINT_A, DefaultConnectionA)
            val afterSecond = persistedRecords()

            assertEquals(before.size, afterFirst.size)
            assertEquals(before.map { it.message ?: it.sessionList }, afterFirst.map { it.message ?: it.sessionList })
            assertEquals(afterFirst, afterSecond)
            assertEquals(historyMessages("alpha", 2), store.read(SessionKeyA))
            assertEquals(LegacySessionList, store.readSessionList(DefaultConnectionA))
        }

    @Test
    fun migrating_legacy_records_never_overwrites_a_newer_connection_record() =
        runBlocking<Unit> {
            seedLegacyRecords()
            store.write(SessionKeyA, historyMessages("fresh", 1))

            store.migrateLegacyEndpoint(ENDPOINT_A, DefaultConnectionA)

            assertEquals(historyMessages("fresh", 1), store.read(SessionKeyA))
            assertEquals(LegacySessionList, store.readSessionList(DefaultConnectionA))
            assertTrue(legacySeeder().read(LegacySessionKeyA).isEmpty())
        }

    @Test
    fun the_store_never_keeps_more_than_the_fixed_message_bound() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", HISTORY_CACHE_MAX_MESSAGES - 1_000))
            store.write(SessionKeyB, historyMessages("beta", 2_000))

            val retained = store.read(SessionKeyA).size + store.read(SessionKeyB).size
            assertEquals(HISTORY_CACHE_MAX_MESSAGES, retained)
        }

    @Test
    fun overflow_evicts_the_oldest_cached_messages_first_deterministically() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", HISTORY_CACHE_MAX_MESSAGES - 1_000))
            store.write(SessionKeyB, historyMessages("beta", 2_000))

            val survivors = store.read(SessionKeyA) + store.read(SessionKeyB)
            assertEquals(HISTORY_CACHE_MAX_MESSAGES, survivors.size)
            assertEquals(
                historyMessages("alpha", HISTORY_CACHE_MAX_MESSAGES - 1_000).drop(1_000),
                survivors.take(3_000),
            )
            assertEquals(historyMessages("beta", 2_000), survivors.takeLast(2_000))
        }

    @Test
    fun cached_content_older_than_the_age_bound_is_not_returned() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            clock.advance(Duration.ofDays(7).plusSeconds(1))

            assertTrue(store.read(SessionKeyA).isEmpty())
        }

    @Test
    fun content_exactly_at_the_age_bound_is_still_returned() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            clock.advance(Duration.ofDays(7))

            assertEquals(historyMessages("alpha", 2), store.read(SessionKeyA))
        }

    @Test
    fun expired_records_leave_the_store_on_the_next_write() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))
            clock.advance(Duration.ofDays(7).plusSeconds(1))

            store.write(SessionKeyB, historyMessages("beta", 1))

            assertEquals(historyMessages("beta", 1), store.read(SessionKeyB))
            assertTrue(store.read(SessionKeyA).isEmpty())
            val record = EncryptedHistoryCacheRecord.decode(requireNotNull(storage.bytes))
            val persisted = HistoryCacheRecords.decode(cipher().decrypt(record))
            assertTrue(persisted.none { it.key.contains(hexEncode(SessionKeyA.sessionId.value)) })
        }

    @Test
    fun a_cleared_store_holds_nothing_and_re_populates_from_later_writes() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            store.clear()

            assertTrue(storage.cleared)
            assertTrue(store.read(SessionKeyA).isEmpty())

            store.write(SessionKeyA, historyMessages("beta", 1))

            assertEquals(historyMessages("beta", 1), store.read(SessionKeyA))
        }

    @Test
    fun stored_bytes_never_contain_plaintext_content() =
        runBlocking<Unit> {
            store.write(SessionKeyA, historyMessages("alpha", 2))

            val raw = requireNotNull(storage.bytes).toString(StandardCharsets.ISO_8859_1)
            assertFalse(raw.contains("alpha transcript"))
            assertFalse(raw.contains("alpha-message-1"))
            assertTrue(raw.isNotEmpty())
        }

    @Test
    fun corrupted_or_foreign_storage_content_reads_as_empty_and_the_store_recovers() =
        runBlocking<Unit> {
            val foreign = AesGcmGatewayCredentialCipher { key }.encrypt("not a cache record").encode()
            storage.bytes = foreign
            val reader = newStore()
            assertTrue(reader.read(SessionKeyA).isEmpty())

            reader.write(SessionKeyA, historyMessages("alpha", 1))

            assertEquals(historyMessages("alpha", 1), newStore().read(SessionKeyA))
        }

    private suspend fun seedLegacyRecords() {
        val seeder = legacySeeder()
        seeder.write(LegacySessionKeyA, historyMessages("alpha", 2))
        seeder.writeSessionList(LegacyNamespaceConnection, LegacySessionList)
    }

    private fun legacySeeder(): BoundedHistoryCacheStore =
        BoundedHistoryCacheStore(
            storage = storage,
            cipher = cipher(),
            connectionNamespace = { connectionId -> connectionId.value },
            legacyEndpointNamespace = ::legacyEndpointStorageNamespace,
            clock = clock::instant,
        )

    private fun persistedRecords(): List<CachedHistoryRecord> {
        val record = EncryptedHistoryCacheRecord.decode(requireNotNull(storage.bytes))
        return HistoryCacheRecords.decode(cipher().decrypt(record))
    }

    private fun cipher(): AesGcmHistoryCacheCipher = AesGcmHistoryCacheCipher { key }

    private fun newStore(): BoundedHistoryCacheStore =
        BoundedHistoryCacheStore(
            storage = storage,
            cipher = cipher(),
            clock = clock::instant,
        )

    private fun historyMessages(
        prefix: String,
        count: Int,
    ): List<GatewayHistoryMessage> =
        (1..count).map { index ->
            GatewayHistoryMessage(
                id = "$prefix-message-$index",
                role = if (index % 2 == 0) "assistant" else "user",
                content = "$prefix transcript line $index",
                runId = RunId("$prefix-run-$index"),
                timestamp = "2026-10-2${index % 4}T10:00:0${index % 9}Z",
            )
        }

    private fun hexEncode(value: String): String =
        value.toByteArray(StandardCharsets.UTF_8)
            .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }

    private class MutableClock(
        initial: Instant,
    ) {
        var instantValue: Instant = initial
            private set

        fun instant(): Instant = instantValue

        fun advance(amount: Duration) {
            instantValue += amount
        }
    }

    private class InMemoryHistoryCacheStorage : HistoryCacheStorage {
        var bytes: ByteArray? = null
        var cleared = false

        override fun read(): ByteArray? = bytes?.clone()

        override fun write(bytes: ByteArray) {
            this.bytes = bytes.clone()
            cleared = false
        }

        override fun clear() {
            bytes = null
            cleared = true
        }
    }

    private companion object {
        const val BYTE_MASK = 0xFF
        const val ENDPOINT_A = "https://gateway.example/a"
        val FIRST_INSTANT: Instant = Instant.parse("2026-10-20T10:00:00Z")
        val DefaultConnectionA: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "default")
        val BetaOnSameHost: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "beta")
        val OtherConnection: ConnectionId = ConnectionId.forConnection("https://gateway.example/b", "default")
        val LegacyNamespaceConnection: ConnectionId = ConnectionId(legacyEndpointStorageNamespace(ENDPOINT_A))
        val SessionKeyA = HistoryCacheKey(DefaultConnectionA, SessionId("session-1"))
        val SessionKeyB = HistoryCacheKey(DefaultConnectionA, SessionId("session-2"))
        val BetaOnSameHostKey = HistoryCacheKey(BetaOnSameHost, SessionId("session-1"))
        val OtherConnectionKey = HistoryCacheKey(OtherConnection, SessionId("session-1"))
        val LegacySessionKeyA = HistoryCacheKey(LegacyNamespaceConnection, SessionId("session-1"))
        val LegacySessionList =
            listOf(
                Session(
                    id = SessionId("session-1"),
                    title = "Legacy title",
                    preview = "Legacy preview",
                    pinned = false,
                ),
            )

        init {
            check(connectionStorageNamespace(DefaultConnectionA) != legacyEndpointStorageNamespace(ENDPOINT_A))
        }
    }
}
