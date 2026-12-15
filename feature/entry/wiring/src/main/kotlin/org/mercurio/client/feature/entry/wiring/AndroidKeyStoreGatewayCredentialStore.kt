package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import java.io.File

/**
 * The Keystore-tier Gateway credential records: one AtomicFile under the no-backup directory per
 * credential slot, holding only ciphertext, protected by an AES-256 key that never leaves the
 * AndroidKeyStore.
 *
 * The single-slot members serve the legacy connection under its fixed file and key alias. The
 * connection-scoped members derive one file and one key alias per saved connection id, so every
 * saved connection keeps its own encrypted credential.
 */
class AndroidKeyStoreGatewayCredentialStore(
    context: Context,
) : GatewayCredentialStore {
    private val directory = context.applicationContext.noBackupFilesDir

    override fun load(): String? = legacySlot().load()

    override fun save(credential: String) = legacySlot().save(credential)

    override fun clear() = legacySlot().clear()

    override fun load(connectionId: ConnectionId): String? = connectionSlot(connectionId).load()

    override fun save(
        connectionId: ConnectionId,
        credential: String,
    ) = connectionSlot(connectionId).save(credential)

    override fun clear(connectionId: ConnectionId) = connectionSlot(connectionId).clear()

    private fun legacySlot(): AndroidKeyStoreCredentialSlot =
        AndroidKeyStoreCredentialSlot(
            credentialFile = File(directory, CREDENTIAL_FILE_NAME),
            keyAlias = KEY_ALIAS,
        )

    private fun connectionSlot(connectionId: ConnectionId): AndroidKeyStoreCredentialSlot {
        val namespace = connectionCredentialNamespace(connectionId)
        return AndroidKeyStoreCredentialSlot(
            credentialFile =
                File(
                    directory,
                    CONNECTION_CREDENTIAL_FILE_PREFIX + namespace + CONNECTION_CREDENTIAL_FILE_SUFFIX,
                ),
            keyAlias = CONNECTION_CREDENTIAL_KEY_PREFIX + namespace,
        )
    }

    companion object {
        const val CREDENTIAL_FILE_NAME = "gateway_credential.enc"
        const val KEY_ALIAS = "gateway_credential_key_v1"

        private const val CONNECTION_CREDENTIAL_FILE_PREFIX = "gateway_credential_"
        private const val CONNECTION_CREDENTIAL_FILE_SUFFIX = ".enc"
        private const val CONNECTION_CREDENTIAL_KEY_PREFIX = "gateway_credential_key_v1_"
    }
}
