package org.mercurio.client.feature.entry.wiring

import kotlinx.coroutines.CoroutineScope
import org.mercurio.client.feature.entry.application.ErrorReporter
import org.mercurio.client.feature.entry.data.GatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.AppLockEnrolment
import org.mercurio.client.feature.entry.domain.AppLockSettingsStore
import org.mercurio.client.feature.entry.domain.DashboardSessionStore
import org.mercurio.client.feature.entry.domain.ErrorReportingConsentStore
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.InstalledBuildProvider
import org.mercurio.client.feature.entry.domain.NightlyApkDownload
import org.mercurio.client.feature.entry.domain.NightlyApkEvidenceSource
import org.mercurio.client.feature.entry.domain.NightlyInstaller
import org.mercurio.client.feature.entry.domain.NightlyUpdateFeed
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunStatusNotificationSettingsStore
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.TextSettingsStore

data class EntryWiringOverrides(
    val capabilityDiscovery: ((String, String) -> GatewayCapabilities)? = null,
    val sessionGatewayFactory: ((String, String) -> SessionGatewayPort)? = null,
    val runGatewayFactory: ((String, String) -> RunGatewayPort)? = null,
    val coroutineScope: CoroutineScope? = null,
    val gatewayConnectionDataSource: GatewayConnectionDataSource? = null,
    val credentialStore: GatewayCredentialStore? = null,
    val historyCacheStore: HistoryCacheStore? = null,
    val installedBuildProvider: InstalledBuildProvider? = null,
    val nightlyUpdateFeed: NightlyUpdateFeed? = null,
    val nightlyApkDownload: NightlyApkDownload? = null,
    val nightlyApkEvidence: NightlyApkEvidenceSource? = null,
    val nightlyInstaller: NightlyInstaller? = null,
    val errorReporter: ErrorReporter? = null,
    val sentryBackend: SentryBackend? = null,
    val errorReportingConsentStore: ErrorReportingConsentStore? = null,
    val runStatusNotificationSettingsStore: RunStatusNotificationSettingsStore? = null,
    val imageLoadingSettingsStore: ImageLoadingSettingsStore? = null,
    val appLockSettingsStore: AppLockSettingsStore? = null,
    val appLockEnrolment: AppLockEnrolment? = null,
    val textSettingsStore: TextSettingsStore? = null,
    val dashboardSessionStore: DashboardSessionStore? = null,
    val dashboardBrowserLauncher: ((String) -> Boolean)? = null,
    val sentryDsn: String? = null,
)
