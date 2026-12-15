package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceChallengeGeneratorTest {
    @Test
    fun the_s256_challenge_matches_the_rfc_7636_appendix_b_vector() {
        val generator = PkceChallengeGenerator()

        val challenge = generator.challengeFor("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }

    @Test
    fun the_verifier_and_state_come_from_the_injected_random_source() {
        val generator =
            PkceChallengeGenerator { count ->
                when (count) {
                    32 -> ByteArray(count) { index -> index.toByte() }
                    else -> ByteArray(count) { -1 }
                }
            }

        assertEquals("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8", generator.generateVerifier())
        assertEquals("________________________________", generator.generateState())
    }

    @Test
    fun the_default_generator_produces_url_safe_verifier_and_state() {
        val generator = PkceChallengeGenerator()

        val verifier = generator.generateVerifier()
        val state = generator.generateState()

        assertEquals(43, verifier.length)
        assertEquals(32, state.length)
        assertTrue(verifier.all { character -> character in URL_SAFE_ALPHABET })
        assertTrue(state.all { character -> character in URL_SAFE_ALPHABET })
        assertNotEquals(verifier, generator.generateVerifier())
        assertNotEquals(state, generator.generateState())
    }

    @Test
    fun a_blank_verifier_is_rejected() {
        assertTrue(runCatching { PkceChallengeGenerator().challengeFor(" ") }.isFailure)
    }

    @Test
    fun the_base64url_encoder_handles_every_padding_remainder() {
        assertEquals("-w", base64UrlNoPadding(byteArrayOf(0xFB.toByte())))
        assertEquals("AA", base64UrlNoPadding(byteArrayOf(0x00)))
        assertEquals("-_8", base64UrlNoPadding(byteArrayOf(0xFB.toByte(), 0xFF.toByte())))
        assertEquals("AAA", base64UrlNoPadding(byteArrayOf(0x00, 0x00)))
        assertEquals("-_-_", base64UrlNoPadding(byteArrayOf(0xFB.toByte(), 0xFF.toByte(), 0xBF.toByte())))
        assertEquals("", base64UrlNoPadding(byteArrayOf()))
    }

    private companion object {
        val URL_SAFE_ALPHABET = ('A'..'Z').toSet() + ('a'..'z').toSet() + ('0'..'9').toSet() + setOf('-', '_')
    }
}
