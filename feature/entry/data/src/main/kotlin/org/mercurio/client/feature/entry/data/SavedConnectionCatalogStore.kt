package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal class SavedConnectionCatalogStore(
    private val storage: SavedConnectionStorage,
    private val credentialStore: GatewayCredentialStore,
    private val migration: LegacyConnectionMigration,
) {
    fun read(): SavedConnectionCatalog {
        val decoded = runCatching { storage.read() }.getOrNull()?.let(SavedConnectionCatalogCodec::decode)
        return if (decoded != null && decoded.legacyMigrationComplete) decoded else migrate(decoded)
    }

    fun write(catalog: SavedConnectionCatalog) {
        try {
            storage.write(SavedConnectionCatalogCodec.encode(catalog))
        } catch (expectedError: Exception) {
            throw persistenceFailure(expectedError)
        }
    }

    private fun migrate(decoded: SavedConnectionCatalog?): SavedConnectionCatalog {
        val migrated = migration.migratedConnection()
        migrated?.let(::writeMigrationCredential)
        val base = decoded?.snapshot ?: GatewayConnectionSnapshot.EMPTY
        val snapshot = if (migrated == null) base else merge(base, migrated)
        val catalog = SavedConnectionCatalog(legacyMigrationComplete = true, snapshot = snapshot)
        write(catalog)
        return catalog
    }

    private fun merge(
        base: GatewayConnectionSnapshot,
        migrated: SavedGatewayConnection,
    ): GatewayConnectionSnapshot {
        val metadata = migrated.copy(credential = null)
        val replaced = base.connections.map { connection -> if (connection.id == metadata.id) metadata else connection }
        val connections =
            if (base.connections.any { connection -> connection.id == metadata.id }) {
                replaced
            } else {
                replaced + metadata
            }
        return GatewayConnectionSnapshot(connections = connections, activeConnectionId = metadata.id)
    }

    private fun writeMigrationCredential(connection: SavedGatewayConnection) {
        try {
            val credential = connection.credential
            if (credential == null) {
                credentialStore.clear(connection.id)
            } else {
                credentialStore.save(connection.id, credential)
            }
        } catch (expectedError: Exception) {
            throw persistenceFailure(expectedError)
        }
    }

    private fun persistenceFailure(error: Exception): GatewayConnectionPersistenceException =
        error as? GatewayConnectionPersistenceException ?: GatewayConnectionPersistenceException(error)
}
