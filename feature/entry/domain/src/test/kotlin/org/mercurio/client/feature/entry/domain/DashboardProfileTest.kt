package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardProfileTest {
    @Test
    fun a_rich_profile_keeps_every_served_field() {
        val profile =
            DashboardProfile(
                name = "default",
                isDefault = true,
                model = "claude-sonnet",
                provider = "anthropic",
                hasEnv = true,
                skillCount = 12,
                gatewayRunning = true,
                description = "Primary profile",
                descriptionAuto = true,
                displayName = "Default",
                distributionName = "mercurio",
                distributionVersion = "2.4.0",
                distributionSource = "registry",
                hasAlias = true,
            )

        assertEquals("default", profile.name)
        assertTrue(profile.isDefault)
        assertEquals("claude-sonnet", profile.model)
        assertEquals("anthropic", profile.provider)
        assertTrue(profile.hasEnv)
        assertEquals(12, profile.skillCount)
        assertTrue(profile.gatewayRunning)
        assertEquals("Primary profile", profile.description)
        assertTrue(profile.descriptionAuto)
        assertEquals("Default", profile.displayName)
        assertEquals("mercurio", profile.distributionName)
        assertEquals("2.4.0", profile.distributionVersion)
        assertEquals("registry", profile.distributionSource)
        assertTrue(profile.hasAlias)
    }

    @Test
    fun a_minimal_profile_uses_the_documented_defaults() {
        val profile = DashboardProfile(name = "records-dev")

        assertFalse(profile.isDefault)
        assertNull(profile.model)
        assertNull(profile.provider)
        assertFalse(profile.hasEnv)
        assertEquals(0, profile.skillCount)
        assertFalse(profile.gatewayRunning)
        assertEquals("", profile.description)
        assertFalse(profile.descriptionAuto)
        assertEquals("records-dev", profile.displayName)
        assertNull(profile.distributionName)
        assertNull(profile.distributionVersion)
        assertNull(profile.distributionSource)
        assertFalse(profile.hasAlias)
    }

    @Test
    fun a_blank_name_is_rejected() {
        assertTrue(runCatching { DashboardProfile(name = " ") }.isFailure)
    }

    @Test
    fun a_negative_skill_count_is_rejected() {
        assertTrue(runCatching { DashboardProfile(name = "default", skillCount = -1) }.isFailure)
    }

    @Test
    fun display_title_prefers_the_trimmed_display_name_and_falls_back_to_the_profile_name() {
        assertEquals(
            "Hermes Agent",
            DashboardProfile(name = "hermes-agent", displayName = "  Hermes Agent  ").displayTitle,
        )
        assertEquals("records-dev", DashboardProfile(name = "records-dev", displayName = "   ").displayTitle)
        assertEquals("default", DashboardProfile(name = "default").displayTitle)
        assertEquals("default", DashboardProfile(name = "default", displayName = "").displayTitle)
    }

    @Test
    fun the_model_provider_summary_joins_the_present_values_with_a_middle_dot() {
        assertEquals(
            "claude-sonnet · anthropic",
            DashboardProfile(name = "default", model = "claude-sonnet", provider = "anthropic").modelProviderSummary,
        )
        assertEquals(
            "claude-sonnet",
            DashboardProfile(name = "default", model = "claude-sonnet").modelProviderSummary,
        )
        assertEquals(
            "anthropic",
            DashboardProfile(name = "default", provider = "anthropic").modelProviderSummary,
        )
        assertEquals(
            "claude-sonnet · anthropic",
            DashboardProfile(
                name = "default",
                model = " claude-sonnet ",
                provider = " anthropic ",
            ).modelProviderSummary,
        )
    }

    @Test
    fun the_model_provider_summary_is_empty_when_both_values_are_absent_or_blank() {
        assertEquals("", DashboardProfile(name = "default").modelProviderSummary)
        assertEquals("", DashboardProfile(name = "default", model = "  ", provider = "").modelProviderSummary)
    }

    @Test
    fun a_running_profile_is_running_in_every_gateway_mode() {
        DashboardGatewayMode.entries.forEach { mode ->
            listOf(true, false).forEach { instanceRunning ->
                assertEquals(
                    "mode=$mode instanceRunning=$instanceRunning",
                    DashboardProfileAvailability.RUNNING,
                    DashboardProfile(
                        name = "hermes-agent",
                        gatewayRunning = true,
                    ).availabilityFor(mode, instanceRunning),
                )
            }
        }
    }

    @Test
    fun a_profile_of_a_disabled_gateway_has_no_api_endpoint() {
        listOf(true, false).forEach { instanceRunning ->
            assertEquals(
                "instanceRunning=$instanceRunning",
                DashboardProfileAvailability.NO_API_ENDPOINT,
                DashboardProfile(name = "background-sync", gatewayRunning = false)
                    .availabilityFor(DashboardGatewayMode.NONE, instanceRunning),
            )
        }
    }

    @Test
    fun a_stopped_profile_of_a_running_instance_has_no_api_endpoint() {
        listOf(
            DashboardGatewayMode.MULTIPLEX,
            DashboardGatewayMode.SINGLE,
            DashboardGatewayMode.MULTIPLE,
            DashboardGatewayMode.UNKNOWN,
        ).forEach { mode ->
            assertEquals(
                "mode=$mode",
                DashboardProfileAvailability.NO_API_ENDPOINT,
                DashboardProfile(name = "background-sync", gatewayRunning = false)
                    .availabilityFor(mode, instanceGatewayRunning = true),
            )
        }
    }

    @Test
    fun a_stopped_profile_of_a_stopped_instance_is_not_running() {
        listOf(
            DashboardGatewayMode.MULTIPLEX,
            DashboardGatewayMode.SINGLE,
            DashboardGatewayMode.MULTIPLE,
            DashboardGatewayMode.UNKNOWN,
        ).forEach { mode ->
            assertEquals(
                "mode=$mode",
                DashboardProfileAvailability.NOT_RUNNING,
                DashboardProfile(name = "records-dev", gatewayRunning = false)
                    .availabilityFor(mode, instanceGatewayRunning = false),
            )
        }
    }
}
