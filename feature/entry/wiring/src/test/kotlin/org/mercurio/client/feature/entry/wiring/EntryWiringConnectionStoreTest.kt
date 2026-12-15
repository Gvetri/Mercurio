package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.data.InMemoryGatewayCredentialStore
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryWiringConnectionStoreTest {
    @Test
    fun two_saved_connections_persist_across_repository_recreation_with_distinct_credentials() {
        val context = RuntimeEnvironment.getApplication()
        SharedPreferencesSavedConnectionStorage(context).clear()
        val credentialStore = InMemoryGatewayCredentialStore()
        val overrides =
            EntryWiringOverrides(
                gatewayConnectionDataSource = InMemoryGatewayConnectionDataSource(),
                credentialStore = credentialStore,
            )
        val first = EntryWiring.createSavedConnectionRepository(context, overrides)
        val alpha = connection("connection-alpha", "https://alpha.example", "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", "beta-token")

        first.save(alpha)
        first.save(beta)
        first.switchActive(beta.id)

        val recreated = EntryWiring.createSavedConnectionRepository(context, overrides)
        assertEquals(listOf(alpha, beta), recreated.connections())
        assertEquals(beta, recreated.activeConnection())
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        assertEquals("beta-token", credentialStore.load(beta.id))
    }

    @Test
    fun the_legacy_connection_migrates_through_production_wiring_once() {
        val context = RuntimeEnvironment.getApplication()
        SharedPreferencesSavedConnectionStorage(context).clear()
        val credentialStore = InMemoryGatewayCredentialStore().apply { save("legacy-token") }
        val overrides =
            EntryWiringOverrides(
                gatewayConnectionDataSource =
                    InMemoryGatewayConnectionDataSource("https://gateway.example/profile"),
                credentialStore = credentialStore,
            )
        val expected =
            SavedGatewayConnection(
                id = ConnectionId.forConnection("https://gateway.example/profile", "default"),
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = "legacy-token",
            )

        val repository = EntryWiring.createSavedConnectionRepository(context, overrides)

        assertEquals(listOf(expected), repository.connections())
        assertEquals(expected, repository.activeConnection())

        val recreated = EntryWiring.createSavedConnectionRepository(context, overrides)

        assertEquals(listOf(expected), recreated.connections())
        assertEquals(expected, recreated.activeConnection())
        assertEquals("legacy-token", recreated.activeConnection()?.credential)
    }

    @Test
    fun a_corrupt_catalog_fails_closed() {
        val context = RuntimeEnvironment.getApplication()
        SharedPreferencesSavedConnectionStorage(context).write("not-a-catalog")
        val repository =
            EntryWiring.createSavedConnectionRepository(
                context,
                EntryWiringOverrides(
                    gatewayConnectionDataSource = InMemoryGatewayConnectionDataSource(),
                    credentialStore = InMemoryGatewayCredentialStore(),
                ),
            )

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
    }

    private fun connection(
        id: String,
        origin: String,
        credential: String,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId(id),
            machineLabel = "machine",
            instance = InstanceIdentity(origin = origin),
            apiOrigin = origin,
            credential = credential,
        )
}
