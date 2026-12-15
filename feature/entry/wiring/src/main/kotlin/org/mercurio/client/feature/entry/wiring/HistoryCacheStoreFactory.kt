package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.data.AesGcmHistoryCacheCipher
import org.mercurio.client.feature.entry.data.BoundedHistoryCacheStore
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace

/**
 * Assembles the device-local history cache: Keystore-tier blob storage, the AES-256-GCM
 * cache cipher over that key, and the canonical per-connection namespace.
 *
 * Registered by `EntryWiring.createEntryStateHolder`; population and replace-on-refresh
 * wiring live in the Session state holder, and the lifecycle purge is bound by the
 * Settings clear control and the connection-removal flow.
 */
fun buildHistoryCacheStore(context: Context): HistoryCacheStore {
    val storage = AndroidKeyStoreHistoryCacheStorage(context)
    return BoundedHistoryCacheStore(
        storage = storage,
        cipher = AesGcmHistoryCacheCipher(storage::loadOrCreateKey),
        connectionNamespace = ::connectionStorageNamespace,
        legacyEndpointNamespace = ::legacyEndpointScopeNamespace,
    )
}
