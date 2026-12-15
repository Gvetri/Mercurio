package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

class HistoryCacheStoreTest {
    @Test
    fun the_cache_bounds_are_the_fixed_spec_values() {
        assertEquals(5_000, HISTORY_CACHE_MAX_MESSAGES)
        assertEquals(7, HISTORY_CACHE_MAX_AGE_DAYS)
    }

    @Test
    fun the_in_memory_default_holds_no_messages_and_stays_inert() {
        val connectionId = ConnectionId.forConnection("https://gateway.example", "default")
        val key = HistoryCacheKey(connectionId, SessionId("session-1"))

        assertTrue(NoOpHistoryCacheStore is HistoryCacheStore)
        assertTrue(NoOpHistoryCacheStore.read(key).isEmpty())

        runSuspend {
            NoOpHistoryCacheStore.write(key, listOf(GatewayHistoryMessage(id = "m1", role = "user", content = "hello")))
            NoOpHistoryCacheStore.clearForConnection(connectionId)
            NoOpHistoryCacheStore.migrateLegacyEndpoint("https://gateway.example", connectionId)
            NoOpHistoryCacheStore.clear()
        }

        assertTrue(NoOpHistoryCacheStore.read(key).isEmpty())
    }
}

private fun runSuspend(block: suspend () -> Unit) {
    block.startCoroutine(
        object : Continuation<Unit> {
            override val context = EmptyCoroutineContext

            override fun resumeWith(result: Result<Unit>) {
                result.getOrThrow()
            }
        },
    )
}
