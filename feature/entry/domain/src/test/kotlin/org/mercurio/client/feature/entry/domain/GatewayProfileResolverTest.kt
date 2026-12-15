package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GatewayProfileResolverTest {
    @Test
    fun the_default_profile_resolves_to_the_bare_normalized_origin() {
        assertEquals(
            "https://gateway.example",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example", "default"),
        )
        assertEquals(
            "https://gateway.example:8443/base",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example:8443/base/", "default"),
        )
    }

    @Test
    fun a_named_profile_resolves_to_the_profile_route() {
        assertEquals(
            "https://gateway.example/p/records-dev",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example", "records-dev"),
        )
        assertEquals(
            "https://gateway.example:8443/base/p/a_1",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example:8443/base", "a_1"),
        )
    }

    @Test
    fun accepts_the_profile_name_grammar_boundaries() {
        assertEquals("a", GatewayProfileResolver.validateProfileName("a"))
        assertEquals("0", GatewayProfileResolver.validateProfileName("0"))
        assertEquals("a".repeat(64), GatewayProfileResolver.validateProfileName("a".repeat(64)))
        assertEquals("records_dev-2", GatewayProfileResolver.validateProfileName("records_dev-2"))
    }

    @Test
    fun rejects_invalid_profile_names_with_the_invalid_profile_category() {
        val invalidNames =
            listOf(
                "",
                " ",
                "Default",
                "BAD",
                "has space",
                "bad/name",
                "..",
                "../admin",
                "bad%name",
                "bad?name",
                "bad#name",
                "bad.name",
                "-leading",
                "_leading",
                "a".repeat(65),
                "naïve",
            )
        invalidNames.forEach { name ->
            val error =
                captureFailure {
                    GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example", name)
                }
            assertEquals("name=$name", GatewayErrorCategory.INVALID_PROFILE_NAME, error.category)
        }
    }

    @Test
    fun the_profile_not_served_category_has_a_distinct_plain_message() {
        assertEquals(
            "This profile is not served on this gateway.",
            GatewayErrorCategory.PROFILE_NOT_SERVED.safeMessage,
        )
        assertNotEquals(
            GatewayErrorCategory.AUTHENTICATION_FAILED.safeMessage,
            GatewayErrorCategory.PROFILE_NOT_SERVED.safeMessage,
        )
        assertEquals(
            "Invalid profile name. Use lowercase letters, digits, hyphens, or underscores.",
            GatewayErrorCategory.INVALID_PROFILE_NAME.safeMessage,
        )
    }

    private fun captureFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
    }
}
