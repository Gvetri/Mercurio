package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnection
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository

class RemoveGatewayConnectionTest {
    private val connectionId = ConnectionId.forConnection("https://gateway.example", "default")

    @Test
    fun removes_the_connection_and_all_connection_specific_local_data() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))
        var clearedConnection: ConnectionId? = null

        runBlocking {
            RemoveGatewayConnection(repository, removedConnectionId = { connectionId }) { connection ->
                clearedConnection = connection
            }.execute()
        }

        assertEquals(connectionId, clearedConnection)
        assertNull(repository.load())
    }

    @Test
    fun the_connection_id_is_captured_before_the_saved_connection_is_cleared() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))
        repository.currentId = connectionId
        var clearedConnection: ConnectionId? = null

        runBlocking {
            RemoveGatewayConnection(repository, removedConnectionId = { repository.currentId }) { connection ->
                clearedConnection = connection
            }.execute()
        }

        assertEquals(connectionId, clearedConnection)
        assertNull(repository.currentId)
    }

    @Test
    fun cleanup_still_runs_when_the_connection_id_cannot_be_read() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))
        var clearedConnection: ConnectionId? = connectionId
        var clearedConnectionSpecificData = false

        val failure =
            runCatching {
                runBlocking {
                    RemoveGatewayConnection(
                        repository,
                        removedConnectionId = { throw ClassCastException("The stored connection is unreadable.") },
                    ) { connection ->
                        clearedConnection = connection
                        clearedConnectionSpecificData = true
                    }.execute()
                }
            }.exceptionOrNull()

        assertTrue(failure != null)
        assertTrue(repository.cleared)
        assertTrue(clearedConnectionSpecificData)
        assertNull(clearedConnection)
    }

    @Test
    fun a_suspending_cleanup_hook_runs_to_completion_across_the_coroutine_boundary() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))
        var clearedConnection: ConnectionId? = null

        runBlocking {
            RemoveGatewayConnection(repository, removedConnectionId = { connectionId }) { connection ->
                delay(1)
                clearedConnection = connection
            }.execute()
        }

        assertEquals(connectionId, clearedConnection)
        assertNull(repository.load())
    }

    @Test
    fun the_default_clear_hook_still_removes_the_saved_connection() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))

        runBlocking { RemoveGatewayConnection(repository).execute() }

        assertNull(repository.load())
    }

    @Test
    fun the_default_removed_connection_id_is_null_and_the_cleanup_still_runs() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))
        var clearedConnection: ConnectionId? = connectionId
        var cleanupRan = false

        runBlocking {
            RemoveGatewayConnection(repository) { connection ->
                clearedConnection = connection
                cleanupRan = true
            }.execute()
        }

        assertTrue(cleanupRan)
        assertNull(clearedConnection)
        assertNull(repository.load())
    }

    @Test
    fun a_failing_cleanup_hook_propagates_its_own_failure() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))

        val failure =
            runCatching {
                runBlocking {
                    RemoveGatewayConnection(repository, removedConnectionId = { connectionId }) {
                        error("cleanup failed")
                    }.execute()
                }
            }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(repository.cleared)
    }

    @Test
    fun a_cancelled_cleanup_hook_reports_cancellation_not_the_earlier_failure() {
        val repository = FakeGatewayConnectionRepository(GatewayConnection("https://gateway.example", "token"))

        val failure =
            runCatching {
                runBlocking {
                    RemoveGatewayConnection(
                        repository,
                        removedConnectionId = { throw ClassCastException("The stored connection is unreadable.") },
                    ) { throw CancellationException("stopped") }.execute()
                }
            }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertTrue(repository.cleared)
    }

    private class FakeGatewayConnectionRepository(
        private var connection: GatewayConnection?,
    ) : GatewayConnectionRepository {
        var currentId: ConnectionId? = null
        var cleared = false

        override fun load(): GatewayConnection? = connection

        override fun save(connection: GatewayConnection) {
            this.connection = connection
        }

        override fun clear() {
            connection = null
            currentId = null
            cleared = true
        }
    }
}
