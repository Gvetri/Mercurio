package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Provides the export seam to the lightbox: [save] writes one image to the device media store and
 * [share] hands out a read-only content URI, so the renderer reaches no storage API itself.
 * [openSettings] is the host's own app-settings screen, offered when a save permission is denied.
 */
@Composable
fun MessageImageExportProvider(
    save: suspend (MessageImageExport) -> MessageImageSaveResult,
    share: suspend (MessageImageExport) -> MessageImageShareResult,
    openSettings: () -> Unit,
    content: @Composable () -> Unit,
) {
    val exporter = remember(save, share, openSettings) { MessageImageExporter(save, share, openSettings) }
    CompositionLocalProvider(LocalMessageImageExporter provides exporter, content = content)
}

internal class MessageImageExporter(
    val save: suspend (MessageImageExport) -> MessageImageSaveResult,
    val share: suspend (MessageImageExport) -> MessageImageShareResult,
    val openSettings: () -> Unit,
)

internal val LocalMessageImageExporter = staticCompositionLocalOf<MessageImageExporter?> { null }

/**
 * One image the lightbox shows. [state] is the card's own state, so the viewer inherits loading,
 * failed and loaded without starting a second fetch, and [retry] re-issues that card's load.
 */
internal class OpenMessageImage(
    val destination: String,
    val alt: String,
    val state: State<MessageImageState>,
    val retry: () -> Unit,
)

internal val LocalOpenMessageImage = staticCompositionLocalOf<((OpenMessageImage) -> Unit)?> { null }

/**
 * The full-screen viewer: the source image's own state, the fitted image with pinch-zoom and a pan
 * bounded inside its drawn size, a visible close control, the actions menu behind the top bar's
 * overflow control, the transient zoom readout, and the save banner. Back and the close control
 * return to the conversation at the same position.
 */
@Composable
internal fun ChatImageLightbox(
    request: OpenMessageImage,
    onClose: () -> Unit,
) {
    val state by request.state
    val ui = remember(request) { LightboxUiState() }
    val loaded = state as? MessageImageState.Loaded
    val actions =
        rememberLightboxActions(
            exporter = LocalMessageImageExporter.current,
            export = loaded?.toExport(request.destination),
            onSaveState = { ui.saveState.value = it },
            onShareFailed = { ui.shareFailed.value = it },
        )
    val zoomed by remember { derivedStateOf { ui.zoom.value.scale > MIN_ZOOM } }

    ShellBackHandler(onBack = onClose)
    LaunchedEffect(ui.pillNonce.intValue) {
        if (ui.pillNonce.intValue > 0 && zoomed) {
            ui.pillVisible.value = true
            delay(PILL_FADE_MILLIS)
            ui.pillVisible.value = false
        }
    }
    LightboxSurface(request = request, state = state, actions = actions, ui = ui, onClose = onClose)
}

@Composable
private fun LightboxSurface(
    request: OpenMessageImage,
    state: MessageImageState,
    actions: LightboxActions,
    ui: LightboxUiState,
    onClose: () -> Unit,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    val loaded = state as? MessageImageState.Loaded
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (loaded == null) {
            LightboxStage(state = state, alt = request.alt, onRetry = request.retry)
        } else {
            LightboxImage(
                image = loaded,
                alt = request.alt,
                destination = request.destination,
                zoom = ui.zoom.value,
                onZoom = { update ->
                    ui.zoom.value = update
                    ui.pillNonce.intValue++
                },
            )
        }
        LightboxTopBar(
            onClose = onClose,
            onSave = actions.save.takeIf { loaded != null },
            onShare = actions.share.takeIf { loaded != null },
        )
        if (ui.pillVisible.value && ui.zoom.value.scale > MIN_ZOOM) {
            LightboxPill(
                text = ui.zoom.value.factorText,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = PILL_BOTTOM_INSET),
            )
        }
        LightboxBanner(
            saveState = ui.saveState.value,
            shareFailed = ui.shareFailed.value,
            onOpenSettings = actions.openSettings,
            onRetrySave = actions.save,
            modifier = Modifier.align(Alignment.BottomCenter).padding(spacing.m),
        )
    }
}

private class LightboxUiState {
    val zoom = mutableStateOf(ImageZoom())
    val pillNonce = mutableIntStateOf(0)
    val pillVisible = mutableStateOf(false)
    val saveState = mutableStateOf<ImageSaveState>(ImageSaveState.Idle)
    val shareFailed = mutableStateOf(false)
}

@Composable
private fun LightboxStage(
    state: MessageImageState,
    alt: String,
    onRetry: () -> Unit,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    Column(
        modifier = Modifier.fillMaxSize().padding(spacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state is MessageImageState.Failed) {
            Text(
                text = stringResource(state.failure.messageRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onRetry) {
                Text(text = stringResource(R.string.chat_try_again_label))
            }
        } else {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.chat_image_loading),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (alt.isNotBlank()) {
            Text(
                text = alt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = spacing.s),
            )
        }
    }
}

@Composable
private fun LightboxImage(
    image: MessageImageState.Loaded,
    alt: String,
    destination: String,
    zoom: ImageZoom,
    onZoom: (ImageZoom) -> Unit,
) {
    val currentZoom by rememberUpdatedState(zoom)
    Image(
        bitmap = image.image,
        contentDescription = alt.ifBlank { null },
        contentScale = ContentScale.Fit,
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(destination) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val viewport = Size(size.width.toFloat(), size.height.toFloat())
                        val imageSize = IntSize(image.image.width, image.image.height)
                        onZoom(
                            currentZoom.zoomedBy(gestureZoom, viewport, imageSize).pannedBy(pan, viewport, imageSize),
                        )
                    }
                }
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
    )
}

private fun MessageImageState.Loaded.toExport(destination: String): MessageImageExport =
    MessageImageExport(bytes, mediaType, imageExportFileName(destination, mediaType))

private class LightboxActions(
    val save: () -> Unit,
    val share: () -> Unit,
    val openSettings: () -> Unit,
)

@Composable
private fun rememberLightboxActions(
    exporter: MessageImageExporter?,
    export: MessageImageExport?,
    onSaveState: (ImageSaveState) -> Unit,
    onShareFailed: (Boolean) -> Unit,
): LightboxActions {
    val scope = rememberCoroutineScope()
    return LightboxActions(
        save = {
            if (exporter != null && export != null) {
                onSaveState(ImageSaveState.Saving)
                onShareFailed(false)
                scope.launch { onSaveState(exporter.save(export).toSaveState()) }
            }
        },
        share = {
            if (exporter != null && export != null) {
                onShareFailed(false)
                scope.launch { onShareFailed(exporter.share(export) is MessageImageShareResult.Failed) }
            }
        },
        openSettings = { exporter?.openSettings?.invoke() },
    )
}

@Composable
private fun LightboxTopBar(
    onClose: () -> Unit,
    onSave: (() -> Unit)?,
    onShare: (() -> Unit)?,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        LightboxControl(
            icon = Icons.Filled.Close,
            description = stringResource(R.string.chat_image_close),
            onClick = onClose,
        )
        if (onSave != null && onShare != null) {
            Box {
                LightboxControl(
                    icon = Icons.Filled.MoreVert,
                    description = stringResource(R.string.chat_image_actions),
                    onClick = { menuOpen = true },
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_image_save_action)) },
                        onClick = {
                            menuOpen = false
                            onSave()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_image_share_action)) },
                        onClick = {
                            menuOpen = false
                            onShare()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LightboxControl(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier =
            Modifier
                .size(CONTROL_SIZE)
                .clip(RoundedCornerShape(CONTROL_CORNER))
                .background(LocalHermesDesignTokens.current.componentColors.inset),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun LightboxPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier =
            modifier
                .clip(RoundedCornerShape(PILL_CORNER))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = spacing.s, vertical = spacing.xs),
    )
}

private val CONTROL_SIZE = 48.dp

private val CONTROL_CORNER = 20.dp

private val PILL_CORNER = 12.dp

private val PILL_BOTTOM_INSET = 12.dp

private const val PILL_FADE_MILLIS = 1_500L
