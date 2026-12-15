package org.mercurio.client.feature.entry.wiring

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.AesGcmHistoryCacheCipher
import org.mercurio.client.feature.entry.data.BoundedHistoryCacheStore
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidKeyStoreHistoryCacheStoreTest {
    private val cipherKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val defaultConnection = connectionScopeFor("https://gateway.example/a", "default")
    private val betaConnection = connectionScopeFor("https://gateway.example/a", "beta")
    private val otherConnection = connectionScopeFor("https://gateway.example/b", "default")

    private fun newStore(): BoundedHistoryCacheStore = storeFor(RuntimeEnvironment.getApplication())

    @Test
    fun the_cache_blob_lives_in_the_no_backup_dir_and_holds_no_plaintext() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val store = storeFor(context)
            val cacheKey = HistoryCacheKey(defaultConnection, SessionId("session-1"))

            store.write(cacheKey, listOf(message("m1", "plaintext transcript marker")))

            val file = File(context.noBackupFilesDir, AndroidKeyStoreHistoryCacheStorage.CACHE_FILE_NAME)
            assertTrue(file.isFile)
            assertEquals(context.noBackupFilesDir, file.parentFile)
            val raw = file.readBytes().toString(StandardCharsets.ISO_8859_1)
            assertFalse(raw.contains("plaintext transcript"))
            assertFalse(raw.contains("session-1"))
            assertEquals("plaintext transcript marker", store.read(cacheKey).single().content)
        }

    @Test
    fun two_profiles_on_one_host_keep_separate_cache_content() =
        runBlocking<Unit> {
            val store = newStore()
            val defaultKey = HistoryCacheKey(defaultConnection, SessionId("session-1"))
            val betaKey = HistoryCacheKey(betaConnection, SessionId("session-1"))
            val otherKey = HistoryCacheKey(otherConnection, SessionId("session-1"))
            val messages = listOf(message("m1", "default profile content"))

            store.write(defaultKey, messages)
            store.writeSessionList(defaultConnection, listOf(session("default-session")))

            assertEquals(messages, store.read(defaultKey))
            assertTrue(store.read(betaKey).isEmpty())
            assertTrue(store.read(otherKey).isEmpty())
            assertTrue(store.readSessionList(betaConnection).isEmpty())
            assertTrue(store.readSessionList(otherConnection).isEmpty())
        }

    @Test
    fun clearing_one_connection_purges_only_that_connections_namespace() =
        runBlocking<Unit> {
            val store = newStore()
            val purgedKey = HistoryCacheKey(defaultConnection, SessionId("session-1"))
            val profileKey = HistoryCacheKey(betaConnection, SessionId("session-1"))
            val keptKey = HistoryCacheKey(otherConnection, SessionId("session-1"))

            store.write(purgedKey, listOf(message("m1", "purged connection content")))
            store.write(profileKey, listOf(message("m2", "kept profile content")))
            store.write(keptKey, listOf(message("m3", "kept endpoint content")))
            store.writeSessionList(defaultConnection, listOf(session("purged")))
            store.writeSessionList(betaConnection, listOf(session("kept")))

            store.clearForConnection(defaultConnection)

            assertTrue(store.read(purgedKey).isEmpty())
            assertTrue(store.readSessionList(defaultConnection).isEmpty())
            assertEquals(listOf(message("m2", "kept profile content")), store.read(profileKey))
            assertEquals(listOf(session("kept")), store.readSessionList(betaConnection))
            assertEquals(listOf(message("m3", "kept endpoint content")), store.read(keptKey))
        }

    @Test
    fun the_factory_wires_a_store_that_reads_empty_before_any_content_is_cached() =
        runBlocking<Unit> {
            val store: HistoryCacheStore = buildHistoryCacheStore(RuntimeEnvironment.getApplication())

            assertTrue(store.read(HistoryCacheKey(defaultConnection, SessionId("session-1"))).isEmpty())
        }

    @Test
    fun the_namespaces_are_the_sha256_of_the_connection_id_and_the_normalized_legacy_endpoint() =
        runBlocking<Unit> {
            assertEquals(
                "192a7aef3684b4a4ca681d15e7d3ee103f0e89b93441790907174b9035e8bafd",
                legacyEndpointScopeNamespace("https://GATEWAY.example:443/a/"),
            )
            assertEquals(
                "1f5982e38e2b8ea34c7ca9d580481292421314f4f33ce24309224df7186621e9",
                legacyEndpointScopeNamespace("  gateway invalid  "),
            )
            assertNotEquals(
                legacyEndpointScopeNamespace("https://gateway.example/a"),
                connectionStorageNamespace(defaultConnection),
            )
            assertNotEquals(
                connectionStorageNamespace(defaultConnection),
                connectionStorageNamespace(betaConnection),
            )
        }

    @Test
    fun the_cache_key_alias_is_not_the_saved_credential_alias() =
        runBlocking<Unit> {
            assertNotEquals(
                AndroidKeyStoreGatewayCredentialStore.KEY_ALIAS,
                AndroidKeyStoreHistoryCacheStorage.KEY_ALIAS,
            )
        }

    private fun storeFor(context: Context): BoundedHistoryCacheStore =
        BoundedHistoryCacheStore(
            storage = AndroidKeyStoreHistoryCacheStorage(context),
            cipher = AesGcmHistoryCacheCipher { cipherKey },
            connectionNamespace = ::connectionStorageNamespace,
            legacyEndpointNamespace = ::legacyEndpointScopeNamespace,
        )

    private fun session(id: String): Session = Session(SessionId(id), "Session $id", "Preview", false)

    private fun message(
        id: String,
        content: String,
    ): GatewayHistoryMessage = GatewayHistoryMessage(id = id, role = "user", content = content)
}
