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
}
