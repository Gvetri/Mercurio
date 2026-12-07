package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.application.CheckForNightlyUpdate
import org.mercurio.client.feature.entry.application.DownloadNightlyUpdate
import org.mercurio.client.feature.entry.application.InstallNightlyUpdate
import org.mercurio.client.feature.entry.application.RecoverNightlyUpdate
import org.mercurio.client.feature.entry.data.GitHubNightlyApkDownload
import org.mercurio.client.feature.entry.data.GitHubNightlyUpdateFeed
import org.mercurio.client.feature.entry.domain.InstalledBuildProvider
import org.mercurio.client.feature.entry.domain.NightlyApkDownload
import org.mercurio.client.feature.entry.domain.NightlyInstaller
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

internal fun buildCheckForNightlyUpdate(
    overrides: EntryWiringOverrides,
    installedBuildProvider: InstalledBuildProvider,
): CheckForNightlyUpdate =
    CheckForNightlyUpdate(
        feed = overrides.nightlyUpdateFeed ?: GitHubNightlyUpdateFeed(),
        installedBuildProvider = installedBuildProvider,
        now = Instant::now,
    )

internal fun buildDownloadNightlyUpdate(
    context: Context,
    overrides: EntryWiringOverrides,
): DownloadNightlyUpdate {
    val directory = updateDirectory(context)
    return DownloadNightlyUpdate(
        download = buildNightlyApkDownload(directory, overrides),
        evidence = overrides.nightlyApkEvidence ?: AndroidNightlyApkEvidenceSource(context, directory),
    )
}

internal fun buildInstallNightlyUpdate(
    context: Context,
    overrides: EntryWiringOverrides,
): InstallNightlyUpdate = InstallNightlyUpdate(installer = buildNightlyInstaller(context, overrides))

internal fun buildRecoverNightlyUpdate(
    context: Context,
    overrides: EntryWiringOverrides,
): RecoverNightlyUpdate =
    RecoverNightlyUpdate(
        download = buildNightlyApkDownload(updateDirectory(context), overrides),
        installer = buildNightlyInstaller(context, overrides),
        alreadyRecovered = updateRecoveryGate,
    )

private fun buildNightlyApkDownload(
    directory: File,
    overrides: EntryWiringOverrides,
): NightlyApkDownload = overrides.nightlyApkDownload ?: GitHubNightlyApkDownload(directory)

private fun buildNightlyInstaller(
    context: Context,
    overrides: EntryWiringOverrides,
): NightlyInstaller = overrides.nightlyInstaller ?: AndroidNightlyInstaller(context, updateDirectory(context))

private fun updateDirectory(context: Context): File = File(context.cacheDir, UPDATE_DIRECTORY_NAME)

private val updateRecoveryGate = AtomicBoolean(false)

private const val UPDATE_DIRECTORY_NAME = "nightly-update"
