package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SessionDraftKey
import org.mercurio.client.feature.entry.domain.SessionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesSessionDraftStoreTest {
    private val endpoint = "https://gateway.example/profile"
    private val defaultConnection: ConnectionId = connectionScopeFor(endpoint, "default")
    private val betaConnection: ConnectionId = connectionScopeFor(endpoint, "beta")
    private val sessionId = SessionId("session-1")

    @Test
    fun a_written_draft_round_trips_and_survives_a_restarted_store() {
        val context = RuntimeEnvironment.getApplication()
        val key = SessionDraftKey(defaultConnection, sessionId)

        SharedPreferencesSessionDraftStore(context).write(key, "typed text")

        assertEquals("typed text", SharedPreferencesSessionDraftStore(context).read(key))
        SharedPreferencesSessionDraftStore(context).remove(key)
        assertNull(SharedPreferencesSessionDraftStore(context).read(key))
    }

    @Test
    fun two_profiles_on_one_host_keep_separate_drafts_for_one_session_id() {
        val store = SharedPreferencesSessionDraftStore(RuntimeEnvironment.getApplication())
        val defaultKey = SessionDraftKey(defaultConnection, sessionId)
        val betaKey = SessionDraftKey(betaConnection, sessionId)

        store.write(defaultKey, "default draft")
        store.write(betaKey, "beta draft")

        assertEquals("default draft", store.read(defaultKey))
        assertEquals("beta draft", store.read(betaKey))
    }

    @Test
    fun clearing_one_connection_removes_only_that_connections_drafts() {
        val store = SharedPreferencesSessionDraftStore(RuntimeEnvironment.getApplication())
        val defaultKey = SessionDraftKey(defaultConnection, sessionId)
        val betaKey = SessionDraftKey(betaConnection, sessionId)
        store.write(defaultKey, "default draft")
        store.write(betaKey, "beta draft")

        store.clearForConnection(defaultConnection)

        assertNull(store.read(defaultKey))
        assertEquals("beta draft", store.read(betaKey))
    }

    @Test
    fun legacy_endpoint_drafts_migrate_only_to_the_default_connection_and_only_once() {
        val context = RuntimeEnvironment.getApplication()
        val store = SharedPreferencesSessionDraftStore(context)
        val defaultKey = SessionDraftKey(defaultConnection, sessionId)
        val betaKey = SessionDraftKey(betaConnection, sessionId)
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        val sessionPart = encode(sessionId.value)
        context
            .getSharedPreferences("gateway_session_drafts", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("drafts.$legacyNamespace.$sessionPart", "legacy draft")
            .commit()

        store.migrateLegacyEndpoint(endpoint, defaultConnection)
        val afterFirstMigration = store.read(defaultKey)
        store.migrateLegacyEndpoint(endpoint, defaultConnection)
        store.migrateLegacyEndpoint(endpoint, betaConnection)

        assertEquals("legacy draft", afterFirstMigration)
        assertEquals("legacy draft", store.read(defaultKey))
        assertNull(store.read(betaKey))
        assertEquals(
            emptyList<String>(),
            context
                .getSharedPreferences("gateway_session_drafts", Context.MODE_PRIVATE)
                .all
                .keys
                .filter { key -> key.startsWith("drafts.$legacyNamespace.") },
        )
        store.remove(defaultKey)
    }

    @Test
    fun migrating_legacy_drafts_never_overwrites_a_current_connection_draft() {
        val context = RuntimeEnvironment.getApplication()
        val store = SharedPreferencesSessionDraftStore(context)
        val defaultKey = SessionDraftKey(defaultConnection, sessionId)
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        store.write(defaultKey, "current draft")
        context
            .getSharedPreferences("gateway_session_drafts", Context.MODE_PRIVATE)
            .edit()
            .putString("drafts.$legacyNamespace.${encode(sessionId.value)}", "legacy draft")
            .commit()

        store.migrateLegacyEndpoint(endpoint, defaultConnection)

        assertEquals("current draft", store.read(defaultKey))
        store.remove(defaultKey)
    }

    private fun encode(value: String): String =
        android.util.Base64.encodeToString(value.toByteArray(), android.util.Base64.NO_WRAP)
}
