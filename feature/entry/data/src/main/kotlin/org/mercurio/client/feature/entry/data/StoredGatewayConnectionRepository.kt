package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnection
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class StoredGatewayConnectionRepository(
    storage: SavedConnectionStorage,
    credentialStore: GatewayCredentialStore,
    private val legacyRepository: DefaultGatewayConnectionRepository,
    private val normalizeEndpoint: (String) -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) : GatewayConnectionRepository,
    SavedGatewayConnectionRepository {
    private val catalogStore =
        SavedConnectionCatalogStore(
            storage = storage,
            credentialStore = credentialStore,
            migration = LegacyConnectionMigration(legacyRepository, normalizeEndpoint),
        )
    private val credentials = ConnectionCredentialSlots(credentialStore)

    override fun load(): GatewayConnection? =
        snapshot().activeConnection?.let { active ->
            GatewayConnection(endpoint = active.apiOrigin, bearerCredential = active.credential)
        }

    override fun save(connection: GatewayConnection) {
        val apiOrigin = normalizeEndpoint(connection.endpoint)
        val saved =
            SavedGatewayConnection(
                id = ConnectionId.forConnection(apiOrigin, SavedGatewayConnection.DEFAULT_PROFILE_NAME),
                machineLabel = SavedGatewayConnection.machineLabelFor(apiOrigin),
                instance = InstanceIdentity(origin = apiOrigin),
                apiOrigin = apiOrigin,
                credential = connection.bearerCredential,
                lastVerifiedAtMillis = clock(),
            )
        upsert(saved, makeActive = true)
    }

    override fun clear() {
        var failure: Exception? = null
        val activeId =
            try {
                catalogStore.read().snapshot.activeConnectionId
            } catch (expectedError: Exception) {
                failure = expectedError
                null
            }
        val removalFailure =
            activeId?.let { id ->
                try {
                    remove(id)
                    null
                } catch (expectedError: Exception) {
                    expectedError
                }
            }
        val legacyFailure =
            try {
                legacyRepository.clear()
                null
            } catch (expectedError: Exception) {
                expectedError
            }
        val firstFailure = failure ?: removalFailure ?: legacyFailure
        if (firstFailure != null) throw firstFailure
    }

    override fun snapshot(): GatewayConnectionSnapshot = hydrate(catalogStore.read())

    override fun save(connection: SavedGatewayConnection) {
        upsert(connection, makeActive = false)
    }

    override fun switchActive(connectionId: ConnectionId) {
        val catalog = catalogStore.read()
        val snapshot = catalog.snapshot
        require(snapshot.connections.any { connection -> connection.id == connectionId }) {
            "Unknown saved connection."
        }
        catalogStore.write(catalog.copy(snapshot = snapshot.copy(activeConnectionId = connectionId)))
    }

    override fun remove(connectionId: ConnectionId) {
        val catalog = catalogStore.read()
        val snapshot = catalog.snapshot
        if (snapshot.connections.none { connection -> connection.id == connectionId }) return
        val remaining = snapshot.connections.filterNot { connection -> connection.id == connectionId }
        val nextActive =
            if (snapshot.activeConnectionId == connectionId) {
                remaining.firstOrNull()?.id
            } else {
                snapshot.activeConnectionId
            }
        val previousCredential = credentials.load(connectionId)
        try {
            credentials.clear(connectionId)
            catalogStore.write(
                catalog.copy(
                    snapshot =
                        GatewayConnectionSnapshot(
                            connections = remaining,
                            activeConnectionId = nextActive,
                        ),
                ),
            )
        } catch (expectedError: Exception) {
            credentials.restore(connectionId, previousCredential)
            throw expectedError
        }
    }

    private fun upsert(
        connection: SavedGatewayConnection,
        makeActive: Boolean,
    ) {
        val catalog = catalogStore.read()
        val existing = catalog.snapshot
        val metadata = connection.copy(credential = null)
        val previousCredential = credentials.load(metadata.id)
        try {
            credentials.save(metadata.id, connection.credential)
            val replaced = existing.connections.map { saved -> if (saved.id == metadata.id) metadata else saved }
            val connections =
                if (existing.connections.any { saved -> saved.id == metadata.id }) {
                    replaced
                } else {
                    replaced + metadata
                }
            val activeId =
                if (makeActive) {
                    metadata.id
                } else {
                    existing.activeConnectionId ?: metadata.id
                }
            catalogStore.write(
                catalog.copy(
                    snapshot =
                        GatewayConnectionSnapshot(
                            connections = connections,
                            activeConnectionId = activeId,
                        ),
                ),
            )
        } catch (expectedError: Exception) {
            credentials.restore(metadata.id, previousCredential)
            throw expectedError
        }
    }

    private fun hydrate(catalog: SavedConnectionCatalog): GatewayConnectionSnapshot =
        GatewayConnectionSnapshot(
            connections =
                catalog.snapshot.connections.map { connection ->
                    connection.copy(credential = credentials.load(connection.id))
                },
            activeConnectionId = catalog.snapshot.activeConnectionId,
        )
}
