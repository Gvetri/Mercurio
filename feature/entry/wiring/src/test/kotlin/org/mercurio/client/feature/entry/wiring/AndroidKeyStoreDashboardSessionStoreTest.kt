package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidKeyStoreDashboardSessionStoreTest {
    private val testKey = SecretKeySpec(ByteArray(32) { index -> index.toByte() }, "AES")

    @Test
    fun a_saved_session_round_trips_and_lives_encrypted_in_the_no_backup_directory() {
        val context = RuntimeEnvironment.getApplication()
        val store = testStore(context)
        val session = session("https://gateway.example")

        store.save(INSTANCE_KEY, session)

        assertEquals(session, store.load(INSTANCE_KEY))
        val file = File(context.noBackupFilesDir, "dashboard_session_${dashboardSessionNamespace(INSTANCE_KEY)}.enc")
        assertTrue(file.isFile)
        assertEquals(context.noBackupFilesDir, file.parentFile)
        val raw = file.readBytes().toString(StandardCharsets.ISO_8859_1)
        assertFalse(raw.contains("synthetic-access"))
        assertFalse(raw.contains("synthetic-refresh"))
    }

    @Test
    fun two_instances_keep_separate_sessions_in_separate_files() {
        val context = RuntimeEnvironment.getApplication()
        val store = testStore(context)
        val first = session("https://first.example")
        val second = session("https://second.example")

        store.save("synthetic-install-1", first)
        store.save("synthetic-install-2", second)

        assertEquals(first, store.load("synthetic-install-1"))
        assertEquals(second, store.load("synthetic-install-2"))
        assertTrue(
            File(context.noBackupFilesDir, "dashboard_session_${dashboardSessionNamespace("synthetic-install-1")}.enc")
                .isFile,
        )
        assertTrue(
            File(context.noBackupFilesDir, "dashboard_session_${dashboardSessionNamespace("synthetic-install-2")}.enc")
                .isFile,
        )
    }

    @Test
    fun clearing_an_instance_session_removes_only_that_instances_session() {
        val context = RuntimeEnvironment.getApplication()
        val store = testStore(context)
        store.save("synthetic-install-1", session("https://first.example"))
        store.save("synthetic-install-2", session("https://second.example"))

        store.clear("synthetic-install-1")

        assertNull(store.load("synthetic-install-1"))
        assertEquals("https://second.example", store.load("synthetic-install-2")?.dashboardOrigin)
    }

    @Test
    fun migrating_an_origin_keyed_session_moves_it_to_the_install_id_namespace() {
        val context = RuntimeEnvironment.getApplication()
        val store = testStore(context)
        val session = session("https://gateway.example")
        store.save("https://gateway.example", session)

        store.migrate("https://gateway.example", INSTANCE_KEY)

        assertNull(store.load("https://gateway.example"))
        assertEquals(session, store.load(INSTANCE_KEY))
    }

    @Test
    fun nothing_leaks_into_shared_preferences() {
        val context = RuntimeEnvironment.getApplication()
        val store = testStore(context)

        store.save(INSTANCE_KEY, session("https://gateway.example"))

        val sharedPreferencesDirectory = File(context.applicationInfo.dataDir, "shared_prefs")
        val sharedPreferences =
            sharedPreferencesDirectory
                .walkTopDown()
                .filter(File::isFile)
                .joinToString(separator = "\n") { file -> file.readText() }
        assertFalse(sharedPreferences.contains("synthetic-access"))
        assertFalse(sharedPreferences.contains("synthetic-refresh"))
    }

    @Test
    fun the_namespace_is_the_sha256_of_the_instance_key() {
        assertEquals(
            "8a80e58adbc36213e5650d947691a3f547146a7c172ebf79a606aa7a1592725e",
            dashboardSessionNamespace(INSTANCE_KEY),
        )
        assertEquals(
            "eb8aeaa7d6dcc18abb2804c93fb01cd25864d4d5a62cff2bd38f95232a68928c",
            dashboardSessionNamespace("https://other.example"),
        )
        assertNotEquals(
            dashboardSessionNamespace("synthetic-install-1"),
            dashboardSessionNamespace("synthetic-install-2"),
        )
    }

    @Test
    fun the_public_store_reads_an_unknown_instance_as_empty_and_clear_is_idempotent() {
        val store = AndroidKeyStoreDashboardSessionStore(RuntimeEnvironment.getApplication())

        assertNull(store.load("synthetic-install-1"))
        store.clear("synthetic-install-1")
        assertNull(store.load("synthetic-install-1"))
    }

    private fun testStore(context: Context): AndroidKeyStoreDashboardSessionStore =
        AndroidKeyStoreDashboardSessionStore(context) { file, alias ->
            AndroidKeyStoreCredentialSlot(
                credentialFile = file,
                keyAlias = alias,
                keyProvider = { _, _ -> testKey },
                keyDelete = { _, _ -> null },
            )
        }

    private fun session(origin: String): DashboardSession =
        DashboardSession(
            accessToken = "synthetic-access",
            refreshToken = "synthetic-refresh",
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = origin,
        )

    private companion object {
        const val INSTANCE_KEY = "synthetic-install-1"
    }
}
