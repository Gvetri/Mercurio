package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.HISTORY_CACHE_MAX_MESSAGES
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionId
import java.time.Duration
import java.time.Instant
import javax.crypto.spec.SecretKeySpec

class HistoryCacheSessionListStoreTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val storage = InMemoryStorage()
    private val clock = MutableClock(FIRST_INSTANT)
    private val store = newStore()

    @Test
    fun a_written_session_list_is_read_back_in_written_order() =
        runBlocking<Unit> {
            val sessions = listOf(session("s-1", "First"), session("s-2", "Second"))

            store.writeSessionList(CONNECTION_A, sessions)

            assertEquals(sessions, store.readSessionList(CONNECTION_A))
        }

    @Test
    fun writing_the_list_again_replaces_the_cached_copy_wholly() =
        runBlocking<Unit> {
            val before = listOf(session("s-1", "Old title"), session("s-2", "Only if re-listed"))
            store.writeSessionList(CONNECTION_A, before)

            store.writeSessionList(CONNECTION_A, listOf(session("s-3", "Fresh page")))

            assertEquals(listOf(session("s-3", "Fresh page")), store.readSessionList(CONNECTION_A))
        }

    @Test
    fun an_empty_authoritative_list_clears_the_cached_entries() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))

            store.writeSessionList(CONNECTION_A, emptyList())

            assertTrue(store.readSessionList(CONNECTION_A).isEmpty())
        }

    @Test
    fun two_profiles_on_one_host_never_read_each_others_lists() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))

            assertTrue(store.readSessionList(BETA_ON_SAME_HOST).isEmpty())
            assertTrue(store.readSessionList(CONNECTION_B).isEmpty())

            store.writeSessionList(BETA_ON_SAME_HOST, listOf(session("s-2", "Second")))
            store.writeSessionList(CONNECTION_B, listOf(session("s-3", "Third")))

            assertEquals(listOf(session("s-1", "First")), store.readSessionList(CONNECTION_A))
            assertEquals(listOf(session("s-2", "Second")), store.readSessionList(BETA_ON_SAME_HOST))
            assertEquals(listOf(session("s-3", "Third")), store.readSessionList(CONNECTION_B))
        }

    @Test
    fun clearing_one_connection_purges_its_cached_list_but_not_another_connections() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))
            store.writeSessionList(BETA_ON_SAME_HOST, listOf(session("s-2", "Second")))

            store.clearForConnection(CONNECTION_A)

            assertTrue(store.readSessionList(CONNECTION_A).isEmpty())
            assertEquals(listOf(session("s-2", "Second")), store.readSessionList(BETA_ON_SAME_HOST))
        }

    @Test
    fun a_cached_list_expires_after_the_age_bound_like_transcripts() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))

            clock.advance(Duration.ofDays(7).plusSeconds(1))

            assertTrue(store.readSessionList(CONNECTION_A).isEmpty())
        }

    @Test
    fun a_cached_list_exactly_at_the_age_bound_is_still_returned() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))

            clock.advance(Duration.ofDays(7))

            assertEquals(listOf(session("s-1", "First")), store.readSessionList(CONNECTION_A))
        }

    @Test
    fun a_restarted_store_reads_the_same_cached_list() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First"), session("s-2", "Second")))

            assertEquals(
                listOf(session("s-1", "First"), session("s-2", "Second")),
                newStore().readSessionList(CONNECTION_A),
            )
        }

    @Test
    fun nullable_session_fields_round_trip_through_the_cache_record_format() =
        runBlocking<Unit> {
            val sparse = listOf(Session(id = SessionId("s-1"), title = null, preview = null, pinned = true))

            store.writeSessionList(CONNECTION_A, sparse)

            assertEquals(sparse, newStore().readSessionList(CONNECTION_A))
        }

    @Test
    fun cached_transcripts_and_the_cached_list_do_not_disturb_each_other() =
        runBlocking<Unit> {
            val messages = listOf(GatewayHistoryMessage(id = "m1", role = "user", content = "hello"))

            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))
            store.write(SessionKeyA, messages)

            assertEquals(messages, newStore().read(SessionKeyA))
            assertEquals(listOf(session("s-1", "First")), newStore().readSessionList(CONNECTION_A))
        }

    @Test
    fun a_cached_list_does_not_consume_the_message_bound() =
        runBlocking<Unit> {
            val count = HISTORY_CACHE_MAX_MESSAGES
            store.writeSessionList(CONNECTION_A, (1..50).map { session("s-$it", "Session $it") })
            store.write(SessionKeyA, historyMessages(count))

            val retained = store.read(SessionKeyA).size + store.read(SessionKeyB).size

            assertEquals(count, retained)
            assertEquals(50, store.readSessionList(CONNECTION_A).size)
        }

    @Test
    fun the_reserved_list_slot_is_never_readable_as_a_session_transcript() =
        runBlocking<Unit> {
            store.writeSessionList(CONNECTION_A, listOf(session("s-1", "First")))

            assertTrue(store.read(HistoryCacheKey(CONNECTION_A, SessionId("session-list"))).isEmpty())
        }

    private fun newStore(): BoundedHistoryCacheStore =
        BoundedHistoryCacheStore(
            storage = storage,
            cipher = AesGcmHistoryCacheCipher { key },
            clock = clock::instant,
        )

    private fun session(
        id: String,
        title: String?,
    ): Session = Session(id = SessionId(id), title = title, preview = "preview-$id", pinned = false)

    private fun historyMessages(count: Int): List<GatewayHistoryMessage> =
        (1..count).map { index ->
            GatewayHistoryMessage(
                id = "alpha-message-$index",
                role = "user",
                content = "alpha transcript line $index",
            )
        }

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

    private class InMemoryStorage : HistoryCacheStorage {
        var bytes: ByteArray? = null

        override fun read(): ByteArray? = bytes?.clone()

        override fun write(bytes: ByteArray) {
            this.bytes = bytes.clone()
        }

        override fun clear() {
            bytes = null
        }
    }

    private companion object {
        val FIRST_INSTANT: Instant = Instant.parse("2026-10-24T08:00:00Z")
        const val ENDPOINT_A = "https://gateway.example/a"
        val CONNECTION_A: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "default")
        val BETA_ON_SAME_HOST: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "beta")
        val CONNECTION_B: ConnectionId = ConnectionId.forConnection("https://gateway.example/b", "default")
        val SessionKeyA = HistoryCacheKey(CONNECTION_A, SessionId("session-1"))
        val SessionKeyB = HistoryCacheKey(CONNECTION_A, SessionId("session-2"))
    }
}
