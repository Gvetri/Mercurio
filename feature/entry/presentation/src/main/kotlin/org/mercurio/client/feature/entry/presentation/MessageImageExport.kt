package org.mercurio.client.feature.entry.presentation

/**
 * One Message image the lightbox asks the host to export: the bytes the image port already accepted,
 * their media type, and the file name to store them under. No app-external path is carried, so main
 * source never names where the image will land.
 */
class MessageImageExport(
    val bytes: ByteArray,
    val mediaType: String,
    val fileName: String,
)

/** The outcome of a save request. [Saved] names the album the banner reports. */
sealed interface MessageImageSaveResult {
    data class Saved(
        val location: String,
    ) : MessageImageSaveResult

    data object PermissionDenied : MessageImageSaveResult

    data object Failed : MessageImageSaveResult
}

/** The outcome of a share request. */
sealed interface MessageImageShareResult {
    data object Shared : MessageImageShareResult

    data object Failed : MessageImageShareResult
}

/** The file name an export uses: a readable stem from the destination and the media type's suffix. */
internal fun imageExportFileName(
    destination: String,
    mediaType: String,
): String {
    val stem = destinationExportStem(destination)
    return "$EXPORT_FILE_PREFIX$stem.${mediaTypeExportSuffix(mediaType)}"
}

private fun destinationExportStem(destination: String): String {
    val lastSegment = destination.substringBefore('#').substringBefore('?').substringAfterLast('/')
    val withoutExtension = lastSegment.substringBeforeLast('.', lastSegment)
    val safe =
        withoutExtension.filter { character ->
            character.isLetterOrDigit() ||
                character == '-' ||
                character == '_'
        }
    return safe.take(EXPORT_STEM_LIMIT).ifEmpty { EXPORT_FALLBACK_STEM }
}

private fun mediaTypeExportSuffix(mediaType: String): String =
    when (mediaType.substringBefore(';').trim().lowercase()) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "img"
    }

private const val EXPORT_FILE_PREFIX = "mercurio-"

private const val EXPORT_STEM_LIMIT = 40

private const val EXPORT_FALLBACK_STEM = "image"
