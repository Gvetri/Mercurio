package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.LinkPreviewMetadata
import org.mercurio.client.feature.entry.domain.MAX_EXTERNAL_DESTINATION_LENGTH

/**
 * Reads the preview metadata one page declares, from a bounded single pass over its markup.
 *
 * The scanner evaluates nothing: it finds the Open Graph and title elements, decodes the character
 * references their values carry, collapses their whitespace, and stops at the declared value and
 * scan lengths. A thumbnail that is not an absolute HTTPS destination is dropped rather than
 * resolved, and a page without a title reports that absence instead of inventing one.
 */
internal class LinkPreviewMetadataScanner {
    /**
     * The metadata declared by [html], with the Open Graph title preferred over the document
     * title and every value bounded.
     */
    fun scan(html: String): LinkPreviewMetadata {
        val declared = declaredValues(html)
        return LinkPreviewMetadata(
            title = declared[OG_TITLE] ?: declared[TITLE],
            description = declared[OG_DESCRIPTION],
            thumbnail = declared[OG_IMAGE]?.takeIf(::isAbsoluteHttpsDestination),
        )
    }

    private fun declaredValues(html: String): Map<String, String> {
        val found = mutableMapOf<String, String>()
        val scanned = html.take(MAX_SCAN_LENGTH)
        var index = 0
        while (index < scanned.length) {
            val tagStart = scanned.indexOf(TAG_OPEN, index)
            if (tagStart < 0) break
            index = consumeTag(scanned, tagStart, found)
        }
        return found
    }

    private fun consumeTag(
        html: String,
        tagStart: Int,
        found: MutableMap<String, String>,
    ): Int =
        when (val name = tagName(html, tagStart)) {
            META_TAG -> declareMeta(html, tagStart, found)
            TITLE_TAG -> declareTitle(html, tagStart, found)
            SCRIPT_TAG -> skipElement(html, tagStart, SCRIPT_CLOSE)
            STYLE_TAG -> skipElement(html, tagStart, STYLE_CLOSE)
            else -> tagStart + name.length + 1
        }

    private fun skipElement(
        html: String,
        tagStart: Int,
        close: String,
    ): Int {
        val openEnd = html.indexOf(TAG_CLOSE, tagStart)
        if (openEnd < 0) return html.length
        val closeStart = html.indexOf(close, openEnd, ignoreCase = true)
        return if (closeStart < 0) html.length else closeStart + close.length
    }

    private fun declareMeta(
        html: String,
        tagStart: Int,
        found: MutableMap<String, String>,
    ): Int {
        val tagEnd = tagEnd(html, tagStart)
        val attributes = ATTRIBUTE.findAll(html.substring(tagStart, tagEnd)).associate(::attribute)
        val key = attributes[META_PROPERTY] ?: attributes[META_NAME]
        val value = attributes[META_CONTENT]
        if (key != null && value != null) found.putIfAbsent(key.lowercase(), value)
        return tagEnd + 1
    }

    private fun declareTitle(
        html: String,
        tagStart: Int,
        found: MutableMap<String, String>,
    ): Int {
        val openEnd = html.indexOf(TAG_CLOSE, tagStart)
        val closeStart = if (openEnd < 0) -1 else html.indexOf(TITLE_CLOSE, openEnd, ignoreCase = true)
        if (openEnd < 0 || closeStart < 0) return tagStart + 1
        found.putIfAbsent(TITLE, html.substring(openEnd + 1, closeStart).normalised())
        return closeStart + TITLE_CLOSE.length
    }

    private fun tagName(
        html: String,
        tagStart: Int,
    ): String {
        var index = tagStart + 1
        while (index < html.length && html[index].isLetter()) index++
        return html.substring(tagStart + 1, index).lowercase()
    }

    private fun tagEnd(
        html: String,
        tagStart: Int,
    ): Int {
        var quote: Char? = null
        var index = tagStart + 1
        while (index < html.length) {
            val character = html[index]
            when {
                quote != null -> if (character == quote) quote = null
                character == DOUBLE_QUOTE || character == SINGLE_QUOTE -> quote = character
                character == TAG_CLOSE -> return index
            }
            index++
        }
        return html.lastIndex.coerceAtLeast(0)
    }
}

private fun attribute(match: MatchResult): Pair<String, String> {
    val value =
        match.groupValues[QUOTED_DOUBLE].ifEmpty {
            match.groupValues[QUOTED_SINGLE].ifEmpty { match.groupValues[UNQUOTED] }
        }
    return match.groupValues[ATTRIBUTE_NAME_INDEX].lowercase() to value.normalised()
}

private fun String.normalised(): String = decodeReferences().replace(WHITESPACE_RUN, " ").trim().take(MAX_VALUE_LENGTH)

private fun String.decodeReferences(): String =
    REFERENCE.replace(this) { match -> decodeReference(match.groupValues[1]) ?: match.value }

private fun decodeReference(body: String): String? =
    when {
        body.startsWith(HEX_PREFIX, ignoreCase = true) -> codePoint(body.drop(HEX_PREFIX.length).toIntOrNull(HEX_RADIX))
        body.startsWith(DECIMAL_PREFIX) -> codePoint(body.drop(DECIMAL_PREFIX.length).toIntOrNull())
        else -> NAMED_REFERENCES[body.lowercase()]
    }

private fun codePoint(value: Int?): String? =
    value?.takeIf { it in MIN_CODE_POINT..MAX_CODE_POINT }?.let { String(Character.toChars(it)) }

private fun isAbsoluteHttpsDestination(destination: String): Boolean {
    val candidate = destination.trim()
    return candidate.startsWith(HTTPS_SCHEME, ignoreCase = true) &&
        candidate.length <= MAX_EXTERNAL_DESTINATION_LENGTH &&
        candidate.none { it.isWhitespace() || it.isISOControl() }
}

private val ATTRIBUTE = Regex("""([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*("([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")

private val REFERENCE = Regex("""&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});""")

private val WHITESPACE_RUN = Regex("""\s+""")

private val NAMED_REFERENCES =
    mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "mdash" to "\u2014",
        "ndash" to "\u2013",
        "hellip" to "\u2026",
        "rsquo" to "\u2019",
        "lsquo" to "\u2018",
        "ldquo" to "\u201c",
        "rdquo" to "\u201d",
        "middot" to "\u00b7",
        "copy" to "\u00a9",
        "reg" to "\u00ae",
        "trade" to "\u2122",
    )

private const val TAG_OPEN = '<'

private const val TAG_CLOSE = '>'

private const val DOUBLE_QUOTE = '"'

private const val SINGLE_QUOTE = '\''

private const val META_TAG = "meta"

private const val TITLE_TAG = "title"

private const val SCRIPT_TAG = "script"

private const val STYLE_TAG = "style"

private const val SCRIPT_CLOSE = "</script"

private const val STYLE_CLOSE = "</style"

private const val TITLE = "title"

private const val TITLE_CLOSE = "</title"

private const val OG_TITLE = "og:title"

private const val OG_DESCRIPTION = "og:description"

private const val OG_IMAGE = "og:image"

private const val META_PROPERTY = "property"

private const val META_NAME = "name"

private const val META_CONTENT = "content"

private const val HTTPS_SCHEME = "https://"

private const val HEX_PREFIX = "#x"

private const val DECIMAL_PREFIX = "#"

private const val HEX_RADIX = 16

private const val MIN_CODE_POINT = 0x20

private const val MAX_CODE_POINT = 0x10FFFF

private const val MAX_SCAN_LENGTH = 256 * 1024

private const val MAX_VALUE_LENGTH = 512

private const val ATTRIBUTE_NAME_INDEX = 1

private const val QUOTED_DOUBLE = 3

private const val QUOTED_SINGLE = 4

private const val UNQUOTED = 5
