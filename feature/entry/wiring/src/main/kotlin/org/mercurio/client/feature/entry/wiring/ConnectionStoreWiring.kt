package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.StoredGatewayConnectionRepository

internal fun buildStoredGatewayConnectionRepository(
    context: Context,
    overrides: EntryWiringOverrides,
): StoredGatewayConnectionRepository {
    val legacyDataSource =
        overrides.gatewayConnectionDataSource ?: SharedPreferencesGatewayConnectionDataSource(context)
    val credentialStore = overrides.credentialStore ?: AndroidKeyStoreGatewayCredentialStore(context)
    return StoredGatewayConnectionRepository(
        storage = SharedPreferencesSavedConnectionStorage(context),
        credentialStore = credentialStore,
        legacyRepository = DefaultGatewayConnectionRepository(legacyDataSource, credentialStore),
        normalizeEndpoint = ::normalizeGatewayEndpoint,
    )
}
