package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.graphics.ImageBitmap

/**
 * The truthful terminal state of one Message image. Nothing but a loaded bitmap can reach
 * [Loaded], so a failed or still-loading image never leaves a stale picture on screen. [Loaded]
 * keeps the accepted bytes and their media type, so the lightbox can save or share the image the
 * card already fetched instead of fetching it a second time.
 */
internal sealed interface MessageImageState {
    data object Loading : MessageImageState

    class Loaded(
        val image: ImageBitmap,
        val bytes: ByteArray,
        val mediaType: String,
    ) : MessageImageState {
        override fun equals(other: Any?): Boolean =
            this === other ||
                (
                    other is Loaded &&
                        image === other.image &&
                        bytes.contentEquals(other.bytes) &&
                        mediaType == other.mediaType
                )

        override fun hashCode(): Int =
            ((image.hashCode() * HASH_PRIME) + bytes.contentHashCode()) * HASH_PRIME + mediaType.hashCode()

        override fun toString(): String = "Loaded(mediaType=$mediaType, bytes=${bytes.size})"
    }

    data class Failed(
        val failure: MessageImageFailure,
    ) : MessageImageState
}

private const val HASH_PRIME = 31
