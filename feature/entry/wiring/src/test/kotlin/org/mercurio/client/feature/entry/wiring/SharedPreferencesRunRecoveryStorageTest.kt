package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesRunRecoveryStorageTest {
    private val connection = connectionScopeFor("https://gateway.example/profile-a")
    private val otherConnection = connectionScopeFor("https://gateway.example/profile-b")

    @Test
    fun round_trip_is_scoped_to_the_current_gateway_connection() {
        val context = RuntimeEnvironment.getApplication()
        var activeConnection: ConnectionId? = connection
        val storage = SharedPreferencesRunRecoveryStorage(context) { activeConnection }
        val entry = RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))

        storage.save(setOf(entry))
        assertEquals(setOf(entry), storage.load())

        activeConnection = otherConnection
        assertTrue(storage.load().isEmpty())

        activeConnection = connection
        assertEquals(setOf(entry), storage.load())
    }

    @Test
    fun clearing_one_connection_removes_its_session_and_run_identifiers_only() {
        val context = RuntimeEnvironment.getApplication()
        val storage = SharedPreferencesRunRecoveryStorage(context) { connection }
        val otherStorage = SharedPreferencesRunRecoveryStorage(context) { otherConnection }
        val entry = RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))
        val otherEntry = RunRecoveryEntry(SessionId("session-2"), RunId("run-2"))

        storage.save(setOf(entry))
        otherStorage.save(setOf(otherEntry))

        storage.clear()

        assertTrue(storage.load().isEmpty())
        assertEquals(setOf(otherEntry), otherStorage.load())
    }

    @Test
    fun two_profiles_on_one_host_keep_separate_recovery_records() {
        val context = RuntimeEnvironment.getApplication()
        val endpoint = "https://gateway.example/profile"
        val defaultStorage = SharedPreferencesRunRecoveryStorage(context) { connectionScopeFor(endpoint, "default") }
        val betaStorage = SharedPreferencesRunRecoveryStorage(context) { connectionScopeFor(endpoint, "beta") }
        val defaultEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-default"))
        val betaEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-beta"))

        defaultStorage.save(setOf(defaultEntry))
        betaStorage.save(setOf(betaEntry))

        assertEquals(setOf(defaultEntry), defaultStorage.load())
        assertEquals(setOf(betaEntry), betaStorage.load())
    }

    @Test
    fun migrating_legacy_recovery_records_reaches_a_canonical_endpoint_spelling_only_once() {
        val context = RuntimeEnvironment.getApplication()
        val endpoint = "https://gateway.example/profile"
        val defaultConnection = connectionScopeFor(endpoint, "default")
        val betaConnection = connectionScopeFor(endpoint, "beta")
        val preferences = context.getSharedPreferences("gateway_run_recovery", 0)
        val legacyEndpoint = " HTTPS://GATEWAY.EXAMPLE:0443/profile/ "
        val legacyKey = "entries.${legacyEndpointScopeNamespace(legacyEndpoint)}"
        val encoded =
            android.util.Base64.encodeToString("session-1".toByteArray(), android.util.Base64.NO_WRAP) +
                "." +
                android.util.Base64.encodeToString("run-1".toByteArray(), android.util.Base64.NO_WRAP)
        preferences.edit().clear().commit()
        preferences.edit().putStringSet(legacyKey, setOf(encoded)).commit()
        val storage =
            SharedPreferencesRunRecoveryStorage(context) { defaultConnection }

        storage.migrateLegacyEndpoint(endpoint, defaultConnection)
        val migrated = storage.load()
        storage.migrateLegacyEndpoint(endpoint, defaultConnection)
        storage.migrateLegacyEndpoint(endpoint, betaConnection)

        assertEquals(setOf(RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))), migrated)
        assertEquals(migrated, storage.load())
        assertEquals(
            emptyList<String>(),
            preferences.all.keys.filter { key ->
                key.startsWith("entries.") &&
                    key != "entries.${connectionStorageNamespace(defaultConnection)}"
            },
        )
        val betaStorage = SharedPreferencesRunRecoveryStorage(context) { betaConnection }
        assertTrue(betaStorage.load().isEmpty())
    }

    @Test
    fun malformed_persisted_values_are_ignored_without_exposing_transcript_data() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("gateway_run_recovery", 0)
        val storage =
            SharedPreferencesRunRecoveryStorage(context) { connectionScopeFor("https://gateway.example/profile") }

        storage.save(emptySet())
        val entriesKey = requireNotNull(preferences.all.keys.single { it.startsWith("entries.") })
        preferences.edit().putStringSet(entriesKey, setOf("not-an-entry", "%%%.")).commit()

        assertTrue(storage.load().isEmpty())
    }
}
