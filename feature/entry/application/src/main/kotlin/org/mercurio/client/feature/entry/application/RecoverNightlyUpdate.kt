package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.NightlyApkDownload
import org.mercurio.client.feature.entry.domain.NightlyInstaller
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cleans the update surface once per process: abandons an install session that a killed process
 * left behind, removes every stored artifact, and reports whether an install was interrupted. A
 * later start in the same process returns [NightlyUpdateRecovery.CLEAN] without touching live state.
 */
class RecoverNightlyUpdate(
    private val download: NightlyApkDownload,
    private val installer: NightlyInstaller,
    private val alreadyRecovered: AtomicBoolean = AtomicBoolean(false),
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun execute(): NightlyUpdateRecovery {
        if (!alreadyRecovered.compareAndSet(false, true)) return NightlyUpdateRecovery.CLEAN
        return try {
            if (installer.recoverInterruptedInstall()) {
                NightlyUpdateRecovery.INTERRUPTED_INSTALL
            } else {
                NightlyUpdateRecovery.CLEAN
            }
        } catch (error: Exception) {
            alreadyRecovered.set(false)
            throw error
        } finally {
            download.clearStoredArtifacts()
        }
    }
}

/** What one start-up recovery found. */
enum class NightlyUpdateRecovery {
    /** No unfinished install session and no stored artifact needs attention. */
    CLEAN,

    /** An install session from a previous process existed and was abandoned. */
    INTERRUPTED_INSTALL,
}
