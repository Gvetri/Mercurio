package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesModelSelectionStoreTest {
    private val endpoint = "https://gateway.example/profile-a"
    private val otherEndpoint = "https://gateway.example/profile-b"
    private val connection: ConnectionId = connectionScopeFor(endpoint)
    private val otherConnection: ConnectionId = connectionScopeFor(otherEndpoint)

    @Test
    fun a_written_override_round_trips_and_survives_a_restarted_store() {
        val context = RuntimeEnvironment.getApplication()

        SharedPreferencesModelSelectionStore(context).write(connection, ModelSelection("deepseek-v4-flash", "medium"))

        val restored = SharedPreferencesModelSelectionStore(context).read(connection)
        assertEquals(ModelSelection("deepseek-v4-flash", "medium"), restored)
    }

    @Test
    fun clearing_the_override_returns_reads_to_the_server_default_state() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())
        store.write(connection, ModelSelection("deepseek-v4-flash", "medium"))

        store.clear(connection)

        assertNull(store.read(connection))
        store.write(connection, ModelSelection("hermes-agent"))
        assertEquals(ModelSelection("hermes-agent"), store.read(connection))
    }

    @Test
    fun selections_never_leak_across_connections() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())

        store.write(connection, ModelSelection("deepseek-v4-flash", "medium"))

        assertNull(store.read(otherConnection))
        store.clear(connection)
        assertNull(store.read(connection))
    }

    @Test
    fun favorites_toggle_per_connection_and_persist_across_restarts() {
        val context = RuntimeEnvironment.getApplication()
        SharedPreferencesModelSelectionStore(context).setFavorite(connection, "deepseek-v4-flash", favorite = true)
        SharedPreferencesModelSelectionStore(context).setFavorite(otherConnection, "hermes-agent", favorite = true)

        val restarted = SharedPreferencesModelSelectionStore(context)
        assertEquals(setOf("deepseek-v4-flash"), restarted.favorites(connection))
        assertEquals(setOf("hermes-agent"), restarted.favorites(otherConnection))

        restarted.setFavorite(connection, "deepseek-v4-flash", favorite = false)
        assertTrue(restarted.favorites(connection).isEmpty())
        assertEquals(setOf("hermes-agent"), restarted.favorites(otherConnection))
    }

    @Test
    fun recents_are_most_recent_first_deduplicated_and_bounded() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())

        (1..12).forEach { index -> store.recordUse(connection, "model-$index") }
        store.recordUse(connection, "model-12")

        val recents = store.recents(connection)
        assertEquals(10, recents.size)
        assertEquals("model-12", recents.first())
        assertEquals("model-11", recents[1])
        assertEquals("model-3", recents.last())
    }

    @Test
    fun recents_are_isolated_per_connection() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())
        store.recordUse(connection, "model-a")
        store.recordUse(otherConnection, "model-b")

        assertEquals(listOf("model-a"), store.recents(connection))
        assertEquals(listOf("model-b"), store.recents(otherConnection))
    }

    @Test
    fun clearing_one_connection_purges_only_that_connections_records() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())
        store.write(connection, ModelSelection("deepseek-v4-flash", "medium"))
        store.setFavorite(connection, "deepseek-v4-flash", favorite = true)
        store.recordUse(connection, "deepseek-v4-flash")
        store.write(otherConnection, ModelSelection("hermes-agent"))
        store.setFavorite(otherConnection, "hermes-agent", favorite = true)
        store.recordUse(otherConnection, "hermes-agent")

        store.clearForConnection(connection)

        assertNull(store.read(connection))
        assertTrue(store.favorites(connection).isEmpty())
        assertTrue(store.recents(connection).isEmpty())
        assertEquals(ModelSelection("hermes-agent"), store.read(otherConnection))
        assertEquals(setOf("hermes-agent"), store.favorites(otherConnection))
        assertEquals(listOf("hermes-agent"), store.recents(otherConnection))
    }

    @Test
    fun two_profiles_on_one_host_keep_separate_model_selection_records() {
        val store = SharedPreferencesModelSelectionStore(RuntimeEnvironment.getApplication())
        val defaultConnection = connectionScopeFor(endpoint, "default")
        val betaConnection = connectionScopeFor(endpoint, "beta")

        store.write(defaultConnection, ModelSelection("model-default", "high"))
        store.setFavorite(defaultConnection, "model-default", favorite = true)
        store.recordUse(defaultConnection, "model-default")
        store.write(betaConnection, ModelSelection("model-beta", "low"))

        assertEquals(ModelSelection("model-default", "high"), store.read(defaultConnection))
        assertEquals(ModelSelection("model-beta", "low"), store.read(betaConnection))
        assertEquals(setOf("model-default"), store.favorites(defaultConnection))
        assertTrue(store.favorites(betaConnection).isEmpty())
        assertEquals(listOf("model-default"), store.recents(defaultConnection))
        assertTrue(store.recents(betaConnection).isEmpty())

        store.clearForConnection(defaultConnection)

        assertNull(store.read(defaultConnection))
        assertTrue(store.favorites(defaultConnection).isEmpty())
        assertTrue(store.recents(defaultConnection).isEmpty())
        assertEquals(ModelSelection("model-beta", "low"), store.read(betaConnection))
    }

    @Test
    fun legacy_endpoint_records_migrate_only_to_the_default_connection_and_only_once() {
        val context = RuntimeEnvironment.getApplication()
        val store = SharedPreferencesModelSelectionStore(context)
        val defaultConnection = connectionScopeFor(endpoint, "default")
        val betaConnection = connectionScopeFor(endpoint, "beta")
        seedLegacyRecords(context, endpoint)

        store.migrateLegacyEndpoint(endpoint, defaultConnection)
        val afterFirstMigration = store.read(defaultConnection)
        store.migrateLegacyEndpoint(endpoint, defaultConnection)
        store.migrateLegacyEndpoint(endpoint, betaConnection)

        assertEquals(ModelSelection("legacy-model", "high"), afterFirstMigration)
        assertEquals(afterFirstMigration, store.read(defaultConnection))
        assertEquals(setOf("legacy-model"), store.favorites(defaultConnection))
        assertEquals(listOf("legacy-model"), store.recents(defaultConnection))
        assertNull(store.read(betaConnection))
        assertTrue(store.favorites(betaConnection).isEmpty())
        assertTrue(store.recents(betaConnection).isEmpty())
    }

    private fun seedLegacyRecords(
        context: android.content.Context,
        endpoint: String,
    ) {
        val preferences = context.getSharedPreferences("gateway_model_selection", android.content.Context.MODE_PRIVATE)
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        preferences
            .edit()
            .putString("selection.$legacyNamespace.model", "legacy-model")
            .putString("selection.$legacyNamespace.effort", "high")
            .putStringSet("favorites.$legacyNamespace.ids", setOf("legacy-model"))
            .putString(
                "recents.$legacyNamespace.ids",
                android.util.Base64.encodeToString("legacy-model".toByteArray(), android.util.Base64.NO_WRAP),
            )
            .commit()
    }
}
