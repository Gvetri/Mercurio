package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.DownloadNightlyUpdate
import org.mercurio.client.feature.entry.application.NightlyDownloadOutcome
import org.mercurio.client.feature.entry.application.NightlyUpdateCheck
import org.mercurio.client.feature.entry.application.NightlyUpdateFailure
import org.mercurio.client.feature.entry.application.NightlyUpdateRecovery
import org.mercurio.client.feature.entry.application.RecoverNightlyUpdate
import org.mercurio.client.feature.entry.domain.InstallSource
import org.mercurio.client.feature.entry.domain.NightlyDownloadProgress
import org.mercurio.client.feature.entry.domain.NightlyInstallOutcome
import org.mercurio.client.feature.entry.domain.NightlyInstallRefusal
import org.mercurio.client.feature.entry.domain.NightlyUpdateOffer

@Suppress("SwallowedException", "TooGenericExceptionCaught")
internal fun EntryStateHolder.checkForUpdates() {
    if (mutableUiState.value.installSource == InstallSource.GOOGLE_PLAY) return
    val check = checkForNightlyUpdate ?: return
    stopDownload()
    val generation = updateCheckGeneration + 1
    updateCheckGeneration = generation
    updateCheckJob?.cancel()
    setUpdateStatus(AppUpdateStatus.Checking)
    updateCheckJob =
        scope.launch {
            val status =
                try {
                    check.execute().toAppUpdateStatus()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    AppUpdateStatus.Failed(NightlyUpdateFailure.SERVICE_UNAVAILABLE)
                }
            ensureActive()
            if (updateCheckGeneration != generation) return@launch
            setUpdateStatus(status) { updateCheckGeneration == generation }
        }
}

@Suppress("SwallowedException", "TooGenericExceptionCaught")
internal fun EntryStateHolder.downloadUpdate() {
    val current = mutableUiState.value
    val offer = (current.appUpdates.status as? AppUpdateStatus.Offered)?.offer
    val download = downloadNightlyUpdate
    if (current.installSource == InstallSource.GOOGLE_PLAY || offer == null || download == null) return
    updateCheckGeneration += 1
    val generation = updateDownloadGeneration + 1
    updateDownloadGeneration = generation
    updateDownloadJob?.cancel()
    discardInstallArtifact()
    updateDownloadOffer = offer
    setUpdateStatus(AppUpdateStatus.Downloading(NightlyDownloadProgress(0L, offer.apk.sizeBytes)))
    updateDownloadJob = scope.launch { runUpdateDownload(offer, download, generation) }
}

@Suppress("SwallowedException", "TooGenericExceptionCaught")
private suspend fun EntryStateHolder.runUpdateDownload(
    offer: NightlyUpdateOffer,
    download: DownloadNightlyUpdate,
    generation: Long,
) {
    val outcome =
        try {
            download.execute(offer) { progress -> reportDownloadProgress(generation, progress) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    currentCoroutineContext().ensureActive()
    if (updateDownloadGeneration != generation) return
    val stillCurrent = { updateDownloadGeneration == generation }
    when (outcome) {
        null -> setUpdateStatus(AppUpdateStatus.Failed(NightlyUpdateFailure.SERVICE_UNAVAILABLE), stillCurrent)
        is NightlyDownloadOutcome.Verified -> {
            updateInstallArtifact = outcome.artifact
            setUpdateStatus(AppUpdateStatus.Verified(outcome.verifiedAt), stillCurrent)
            continueInstall(offer, generation)
        }
        is NightlyDownloadOutcome.Refused ->
            setUpdateStatus(AppUpdateStatus.DownloadRefused(outcome.reason), stillCurrent)
        is NightlyDownloadOutcome.Failed ->
            setUpdateStatus(
                AppUpdateStatus.Failed(outcome.reason),
                stillCurrent,
            )
    }
}

@Suppress("SwallowedException", "TooGenericExceptionCaught")
internal suspend fun EntryStateHolder.continueInstall(
    offer: NightlyUpdateOffer,
    generation: Long,
) {
    val install = installNightlyUpdate
    val artifact = updateInstallArtifact
    if (install == null || artifact == null) return
    currentCoroutineContext().ensureActive()
    val outcome =
        try {
            install.execute(artifact)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
    currentCoroutineContext().ensureActive()
    if (updateDownloadGeneration != generation) return
    val stillCurrent = { updateDownloadGeneration == generation }
    when (outcome) {
        null -> {
            discardInstallArtifact()
            setUpdateStatus(AppUpdateStatus.Failed(NightlyUpdateFailure.SERVICE_UNAVAILABLE), stillCurrent)
        }
        NightlyInstallOutcome.PermissionRequired ->
            setUpdateStatus(AppUpdateStatus.PermissionRequired(offer.versionName, offer.versionCode), stillCurrent)
        NightlyInstallOutcome.Installed -> {
            discardInstallArtifact()
            setUpdateStatus(AppUpdateStatus.Installed(offer.versionName, offer.versionCode), stillCurrent)
        }
        is NightlyInstallOutcome.Refused -> {
            discardInstallArtifact()
            setUpdateStatus(AppUpdateStatus.InstallRefused(outcome.reason), stillCurrent)
        }
    }
}

internal fun EntryStateHolder.reportDownloadProgress(
    generation: Long,
    progress: NightlyDownloadProgress,
) {
    if (updateDownloadGeneration != generation) return
    setUpdateStatus(AppUpdateStatus.Downloading(progress)) { updateDownloadGeneration == generation }
}

internal fun EntryStateHolder.cancelUpdateDownload() {
    val offer = updateDownloadOffer ?: return
    stopDownload()
    setUpdateStatus(AppUpdateStatus.Offered(offer))
}

@Suppress("SwallowedException", "TooGenericExceptionCaught")
internal suspend fun EntryStateHolder.runNightlyUpdateRecovery(recover: RecoverNightlyUpdate) {
    val recovery =
        try {
            recover.execute()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            NightlyUpdateRecovery.CLEAN
        }
    if (recovery == NightlyUpdateRecovery.INTERRUPTED_INSTALL) {
        setUpdateStatus(AppUpdateStatus.InstallRefused(NightlyInstallRefusal.CANCELLED))
    }
}

internal fun EntryStateHolder.setUpdateStatus(
    status: AppUpdateStatus,
    ifCurrent: () -> Boolean = { true },
) {
    submitStateChange {
        if (ifCurrent()) {
            mutableUiState.value =
                mutableUiState.value.copy(appUpdates = mutableUiState.value.appUpdates.copy(status = status))
        }
    }
}

private fun EntryStateHolder.stopDownload() {
    updateDownloadGeneration += 1
    updateDownloadJob?.cancel()
    updateDownloadJob = null
    updateDownloadOffer = null
    discardInstallArtifact()
}

private fun EntryStateHolder.discardInstallArtifact() {
    updateInstallArtifact?.let { artifact -> downloadNightlyUpdate?.discard(artifact) }
    updateInstallArtifact = null
}

private fun NightlyUpdateCheck.toAppUpdateStatus(): AppUpdateStatus =
    when (this) {
        is NightlyUpdateCheck.UpToDate -> AppUpdateStatus.UpToDate(checkedAt)
        is NightlyUpdateCheck.Offered -> AppUpdateStatus.Offered(offer)
        is NightlyUpdateCheck.Refused -> AppUpdateStatus.Refused(releaseTag, reason)
        is NightlyUpdateCheck.Failed -> AppUpdateStatus.Failed(reason)
    }
