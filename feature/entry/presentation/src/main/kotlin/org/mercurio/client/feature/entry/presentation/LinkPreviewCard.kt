package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch

/**
 * Provides the preview loader to the renderer. [loadPreview] is the domain port's fetch function, so
 * the renderer holds no port itself and reaches neither an HTTP stack nor the platform's own network
 * API. The card's thumbnail loads through the Message image provider, never through a second loader.
 */
@Composable
fun LinkPreviewProvider(
    loadPreview: suspend (String) -> LinkPreviewFetch,
    content: @Composable () -> Unit,
) {
    val services = remember(loadPreview) { LinkPreviewServices(loadPreview) }
    CompositionLocalProvider(LocalLinkPreviewServices provides services, content = content)
}

internal val LocalLinkPreviewServices = staticCompositionLocalOf<LinkPreviewServices?> { null }

/**
 * Draws one preview card under the block that holds each link, in link order. A destination whose
 * page could not be read draws nothing, so the plain link stays the only thing to tap there.
 */
@Composable
internal fun LinkPreviewCards(
    spans: List<MarkdownSpan>,
    onOpenLink: (String) -> Unit,
) {
    val services = LocalLinkPreviewServices.current ?: return
    val destinations = remember(spans) { spans.mapNotNull { span -> span.link }.distinct() }
    if (destinations.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(LocalHermesDesignTokens.current.spacing.xs)) {
        destinations.forEach { destination ->
            LinkPreviewCard(
                destination = destination,
                services = services,
                onOpen = { onOpenLink(destination) },
            )
        }
    }
}

@Composable
private fun LinkPreviewCard(
    destination: String,
    services: LinkPreviewServices,
    onOpen: () -> Unit,
) {
    val state by
        produceState<LinkPreviewState>(LinkPreviewState.Loading, destination, services) {
            value = services.load(destination)
        }
    when (val current = state) {
        LinkPreviewState.Loading -> LinkPreviewFrame(onOpen = null) { LinkPreviewLoading() }
        LinkPreviewState.Unavailable -> Unit
        LinkPreviewState.Absent ->
            LinkPreviewFrame(onOpen = onOpen) {
                LinkPreviewText(title = null, domain = linkPreviewDomain(destination), description = null)
            }
        is LinkPreviewState.Loaded ->
            LinkPreviewFrame(onOpen = onOpen) {
                LinkPreviewLoaded(
                    state = current,
                    domain = linkPreviewDomain(destination),
                )
            }
    }
}

@Composable
private fun LinkPreviewLoaded(
    state: LinkPreviewState.Loaded,
    domain: String,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availableWidth = maxWidth
        val rowSpacing = LocalHermesDesignTokens.current.spacing.s
        Row(
            horizontalArrangement = Arrangement.spacedBy(rowSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(WEIGHT_FILL)) {
                LinkPreviewText(title = state.title, domain = domain, description = state.description)
            }
            val thumbnail = state.thumbnail
            if (thumbnail != null && availableWidth >= THUMBNAIL_MIN_WIDTH) {
                LinkPreviewThumbnail(destination = thumbnail)
            }
        }
    }
}

@Composable
private fun LinkPreviewText(
    title: String?,
    domain: String,
    description: String?,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    val lifted = LocalDensity.current.fontScale >= PREVIEW_FONT_SCALE_LIFT
    val maxLines = if (lifted) Int.MAX_VALUE else PREVIEW_TEXT_LINES
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = domain,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LinkPreviewThumbnail(destination: String) {
    val services = LocalMessageImageServices.current ?: return
    val state by
        produceState<MessageImageState>(MessageImageState.Loading, destination, services) {
            value = services.load(destination)
        }
    val image = (state as? MessageImageState.Loaded)?.image ?: return
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(THUMBNAIL_SIZE).clip(MaterialTheme.shapes.small),
    )
}

@Composable
private fun LinkPreviewLoading() {
    Text(
        text = stringResource(R.string.chat_link_preview_loading),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LinkPreviewFrame(
    onOpen: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    val padding = LocalHermesDesignTokens.current.spacing.s
    val openModifier = if (onOpen == null) Modifier else Modifier.clickable(onClick = onOpen)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .linkPreviewStyle(shape)
                .then(openModifier)
                .padding(padding),
        content = { content() },
    )
}

@Composable
private fun Modifier.linkPreviewStyle(shape: Shape): Modifier {
    val tokens = LocalHermesDesignTokens.current
    return this
        .clip(shape)
        .background(tokens.componentColors.inset)
        .border(PREVIEW_BORDER_WIDTH, MaterialTheme.colorScheme.onSurfaceVariant, shape)
}

private val PREVIEW_BORDER_WIDTH = 1.dp

private val THUMBNAIL_SIZE = 56.dp

private val THUMBNAIL_MIN_WIDTH = 280.dp

private const val PREVIEW_TEXT_LINES = 3

private const val PREVIEW_FONT_SCALE_LIFT = 2f

private const val WEIGHT_FILL = 1f
