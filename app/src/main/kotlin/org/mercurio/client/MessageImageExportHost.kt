package org.mercurio.client

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.MessageImageFetch
import org.mercurio.client.feature.entry.presentation.EntryScreen
import org.mercurio.client.feature.entry.presentation.EntryUiEvent
import org.mercurio.client.feature.entry.presentation.EntryUiState
import org.mercurio.client.feature.entry.presentation.HermesTheme
import org.mercurio.client.feature.entry.presentation.LinkPreviewProvider
import org.mercurio.client.feature.entry.presentation.MessageImageExport
import org.mercurio.client.feature.entry.presentation.MessageImageExportProvider
import org.mercurio.client.feature.entry.presentation.MessageImageProvider
import org.mercurio.client.feature.entry.presentation.MessageImageSaveResult
import org.mercurio.client.feature.entry.presentation.MessageImageShareResult
import org.mercurio.client.feature.entry.wiring.AndroidMessageImageExport

/**
 * Owns the Message image export seam for the activity: the media-store save, the file-provider
 * share, and the storage permission the platform needs below API 29. A save without that grant
 * asks the activity to request it and reports the denial, so the viewer can state the reason
 * instead of failing silently.
 */
internal class MessageImageExportHost(
    private val context: Context,
    private val export: AndroidMessageImageExport,
    private val requestStoragePermission: () -> Unit,
) {
    suspend fun save(image: MessageImageExport): MessageImageSaveResult {
        if (!export.canSave()) {
            requestStoragePermission()
            return MessageImageSaveResult.PermissionDenied
        }
        return export.save(image)
    }

    suspend fun share(image: MessageImageExport): MessageImageShareResult = export.share(image)

    fun openSettings() {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Launches the platform's storage permission dialog when the host asks for that grant. */
@Composable
internal fun StoragePermissionRequests(requests: Flow<Unit>) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(launcher) {
        requests.collect { launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}

/** The two Gateway-backed sources the entry tree reads, kept together so the tree takes one parameter. */
internal class EntrySources(
    val loadImage: suspend (String) -> MessageImageFetch,
    val loadPreview: suspend (String) -> LinkPreviewFetch,
)

/** The app's screen tree: the image loader, the preview loader, the export seam, then the screen. */
@Composable
internal fun EntryRoot(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    sources: EntrySources,
    autoLoadImages: Boolean,
    exportHost: MessageImageExportHost,
) {
    HermesTheme(textSettings = state.textSettings) {
        MessageImageProvider(loadImage = sources.loadImage, autoLoad = autoLoadImages) {
            LinkPreviewProvider(loadPreview = sources.loadPreview) {
                MessageImageExportProvider(
                    save = exportHost::save,
                    share = exportHost::share,
                    openSettings = exportHost::openSettings,
                ) {
                    EntryScreen(state = state, onEvent = onEvent)
                }
            }
        }
    }
}
