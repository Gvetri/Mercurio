package org.mercurio.client.feature.entry.wiring

import android.app.Application
import android.content.pm.PackageInstaller
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNightlyInstallerRecoveryTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun a_session_left_by_a_killed_install_is_abandoned() =
        runTest {
            val installer = context.packageManager.packageInstaller
            val sessionId = installer.createSession(sessionParams())

            val recovered = AndroidNightlyInstaller(context, updateDirectory()).recoverInterruptedInstall()

            assertTrue(recovered)
            assertTrue(installer.mySessions.none { session -> session.sessionId == sessionId })
        }

    @Test
    fun a_clean_start_reports_no_interrupted_install() =
        runTest {
            val recovered = AndroidNightlyInstaller(context, updateDirectory()).recoverInterruptedInstall()

            assertFalse(recovered)
        }

    private fun sessionParams(): PackageInstaller.SessionParams =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)

    private fun updateDirectory(): File = File(context.cacheDir, "nightly-update")
}
