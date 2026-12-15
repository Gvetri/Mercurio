package org.mercurio.client.feature.entry.wiring

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesRunSubmissionUncertaintyStoreTest {
    private val connection: ConnectionId = connectionScopeFor("https://gateway.example/profile")
    private val key = PendingRunSubmissionKey(connection, SessionId("session-1"))

    @Test
    fun two_profiles_on_one_host_keep_separate_uncertainty_markers() =
        runBlocking<Unit> {
            val store = SharedPreferencesRunSubmissionUncertaintyStore(RuntimeEnvironment.getApplication())
            val defaultKey =
                PendingRunSubmissionKey(
                    connectionScopeFor("https://gateway.example/profile", "default"),
                    SessionId("session-1"),
                )
            val betaKey =
                PendingRunSubmissionKey(
                    connectionScopeFor("https://gateway.example/profile", "beta"),
                    SessionId("session-1"),
                )
            store.remove(defaultKey)
            store.remove(betaKey)

            try {
                assertTrue(store.add(defaultKey, emptySet(), "attempt-1"))
                assertFalse(store.contains(betaKey))
                assertTrue(store.add(betaKey, emptySet(), "attempt-2"))
                assertTrue(store.contains(defaultKey))
                assertTrue(store.contains(betaKey))
            } finally {
                store.remove(defaultKey)
                store.remove(betaKey)
            }
        }

    @Test
    fun clearing_one_connection_removes_its_uncertainty_markers_only() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val otherConnection = connectionScopeFor("https://gateway.example/profile-b")
            val store = SharedPreferencesRunSubmissionUncertaintyStore(context)
            val otherKey = PendingRunSubmissionKey(otherConnection, SessionId("session-2"))

            store.add(key, emptySet(), "attempt-1")
            store.add(otherKey, emptySet(), "attempt-2")

            store.clearForConnection(connection)

            assertFalse(store.contains(key))
            assertTrue(store.contains(otherKey))
            store.remove(otherKey)
        }

    @Test
    fun an_accepted_add_stays_successful_when_a_listener_removes_the_written_marker() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val writer = SharedPreferencesRunSubmissionUncertaintyStore(context)
            val remover = SharedPreferencesRunSubmissionUncertaintyStore(context)
            val preferences = context.getSharedPreferences("gateway_run_submission_uncertainty", Context.MODE_PRIVATE)
            val removal = CompletableDeferred<Boolean>()
            val removalScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val listener =
                SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    removalScope.launch {
                        removal.complete(runCatching { remover.remove(key, "attempt-1") }.getOrDefault(false))
                    }
                }
            writer.remove(key)
            preferences.registerOnSharedPreferenceChangeListener(listener)

            try {
                val accepted = writer.add(key, emptySet(), "attempt-1")
                assertTrue("The listener must remove the successfully written marker", removal.await())
                assertTrue("The successful write must remain accepted", accepted)
                assertFalse(writer.contains(key))
            } finally {
                preferences.unregisterOnSharedPreferenceChangeListener(listener)
                removalScope.cancel()
                writer.remove(key)
            }
        }

    @Test
    fun a_pre_send_marker_survives_store_recreation_and_keeps_only_identifier_state() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val knownRunId = RunId("known-run")
            val submittedRunId = RunId("submitted-run")
            val store = SharedPreferencesRunSubmissionUncertaintyStore(context)
            store.remove(key)

            try {
                store.add(key, setOf(knownRunId))
                store.bindRun(key, submittedRunId)
                store.markAmbiguous(key)

                val recreated = SharedPreferencesRunSubmissionUncertaintyStore(context)
                assertTrue(recreated.contains(key))
                assertEquals(setOf(knownRunId), recreated.knownRunIds(key))
                assertEquals(submittedRunId, recreated.boundRunId(key))
                assertFalse(recreated.isSettled(key))
                assertTrue(recreated.requiresRunMatch(key))
            } finally {
                store.remove(key)
            }
        }

    @Test
    fun an_older_attempt_cannot_bind_or_remove_a_newer_marker() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val firstRunId = RunId("first-run")
            val secondRunId = RunId("second-run")
            val store = SharedPreferencesRunSubmissionUncertaintyStore(context)
            store.remove(key)

            try {
                assertTrue(store.add(key, emptySet(), "attempt-1"))
                assertTrue(store.remove(key, "attempt-1"))
                assertTrue(store.add(key, setOf(firstRunId), "attempt-2"))
                assertFalse(store.add(key, emptySet(), "attempt-1"))
                assertFalse(store.bindRun(key, secondRunId, "attempt-1"))
                assertEquals(null, store.boundRunId(key))
                assertFalse(store.removeIfKnownRunIdsMatch(key, setOf(firstRunId), "attempt-1"))
                assertTrue(store.contains(key))
                assertTrue(store.bindRun(key, secondRunId, "attempt-2"))
                assertTrue(store.removeIfKnownRunIdsMatch(key, setOf(firstRunId), "attempt-2"))
                assertFalse(store.contains(key))
            } finally {
                store.remove(key)
            }
        }

    @Test
    fun removal_requires_the_complete_uncertainty_snapshot_to_match() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val store = SharedPreferencesRunSubmissionUncertaintyStore(context)
            store.remove(key)

            try {
                assertTrue(store.add(key, setOf(RunId("known-run")), "attempt-1"))
                val snapshot = requireNotNull(store.snapshot(key))
                assertTrue(store.markAmbiguous(key, "attempt-1"))
                assertFalse(store.removeIfSnapshotMatches(key, snapshot))
                assertTrue(store.contains(key))
                assertTrue(store.removeIfSnapshotMatches(key, requireNotNull(store.snapshot(key))))
                assertFalse(store.contains(key))
            } finally {
                store.remove(key)
            }
        }

    @Test
    fun legacy_endpoint_markers_migrate_only_to_the_default_connection_and_only_once() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val endpoint = "https://gateway.example/profile"
            val defaultConnection = connectionScopeFor(endpoint, "default")
            val betaConnection = connectionScopeFor(endpoint, "beta")
            val defaultKey = PendingRunSubmissionKey(defaultConnection, SessionId("session-1"))
            val betaKey = PendingRunSubmissionKey(betaConnection, SessionId("session-1"))
            val preferences = context.getSharedPreferences("gateway_run_submission_uncertainty", Context.MODE_PRIVATE)
            val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
            val sessionPart =
                android.util.Base64.encodeToString(
                    "session-1".toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP,
                )
            val attemptPart =
                android.util.Base64.encodeToString(
                    "attempt-legacy".toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP,
                )
            val runPart =
                android.util.Base64.encodeToString(
                    "known-run".toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP,
                )
            preferences.edit().clear().commit()
            preferences
                .edit()
                .putString("records.$legacyNamespace.$sessionPart", "2|$attemptPart|0|0||$runPart")
                .commit()
            val store = SharedPreferencesRunSubmissionUncertaintyStore(context)

            store.migrateLegacyEndpoint(endpoint, defaultConnection)
            val migrated = store.contains(defaultKey)
            store.migrateLegacyEndpoint(endpoint, defaultConnection)
            store.migrateLegacyEndpoint(endpoint, betaConnection)

            assertTrue(migrated)
            assertTrue(store.contains(defaultKey))
            assertEquals(setOf(RunId("known-run")), store.knownRunIds(defaultKey))
            assertFalse(store.contains(betaKey))
            assertEquals(
                emptyList<String>(),
                preferences.all.keys.filter { it.startsWith("records.$legacyNamespace.") },
            )
            store.remove(defaultKey)
        }
}
