package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.data.LoopbackDashboardAuthorizationPort
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationPort

internal fun buildDashboardAuthorizationPort(
    context: Context,
    overrides: EntryWiringOverrides,
): DashboardAuthorizationPort =
    LoopbackDashboardAuthorizationPort(
        browserLauncher = overrides.dashboardBrowserLauncher ?: AndroidDashboardBrowserLauncher(context),
    )
