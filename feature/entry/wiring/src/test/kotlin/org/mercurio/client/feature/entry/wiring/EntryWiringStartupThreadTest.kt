package org.mercurio.client.feature.entry.wiring

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.GatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.AppLockEnrolment
import org.mercurio.client.feature.entry.domain.AppLockSettingsStore
import org.mercurio.client.feature.entry.domain.ErrorReportingConsent
import org.mercurio.client.feature.entry.domain.ErrorReportingConsentStore
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore
import org.mercurio.client.feature.entry.presentation.EntryStateHolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

private const val STARTUP_AWAIT_TIMEOUT_MILLIS = 30_000L

private const val RECORDED_ENDPOINT = "https://gateway.example/profile"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryWiringStartupThreadTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun every_startup_storage_read_runs_off_the_calling_thread() {
        val reads = StartupReadRecorder()
        val callingThread = Thread.currentThread()
        val holder = EntryWiring.createEntryStateHolder(context = context, overrides = reads.overrides())
        try {
            awaitRestoredConsent(holder)

            assertEquals(
                "no startup storage read may run on the caller's thread: ${reads.describe()}",
                emptyList<String>(),
                reads.portsReadOn(callingThread),
            )
            assertEquals(
                "every startup storage port must be read: ${reads.describe()}",
                StartupReadRecorder.PORT_NAMES,
                reads.portNames.toSet(),
            )
        } finally {
            holder.close()
        }
    }

    private fun awaitRestoredConsent(holder: EntryStateHolder) {
        runBlocking {
            withTimeout(STARTUP_AWAIT_TIMEOUT_MILLIS) {
                holder.uiState.first { state -> state.errorReportingConsent == ErrorReportingConsent.Granted }
            }
        }
    }
}

private class StartupReadRecorder {
    private val entries = CopyOnWriteArrayList<StartupRead>()

    val portNames: List<String>
        get() = entries.map { entry -> entry.port }

    fun portsReadOn(thread: Thread): List<String> =
        entries.filter { entry -> entry.thread === thread }.map { entry -> entry.port }

    fun describe(): String =
        entries.joinToString(prefix = "[", postfix = "]") { entry -> "${entry.port}@${entry.thread.name}" }

    fun overrides(): EntryWiringOverrides =
        EntryWiringOverrides(
            gatewayConnectionDataSource = RecordedDataSource(this),
            credentialStore = RecordedCredentialStore(this),
            errorReportingConsentStore = RecordedConsentStore(this),
            runStatusNotificationSettingsStore = RecordedNotificationSettingsStore(this),
            imageLoadingSettingsStore = RecordedImageLoadingSettingsStore(this),
            appLockSettingsStore = RecordedAppLockSettingsStore(this),
            appLockEnrolment = RecordedAppLockEnrolment(this),
            sentryDsn = "",
        )

    private fun record(port: String) {
        entries += StartupRead(port = port, thread = Thread.currentThread())
    }

    private class RecordedDataSource(
        private val recorder: StartupReadRecorder,
    ) : GatewayConnectionDataSource {
        override fun loadEndpoint(): String? {
            recorder.record("endpoint")
            return RECORDED_ENDPOINT
        }

        override fun saveEndpoint(endpoint: String) = Unit

        override fun clearEndpoint() = Unit
    }

    private class RecordedCredentialStore(
        private val recorder: StartupReadRecorder,
    ) : GatewayCredentialStore {
        override fun load(): String? {
            recorder.record("credential")
            return "recorded-credential"
        }

        override fun save(credential: String) = Unit

        override fun clear() = Unit
    }

    private class RecordedConsentStore(
        private val recorder: StartupReadRecorder,
    ) : ErrorReportingConsentStore {
        override fun read(): ErrorReportingConsent {
            recorder.record("consent")
            return ErrorReportingConsent.Granted
        }

        override fun write(consent: ErrorReportingConsent) = Unit
    }

    private class RecordedNotificationSettingsStore(
        private val recorder: StartupReadRecorder,
    ) : RunStatusNotificationSettingsStore {
        override fun loadEnabled(): Boolean {
            recorder.record("notifications")
            return false
        }

        override fun saveEnabled(enabled: Boolean) = Unit
    }

    private class RecordedImageLoadingSettingsStore(
        private val recorder: StartupReadRecorder,
    ) : ImageLoadingSettingsStore {
        override fun loadEnabled(): Boolean {
            recorder.record("images")
            return false
        }

        override fun saveEnabled(enabled: Boolean) = Unit
    }

    private class RecordedAppLockSettingsStore(
        private val recorder: StartupReadRecorder,
    ) : AppLockSettingsStore {
        override fun loadEnabled(): Boolean {
            recorder.record("appLockSettings")
            return false
        }

        override fun saveEnabled(enabled: Boolean) = Unit
    }

    private class RecordedAppLockEnrolment(
        private val recorder: StartupReadRecorder,
    ) : AppLockEnrolment {
        override fun isEnrolled(): Boolean {
            recorder.record("appLockEnrolment")
            return false
        }
    }

    companion object {
        val PORT_NAMES: Set<String> =
            setOf(
                "endpoint",
                "credential",
                "consent",
                "notifications",
                "images",
                "appLockSettings",
                "appLockEnrolment",
            )
    }
}

private class StartupRead(
    val port: String,
    val thread: Thread,
)
