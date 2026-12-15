package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.data.DashboardSessionCodec
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardSessionStore
import java.io.File

/**
 * The Keystore-tier dashboard session records: one encrypted AtomicFile under the no-backup
 * directory per instance namespace, holding only ciphertext. The session never shares a file, a
 * key alias, or a store with a Gateway credential.
 */
class AndroidKeyStoreDashboardSessionStore internal constructor(
    context: Context,
    private val slotFor: (credentialFile: File, keyAlias: String) -> AndroidKeyStoreCredentialSlot,
) : DashboardSessionStore {
    constructor(context: Context) : this(
        context,
        { credentialFile, keyAlias -> AndroidKeyStoreCredentialSlot(credentialFile, keyAlias) },
    )

    private val directory = context.applicationContext.noBackupFilesDir

    override fun load(instanceKey: String): DashboardSession? =
        slot(instanceKey).load()?.let(DashboardSessionCodec::decode)

    override fun save(
        instanceKey: String,
        session: DashboardSession,
    ) = slot(instanceKey).save(DashboardSessionCodec.encode(session))

    override fun clear(instanceKey: String) = slot(instanceKey).clear()

    private fun slot(instanceKey: String): AndroidKeyStoreCredentialSlot {
        val namespace = dashboardSessionNamespace(instanceKey)
        return slotFor(
            File(directory, SESSION_FILE_PREFIX + namespace + SESSION_FILE_SUFFIX),
            SESSION_KEY_PREFIX + namespace,
        )
    }

    private companion object {
        const val SESSION_FILE_PREFIX = "dashboard_session_"
        const val SESSION_FILE_SUFFIX = ".enc"
        const val SESSION_KEY_PREFIX = "dashboard_session_key_v1_"
    }
}
