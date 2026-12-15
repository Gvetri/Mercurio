package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

internal const val INITIAL_VERIFIED_AT_MILLIS = 1_000L
internal const val REVERIFIED_AT_MILLIS = 9_000L

internal fun manifestCapabilities(): GatewayCapabilities =
    GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)

internal fun savedConnection(
    apiOrigin: String = "https://gateway.example",
    profileName: String = "default",
    credential: String? = "existing-token",
    lastVerifiedAtMillis: Long? = INITIAL_VERIFIED_AT_MILLIS,
): SavedGatewayConnection =
    SavedGatewayConnection(
        id = ConnectionId.forConnection(apiOrigin, profileName),
        machineLabel = SavedGatewayConnection.machineLabelFor(apiOrigin),
        instance = InstanceIdentity(origin = apiOrigin),
        apiOrigin = apiOrigin,
        profileName = profileName,
        credential = credential,
        lastVerifiedAtMillis = lastVerifiedAtMillis,
    )

internal class FakeSavedConnectionRepository(
    initial: SavedGatewayConnection? = null,
) : SavedGatewayConnectionRepository {
    var current = GatewayConnectionSnapshot(initial?.let(::listOf).orEmpty(), initial?.id)
    var saveFailure: RuntimeException? = null
    var activeReadFailure: RuntimeException? = null
    val saved = mutableListOf<SavedGatewayConnection>()
    var activeReads = 0
        private set

    override fun snapshot(): GatewayConnectionSnapshot = current

    override fun activeConnection(): SavedGatewayConnection? {
        activeReads += 1
        activeReadFailure?.let { failure -> throw failure }
        return current.activeConnection
    }

    override fun save(connection: SavedGatewayConnection) {
        saveFailure?.let { failure -> throw failure }
        saved += connection
        current = GatewayConnectionSnapshot(listOf(connection), connection.id)
    }

    override fun switchActive(connectionId: ConnectionId) = Unit

    override fun remove(connectionId: ConnectionId) = Unit
}
