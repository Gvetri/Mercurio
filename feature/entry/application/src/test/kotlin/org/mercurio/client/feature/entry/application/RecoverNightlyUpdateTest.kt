package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.NightlyApk
import org.mercurio.client.feature.entry.domain.NightlyApkDownload
import org.mercurio.client.feature.entry.domain.NightlyArtifact
import org.mercurio.client.feature.entry.domain.NightlyDownloadProgress
import org.mercurio.client.feature.entry.domain.NightlyInstallOutcome
import org.mercurio.client.feature.entry.domain.NightlyInstaller
import org.mercurio.client.feature.entry.domain.NightlyTransfer
import java.util.concurrent.atomic.AtomicBoolean

class RecoverNightlyUpdateTest {
    @Test
    fun a_clean_start_clears_stale_artifacts_and_reports_nothing_to_recover() =
        runTest {
            val download = RecoverDownload()
            val installer = RecoverInstaller()

            val recovery = RecoverNightlyUpdate(download, installer).execute()

            assertEquals(NightlyUpdateRecovery.CLEAN, recovery)
            assertEquals(1, download.clearCalls)
            assertEquals(1, installer.recoverCalls)
        }

    @Test
    fun an_interrupted_install_is_reconciled_and_reported() =
        runTest {
            val download = RecoverDownload()
            val installer = RecoverInstaller(interrupted = true)

            val recovery = RecoverNightlyUpdate(download, installer).execute()

            assertEquals(NightlyUpdateRecovery.INTERRUPTED_INSTALL, recovery)
            assertEquals(1, download.clearCalls)
        }

    @Test
    fun stale_artifacts_are_cleared_even_when_session_recovery_fails() =
        runTest {
            val download = RecoverDownload()
            val installer = RecoverInstaller(failure = IllegalStateException("session store unavailable"))

            val failure =
                runCatching { RecoverNightlyUpdate(download, installer).execute() }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals(1, download.clearCalls)
        }

    @Test
    fun a_later_start_in_the_same_process_does_not_touch_live_state() =
        runTest {
            val gate = AtomicBoolean(false)
            val download = RecoverDownload()
            val installer = RecoverInstaller(interrupted = true)

            val first = RecoverNightlyUpdate(download, installer, gate).execute()
            val second = RecoverNightlyUpdate(download, installer, gate).execute()

            assertEquals(NightlyUpdateRecovery.INTERRUPTED_INSTALL, first)
            assertEquals(NightlyUpdateRecovery.CLEAN, second)
            assertEquals(1, download.clearCalls)
            assertEquals(1, installer.recoverCalls)
        }

    @Test
    fun a_failed_recovery_releases_the_gate_for_the_next_start() =
        runTest {
            val gate = AtomicBoolean(false)
            val download = RecoverDownload()
            val failing = RecoverInstaller(failure = IllegalStateException("session store unavailable"))

            val failure = runCatching { RecoverNightlyUpdate(download, failing, gate).execute() }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)

            val next = RecoverInstaller(interrupted = true)
            val recovery = RecoverNightlyUpdate(download, next, gate).execute()

            assertEquals(NightlyUpdateRecovery.INTERRUPTED_INSTALL, recovery)
            assertEquals(2, download.clearCalls)
            assertEquals(1, next.recoverCalls)
        }
}

private class RecoverDownload : NightlyApkDownload {
    var clearCalls: Int = 0
        private set

    override suspend fun transfer(
        apk: NightlyApk,
        onProgress: (NightlyDownloadProgress) -> Unit,
    ): NightlyTransfer = error("not used")

    override fun discard(artifact: NightlyArtifact) = Unit

    override fun clearStoredArtifacts() {
        clearCalls += 1
    }
}

private class RecoverInstaller(
    private val interrupted: Boolean = false,
    private val failure: Throwable? = null,
) : NightlyInstaller {
    var recoverCalls: Int = 0
        private set

    override fun installAllowed(): Boolean = true

    override suspend fun install(artifact: NightlyArtifact): NightlyInstallOutcome = NightlyInstallOutcome.Installed

    override suspend fun recoverInterruptedInstall(): Boolean {
        recoverCalls += 1
        failure?.let { error -> throw error }
        return interrupted
    }
}
