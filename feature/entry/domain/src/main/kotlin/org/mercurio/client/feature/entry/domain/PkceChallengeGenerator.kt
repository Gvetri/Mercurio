package org.mercurio.client.feature.entry.domain

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Mints the PKCE code verifier and authorization state of one sign-in attempt and derives the
 * S256 challenge. The base64url encoder is pure Kotlin, so it runs on every supported API level.
 */
class PkceChallengeGenerator(
    private val randomSource: (Int) -> ByteArray = { count -> SecureRandomBytes.next(count) },
) {
    fun generateVerifier(): String = base64UrlNoPadding(requiredRandomBytes(VERIFIER_BYTE_COUNT))

    fun generateState(): String = base64UrlNoPadding(requiredRandomBytes(STATE_BYTE_COUNT))

    fun challengeFor(codeVerifier: String): String {
        require(codeVerifier.isNotBlank()) { "A PKCE code verifier must not be blank." }
        val digest = MessageDigest.getInstance(SHA_256).digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        return base64UrlNoPadding(digest)
    }

    private fun requiredRandomBytes(count: Int): ByteArray {
        val bytes = randomSource(count)
        require(bytes.size == count) { "The PKCE random source returned the wrong byte count." }
        return bytes
    }

    private companion object {
        const val VERIFIER_BYTE_COUNT = 32
        const val STATE_BYTE_COUNT = 24
        const val SHA_256 = "SHA-256"
    }
}

private object SecureRandomBytes {
    private val random = SecureRandom()

    fun next(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)
}

private const val BASE64_URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

private const val BYTE_MASK = 0xFF

private const val SIX_BIT_MASK = 0x3F

private const val GROUP_SIZE = 3

private const val ONE_REMAINING_BYTE = 1

private const val TWO_REMAINING_BYTES = 2

private const val FIRST_BYTE_SHIFT = 16

private const val SECOND_BYTE_SHIFT = 8

private const val FIRST_CHAR_SHIFT = 18

private const val SECOND_CHAR_SHIFT = 12

private const val THIRD_CHAR_SHIFT = 6

internal fun base64UrlNoPadding(bytes: ByteArray): String {
    val output = StringBuilder()
    var index = 0
    while (index + GROUP_SIZE <= bytes.size) {
        val block =
            ((bytes[index].toInt() and BYTE_MASK) shl FIRST_BYTE_SHIFT) or
                ((bytes[index + 1].toInt() and BYTE_MASK) shl SECOND_BYTE_SHIFT) or
                (bytes[index + 2].toInt() and BYTE_MASK)
        appendChars(output, block, FULL_GROUP_CHARS)
        index += GROUP_SIZE
    }
    when (bytes.size - index) {
        ONE_REMAINING_BYTE -> {
            val block = (bytes[index].toInt() and BYTE_MASK) shl FIRST_BYTE_SHIFT
            appendChars(output, block, ONE_REMAINING_CHARS)
        }
        TWO_REMAINING_BYTES -> {
            val block =
                ((bytes[index].toInt() and BYTE_MASK) shl FIRST_BYTE_SHIFT) or
                    ((bytes[index + 1].toInt() and BYTE_MASK) shl SECOND_BYTE_SHIFT)
            appendChars(output, block, TWO_REMAINING_CHARS)
        }
    }
    return output.toString()
}

private fun appendChars(
    output: StringBuilder,
    block: Int,
    charCount: Int,
) {
    val shifts = CHAR_SHIFTS
    for (position in 0 until charCount) {
        output.append(BASE64_URL_ALPHABET[(block shr shifts[position]) and SIX_BIT_MASK])
    }
}

private const val FULL_GROUP_CHARS = 4

private const val ONE_REMAINING_CHARS = 2

private const val TWO_REMAINING_CHARS = 3

private val CHAR_SHIFTS = intArrayOf(FIRST_CHAR_SHIFT, SECOND_CHAR_SHIFT, THIRD_CHAR_SHIFT, 0)
