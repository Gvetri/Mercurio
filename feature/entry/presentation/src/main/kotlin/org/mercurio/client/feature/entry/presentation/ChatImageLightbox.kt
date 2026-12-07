package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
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

/** One image the lightbox shows: the card's loaded state, carried whole so nothing refetches. */
internal class OpenMessageImage(
    val destination: String,
    val alt: String,
    val image: ImageBitmap,
    val bytes: ByteArray,
    val mediaType: String,
)

internal val LocalOpenMessageImage = staticCompositionLocalOf<((OpenMessageImage) -> Unit)?> { null }

/**
 * The full-screen viewer: the image fitted to the viewport, pinch-zoom and pan bounded inside its
 * own drawn size, a visible close control, the actions menu behind the top bar's overflow control,
 * the transient zoom readout, and the save banner. Back and the close control return to the
 * conversation at the same position.
 */
@Composable
internal fun ChatImageLightbox(
    request: OpenMessageImage,
    onClose: () -> Unit,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    var zoom by remember(request) { mutableStateOf(ImageZoom()) }
    var pillNonce by remember(request) { mutableIntStateOf(0) }
    var pillVisible by remember(request) { mutableStateOf(false) }
    var saveState by remember(request) { mutableStateOf<ImageSaveState>(ImageSaveState.Idle) }
    var shareFailed by remember(request) { mutableStateOf(false) }
    val actions =
        rememberLightboxActions(
            exporter = LocalMessageImageExporter.current,
            export = request.toExport(),
            onSaveState = { saveState = it },
            onShareFailed = { shareFailed = it },
        )
    val zoomed = zoom.scale > MIN_ZOOM

    ShellBackHandler(onBack = onClose)
    LaunchedEffect(pillNonce) {
        if (pillNonce > 0 && zoomed) {
            pillVisible = true
            delay(PILL_FADE_MILLIS)
            pillVisible = false
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LightboxImage(
            request = request,
            onZoom = { update ->
                zoom = update
                pillNonce++
            },
        )
        LightboxTopBar(onClose = onClose, onSave = actions.save, onShare = actions.share)
        if (pillVisible && zoomed) {
            LightboxPill(
                text = zoom.factorText,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = spacing.xl),
            )
        }
        LightboxBanner(
            saveState = saveState,
            shareFailed = shareFailed,
            onOpenSettings = actions.openSettings,
            modifier = Modifier.align(Alignment.BottomCenter).padding(spacing.m),
        )
    }
}

@Composable
private fun LightboxImage(
    request: OpenMessageImage,
    onZoom: (ImageZoom) -> Unit,
) {
    var zoom by remember(request) { mutableStateOf(ImageZoom()) }
    val currentZoom by rememberUpdatedState(zoom)
    Image(
        bitmap = request.image,
        contentDescription = request.alt.ifBlank { null },
        contentScale = ContentScale.Fit,
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(request.destination) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val viewport = Size(size.width.toFloat(), size.height.toFloat())
                        val imageSize = IntSize(request.image.width, request.image.height)
                        zoom = currentZoom.zoomedBy(gestureZoom, viewport, imageSize).pannedBy(pan, viewport, imageSize)
                        onZoom(zoom)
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

private fun OpenMessageImage.toExport(): MessageImageExport =
    MessageImageExport(bytes, mediaType, imageExportFileName(destination, mediaType))

private class LightboxActions(
    val save: () -> Unit,
    val share: () -> Unit,
    val openSettings: () -> Unit,
)

@Composable
private fun rememberLightboxActions(
    exporter: MessageImageExporter?,
    export: MessageImageExport,
    onSaveState: (ImageSaveState) -> Unit,
    onShareFailed: (Boolean) -> Unit,
): LightboxActions {
    val scope = rememberCoroutineScope()
    return LightboxActions(
        save = {
            if (exporter != null) {
                onSaveState(ImageSaveState.Saving)
                onShareFailed(false)
                scope.launch { onSaveState(exporter.save(export).toSaveState()) }
            }
        },
        share = {
            if (exporter != null) {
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
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(spacing.s),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        LightboxControl(
            icon = Icons.Filled.Close,
            description = stringResource(R.string.chat_image_close),
            onClick = onClose,
        )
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

@Composable
private fun LightboxBanner(
    saveState: ImageSaveState,
    shareFailed: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = saveState.bannerText(shareFailed) ?: return
    val spacing = LocalHermesDesignTokens.current.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(BANNER_CORNER))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = spacing.m, vertical = spacing.s),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (saveState == ImageSaveState.Denied) {
            Text(
                text = stringResource(R.string.chat_image_save_settings),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .align(Alignment.End)
                        .heightIn(min = CONTROL_SIZE)
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = spacing.s, vertical = spacing.xs),
            )
        }
    }
}

@Composable
private fun ImageSaveState.bannerText(shareFailed: Boolean): String? =
    when (this) {
        ImageSaveState.Idle -> if (shareFailed) stringResource(R.string.chat_image_share_failed) else null
        ImageSaveState.Saving -> stringResource(R.string.chat_image_saving)
        is ImageSaveState.Saved -> stringResource(R.string.chat_image_saved, location)
        ImageSaveState.Denied -> stringResource(R.string.chat_image_save_denied)
        ImageSaveState.Failed -> stringResource(R.string.chat_image_save_failed)
    }

private val CONTROL_SIZE = 48.dp

private val CONTROL_CORNER = 20.dp

private val PILL_CORNER = 12.dp

private val BANNER_CORNER = 12.dp

private const val PILL_FADE_MILLIS = 1_500L
