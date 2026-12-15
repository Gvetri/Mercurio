package org.mercurio.client.feature.entry.wiring

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.mercurio.client.feature.entry.data.AesGcmGatewayCredentialCipher
import org.mercurio.client.feature.entry.data.EncryptedGatewayCredentialRecord
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.concurrent.withLock

internal class AndroidKeyStoreCredentialSlot(
    private val credentialFile: File,
    private val keyAlias: String,
    private val keyProvider: (alias: String, createIfMissing: Boolean) -> SecretKey = ::resolveKey,
    private val keyDelete: (alias: String, hasCredentialRecord: Boolean) -> Throwable? = ::deleteKeyEntry,
) {
    private val atomicFile = AtomicFile(credentialFile)
    private val credentialFiles: List<File>
        get() =
            listOf(
                credentialFile,
                File("${credentialFile.path}.bak"),
                File("${credentialFile.path}.new"),
            )

    fun load(): String? =
        storageLock.withLock {
            runCatching {
                val record = EncryptedGatewayCredentialRecord.decode(atomicFile.readFully())
                AesGcmGatewayCredentialCipher { keyProvider(keyAlias, false) }.decrypt(record)
            }.getOrNull()
        }

    fun save(credential: String) {
        storageLock.withLock {
            writeRecord(encryptedRecordOf(credential))
        }
    }

    fun clear() {
        storageLock.withLock {
            val files = credentialFiles
            val hasCredentialRecord = files.any(File::exists)
            var deletionFailure: Throwable? = null
            files.forEach { file ->
                if (file.exists() && !file.delete()) {
                    deletionFailure = IllegalStateException("Could not remove the Gateway credential record.")
                }
            }
            val keyFailure = keyDelete(keyAlias, hasCredentialRecord)
            (keyFailure ?: deletionFailure)?.let { throw GatewayConnectionPersistenceException(it) }
        }
    }

    private fun encryptedRecordOf(credential: String): ByteArray =
        runCatching {
            AesGcmGatewayCredentialCipher { keyProvider(keyAlias, true) }.encrypt(credential).encode()
        }.getOrElse { error ->
            throw GatewayConnectionPersistenceException(error)
        }

    private fun writeRecord(encryptedRecord: ByteArray) {
        val stream =
            try {
                atomicFile.startWrite()
            } catch (error: IOException) {
                throw GatewayConnectionPersistenceException(error)
            }
        try {
            stream.write(encryptedRecord)
            stream.flush()
            atomicFile.finishWrite(stream)
        } catch (error: IOException) {
            runCatching { atomicFile.failWrite(stream) }
            throw GatewayConnectionPersistenceException(error)
        }
    }

    private companion object {
        val storageLock = ReentrantLock()
    }
}

private const val ANDROID_KEYSTORE = "AndroidKeyStore"

private const val KEY_SIZE_BITS = 256

private fun resolveKey(
    alias: String,
    createIfMissing: Boolean,
): SecretKey = if (createIfMissing) loadOrCreateKey(alias) else loadKey(alias)

private fun deleteKeyEntry(
    alias: String,
    hasCredentialRecord: Boolean,
): Throwable? =
    try {
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        null
    } catch (error: GeneralSecurityException) {
        error.takeIf { hasCredentialRecord }
    } catch (error: IOException) {
        error.takeIf { hasCredentialRecord }
    }

private fun loadKey(alias: String): SecretKey =
    loadKeyStore().getKey(alias, null) as? SecretKey
        ?: error("Gateway credential key is unavailable.")

private fun loadOrCreateKey(alias: String): SecretKey {
    val keyStore = loadKeyStore()
    val existing = keyStore.getKey(alias, null) as? SecretKey
    if (existing != null) return existing
    return KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec
                    .Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    ).setKeySize(KEY_SIZE_BITS)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
        }.generateKey()
}

private fun loadKeyStore(): KeyStore =
    KeyStore.getInstance(ANDROID_KEYSTORE).apply {
        load(null)
    }
