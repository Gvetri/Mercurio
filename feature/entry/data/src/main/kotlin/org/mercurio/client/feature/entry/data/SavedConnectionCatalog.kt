package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot

data class SavedConnectionCatalog(
    val legacyMigrationComplete: Boolean,
    val snapshot: GatewayConnectionSnapshot,
)
