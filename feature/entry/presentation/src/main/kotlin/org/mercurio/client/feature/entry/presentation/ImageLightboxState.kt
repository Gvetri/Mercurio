package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import java.util.Locale

/**
 * The zoom the lightbox shows: a scale on the fitted image and a pan that never leaves the image's
 * own bounds. [factorText] is the transient pill's readout and never a control.
 */
internal data class ImageZoom(
    val scale: Float = MIN_ZOOM,
    val offset: Offset = Offset.Zero,
) {
    val isFitted: Boolean get() = scale <= MIN_ZOOM && offset == Offset.Zero

    val factorText: String get() = String.format(Locale.ROOT, FACTOR_FORMAT, scale)
}

/** The zoom after one pinch step, with the pan clamped to the new bounds. */
internal fun ImageZoom.zoomedBy(
    factor: Float,
    viewport: Size,
    image: IntSize,
): ImageZoom = withScale((scale * factor).coerceIn(MIN_ZOOM, MAX_ZOOM), viewport, image)

/** The zoom after a reset or an explicit scale, with the pan clamped to the new bounds. */
internal fun ImageZoom.withScale(
    scale: Float,
    viewport: Size,
    image: IntSize,
): ImageZoom = ImageZoom(scale = scale, offset = boundedOffset(offset, scale, viewport, image))

/** The zoom after one pan step, clamped so the image never leaves the viewport. */
internal fun ImageZoom.pannedBy(
    delta: Offset,
    viewport: Size,
    image: IntSize,
): ImageZoom = ImageZoom(scale = scale, offset = boundedOffset(offset + delta, scale, viewport, image))

/** The pan offset that keeps the drawn image covering the viewport, centred at zero. */
internal fun boundedOffset(
    offset: Offset,
    scale: Float,
    viewport: Size,
    image: IntSize,
): Offset {
    val limit = panLimit(scale, viewport, image)
    return Offset(offset.x.coerceIn(-limit.x, limit.x), offset.y.coerceIn(-limit.y, limit.y))
}

private fun panLimit(
    scale: Float,
    viewport: Size,
    image: IntSize,
): Offset {
    val hasDrawable = image.width > 0 && image.height > 0
    val hasViewport = viewport.width > 0f && viewport.height > 0f
    if (!hasDrawable || !hasViewport) return Offset.Zero
    val fit = minOf(viewport.width / image.width, viewport.height / image.height)
    val drawnWidth = image.width * fit * scale
    val drawnHeight = image.height * fit * scale
    return Offset(
        ((drawnWidth - viewport.width) / 2f).coerceAtLeast(0f),
        ((drawnHeight - viewport.height) / 2f).coerceAtLeast(0f),
    )
}

/** What the save banner states. [Denied] carries the settings path the banner offers. */
internal sealed interface ImageSaveState {
    data object Idle : ImageSaveState

    data object Saving : ImageSaveState

    data class Saved(
        val location: String,
    ) : ImageSaveState

    data object Denied : ImageSaveState

    data object Failed : ImageSaveState
}

internal fun MessageImageSaveResult.toSaveState(): ImageSaveState =
    when (this) {
        is MessageImageSaveResult.Saved -> ImageSaveState.Saved(location)
        MessageImageSaveResult.PermissionDenied -> ImageSaveState.Denied
        MessageImageSaveResult.Failed -> ImageSaveState.Failed
    }

internal const val MIN_ZOOM = 1f

internal const val MAX_ZOOM = 5f

private const val FACTOR_FORMAT = "%.1f×"
