package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SessionDraftStore

/**
 * Attaches the pre-connection-id endpoint-scoped records of one Gateway endpoint to its migrated
 * connection. Only the deterministic default connection of the endpoint inherits the legacy
 * records; a named profile on the same host never sees them. Every store migration is idempotent,
 * so running this again changes nothing.
 */
class MigrateLegacyScopedData(
    private val sessionDraftStore: SessionDraftStore,
    private val historyCacheStore: HistoryCacheStore,
    private val modelSelectionStore: ModelSelectionStore,
    private val runRecoveryRegistry: RunRecoveryRegistry,
    private val runSubmissionUncertaintyStore: RunSubmissionUncertaintyStore,
) {
    suspend fun execute(connection: SavedGatewayConnection) {
        if (!connection.inheritsLegacyEndpointScope()) return
        val endpoint = connection.apiOrigin
        val connectionId = connection.id
        sessionDraftStore.migrateLegacyEndpoint(endpoint, connectionId)
        modelSelectionStore.migrateLegacyEndpoint(endpoint, connectionId)
        runSubmissionUncertaintyStore.migrateLegacyEndpoint(endpoint, connectionId)
        runRecoveryRegistry.migrateLegacyEndpoint(endpoint, connectionId)
        historyCacheStore.migrateLegacyEndpoint(endpoint, connectionId)
    }
}

private fun SavedGatewayConnection.inheritsLegacyEndpointScope(): Boolean =
    profileName == SavedGatewayConnection.DEFAULT_PROFILE_NAME &&
        id == ConnectionId.forConnection(apiOrigin, SavedGatewayConnection.DEFAULT_PROFILE_NAME)
