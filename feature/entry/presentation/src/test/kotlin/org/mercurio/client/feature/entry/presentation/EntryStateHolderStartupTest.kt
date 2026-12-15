package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.ErrorReporting
import org.mercurio.client.feature.entry.domain.AppLockEnrolment
import org.mercurio.client.feature.entry.domain.AppLockSettingsStore
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.ErrorReportingConsent
import org.mercurio.client.feature.entry.domain.ErrorReportingConsentStore
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.RunStatusNotificationPermission
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore

private const val STARTUP_ENDPOINT = "https://gateway.example/profile"

private const val STARTUP_CREDENTIAL = "memory-only-token"

private const val STARTUP_CLIENT_VERSION = "1.2.3"

private val STARTUP_PORTS =
    setOf(
        "entryState",
        "errorReporting",
        "consent",
        "notifications",
        "images",
        "appLockSettings",
        "appLockEnrolment",
    )

@OptIn(ExperimentalCoroutinesApi::class)
class EntryStateHolderStartupTest {
    @Test
    fun the_startup_lane_applies_the_connection_and_every_storage_backed_value() =
        runTest {
            val reads = mutableListOf<String>()
            var recoveredConnection: ConnectionId? = null
            var boundConsent: ErrorReportingConsent? = null
            val holder =
                startupHolder(
                    reads = reads,
                    load = {
                        reads += "entryState"
                        EntryState(
                            isGatewayConnectionConfigured = true,
                            configuredEndpoint = STARTUP_ENDPOINT,
                            configuredCredential = STARTUP_CREDENTIAL,
                            clientVersion = STARTUP_CLIENT_VERSION,
                        )
                    },
                    bindErrorReporting = { consent ->
                        reads += "errorReporting"
                        boundConsent = consent
                        ErrorReporting()
                    },
                    updateRunRecoveryConnection = { connectionId -> recoveredConnection = connectionId },
                )
            try {
                assertFalse(
                    "the constructor must apply no storage-backed state",
                    holder.uiState.value.isGatewayConnectionConfigured,
                )

                advanceUntilIdle()

                val restored = holder.uiState.value
                assertTrue(restored.isGatewayConnectionConfigured)
                assertEquals(STARTUP_ENDPOINT, restored.endpoint)
                assertEquals(STARTUP_CREDENTIAL, restored.bearerCredential)
                assertEquals(STARTUP_CLIENT_VERSION, restored.clientVersion)
                assertEquals(ErrorReportingConsent.Granted, restored.errorReportingConsent)
                assertFalse(restored.isErrorReportingConsentRequired)
                assertTrue(restored.runStatusNotifications.enabled)
                assertFalse(restored.autoLoadImages)
                assertTrue(restored.appLock.isEnabled)
                assertTrue(restored.appLock.isLocked)
                assertEquals(connectionScopeFor(STARTUP_ENDPOINT), recoveredConnection)
                assertEquals(ErrorReportingConsent.Granted, boundConsent)
                assertEquals("every startup storage port must be read: $reads", STARTUP_PORTS, reads.toSet())
            } finally {
                holder.close()
                advanceUntilIdle()
            }
        }

    @Test
    fun a_failing_entry_state_load_still_applies_the_storage_backed_values() =
        runTest {
            val reads = mutableListOf<String>()
            val holder =
                startupHolder(
                    reads = reads,
                    load = {
                        reads += "entryState"
                        error("keystore unavailable")
                    },
                    bindErrorReporting = {
                        reads += "errorReporting"
                        ErrorReporting()
                    },
                    updateRunRecoveryConnection = {},
                )
            try {
                advanceUntilIdle()

                val restored = holder.uiState.value
                assertFalse(
                    "a failed connection load must keep the unconfigured entry state",
                    restored.isGatewayConnectionConfigured,
                )
                assertEquals(ErrorReportingConsent.Granted, restored.errorReportingConsent)
                assertTrue(restored.runStatusNotifications.enabled)
                assertFalse(restored.autoLoadImages)
                assertEquals("the restores must still run: $reads", STARTUP_PORTS, reads.toSet())
            } finally {
                holder.close()
                advanceUntilIdle()
            }
        }

    private fun TestScope.startupHolder(
        reads: MutableList<String>,
        load: suspend () -> EntryState,
        bindErrorReporting: (ErrorReportingConsent) -> ErrorReporting,
        updateRunRecoveryConnection: (ConnectionId?) -> Unit,
    ): EntryStateHolder {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val notificationStore =
            object : RunStatusNotificationSettingsStore {
                override fun loadEnabled(): Boolean {
                    reads += "notifications"
                    return true
                }

                override fun saveEnabled(enabled: Boolean) = Unit
            }
        val imageStore =
            object : ImageLoadingSettingsStore {
                override fun loadEnabled(): Boolean {
                    reads += "images"
                    return false
                }

                override fun saveEnabled(enabled: Boolean) = Unit
            }
        val consentStore =
            object : ErrorReportingConsentStore {
                override fun read(): ErrorReportingConsent {
                    reads += "consent"
                    return ErrorReportingConsent.Granted
                }

                override fun write(consent: ErrorReportingConsent) = Unit
            }
        val appLockSettingsStore =
            object : AppLockSettingsStore {
                override fun loadEnabled(): Boolean {
                    reads += "appLockSettings"
                    return true
                }

                override fun saveEnabled(enabled: Boolean) = Unit
            }
        val enrolment =
            object : AppLockEnrolment {
                override fun isEnrolled(): Boolean {
                    reads += "appLockEnrolment"
                    return true
                }
            }
        val postingPermission =
            object : RunStatusNotificationPermission {
                override fun canPost(): Boolean = true

                override fun requiresRuntimePermissionRequest(): Boolean = false
            }
        return EntryStateHolder(
            initialState = EntryState(),
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            dependencies =
                EntryStateHolderDependencies(
                    loadEntryState = load,
                    errorReportingFactory = bindErrorReporting,
                    updateRunRecoveryConnection = updateRunRecoveryConnection,
                    runStatusNotificationSettingsStore = notificationStore,
                    imageLoadingSettingsStore = imageStore,
                    errorReportingConsentStore = consentStore,
                    appLock =
                        AppLockPorts(
                            settingsStore = appLockSettingsStore,
                            enrolment = enrolment,
                            requestUnlock = {},
                        ),
                    runStatusNotificationPermission = postingPermission,
                    stateChangeDispatcher = dispatcher,
                ),
        )
    }
}
