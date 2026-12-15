package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardProfile

class DashboardProfilesJsonParserTest {
    @Test
    fun a_rich_profile_metadata_entry_parses_every_contract_field() {
        val body =
            "{\"profiles\":[{\"name\":\"default\",\"is_default\":true,\"model\":\"claude-sonnet\"," +
                "\"provider\":\"anthropic\",\"has_env\":true,\"skill_count\":3,\"gateway_running\":true," +
                "\"description\":\"Primary profile\",\"description_auto\":true,\"display_name\":\"Default\"," +
                "\"distribution_name\":\"mercurio\",\"distribution_version\":\"2.4.0\"," +
                "\"distribution_source\":\"registry\",\"has_alias\":true}]}"

        assertEquals(
            listOf(
                DashboardProfile(
                    name = "default",
                    isDefault = true,
                    model = "claude-sonnet",
                    provider = "anthropic",
                    hasEnv = true,
                    skillCount = 3,
                    gatewayRunning = true,
                    description = "Primary profile",
                    descriptionAuto = true,
                    displayName = "Default",
                    distributionName = "mercurio",
                    distributionVersion = "2.4.0",
                    distributionSource = "registry",
                    hasAlias = true,
                ),
            ),
            DashboardProfilesJsonParser.parse(body),
        )
    }

    @Test
    fun a_missing_display_name_and_missing_optional_fields_use_the_documented_defaults() {
        val body = "{\"profiles\":[{\"name\":\"records-dev\"}]}"

        assertEquals(
            listOf(DashboardProfile(name = "records-dev", displayName = "records-dev")),
            DashboardProfilesJsonParser.parse(body),
        )
    }

    @Test
    fun a_blank_display_name_falls_back_to_the_profile_name() {
        listOf("", "   ").forEach { displayName ->
            val body = "{\"profiles\":[{\"name\":\"records-dev\",\"display_name\":\"$displayName\"}]}"

            assertEquals(
                "display_name=\"$displayName\"",
                listOf(DashboardProfile(name = "records-dev", displayName = "records-dev")),
                DashboardProfilesJsonParser.parse(body),
            )
        }
    }

    @Test
    fun an_empty_or_absent_description_reads_as_empty_and_a_present_one_is_kept() {
        val body =
            "{\"profiles\":[" +
                "{\"name\":\"default\",\"description\":\"Primary profile\"}," +
                "{\"name\":\"records-dev\",\"description\":\"\"}," +
                "{\"name\":\"background-sync\"}]}"

        assertEquals(
            listOf(
                DashboardProfile(name = "default", description = "Primary profile"),
                DashboardProfile(name = "records-dev", description = ""),
                DashboardProfile(name = "background-sync", description = ""),
            ),
            DashboardProfilesJsonParser.parse(body),
        )
    }

    @Test
    fun model_and_provider_accept_a_value_null_and_an_empty_string() {
        val body =
            "{\"profiles\":[" +
                "{\"name\":\"default\",\"model\":\"claude-sonnet\",\"provider\":\"anthropic\"}," +
                "{\"name\":\"records-dev\",\"model\":null,\"provider\":null}," +
                "{\"name\":\"background-sync\",\"model\":\"\",\"provider\":\"\"}]}"

        assertEquals(
            listOf(
                DashboardProfile(name = "default", model = "claude-sonnet", provider = "anthropic"),
                DashboardProfile(name = "records-dev", model = null, provider = null),
                DashboardProfile(name = "background-sync", model = "", provider = ""),
            ),
            DashboardProfilesJsonParser.parse(body),
        )
    }

    @Test
    fun gateway_running_reads_true_false_and_defaults_to_false_when_absent() {
        val body =
            "{\"profiles\":[" +
                "{\"name\":\"hermes-agent\",\"gateway_running\":true}," +
                "{\"name\":\"background-sync\",\"gateway_running\":false}," +
                "{\"name\":\"records-dev\"}]}"

        assertEquals(
            listOf(
                DashboardProfile(name = "hermes-agent", gatewayRunning = true),
                DashboardProfile(name = "background-sync", gatewayRunning = false),
                DashboardProfile(name = "records-dev", gatewayRunning = false),
            ),
            DashboardProfilesJsonParser.parse(body),
        )
    }

    @Test
    fun a_multiplex_served_profile_and_a_no_endpoint_profile_parse_their_running_state_truthfully() {
        val body =
            "{\"profiles\":[" +
                "{\"name\":\"hermes-agent\",\"gateway_running\":true,\"display_name\":\"Hermes Agent\"}," +
                "{\"name\":\"background-sync\",\"gateway_running\":false,\"display_name\":\"Background Sync\"}]}"

        val profiles = requireNotNull(DashboardProfilesJsonParser.parse(body))

        assertEquals(listOf(true, false), profiles.map { profile -> profile.gatewayRunning })
        assertEquals(listOf("Hermes Agent", "Background Sync"), profiles.map { profile -> profile.displayTitle })
    }

    @Test
    fun malformed_profile_payloads_read_as_null() {
        val bodies =
            listOf(
                "not json",
                "[]",
                "{}",
                "{\"profiles\":\"none\"}",
                "{\"profiles\":[null]}",
                "{\"profiles\":[{\"is_default\":true}]}",
                "{\"profiles\":[{\"name\":\"   \"}]}",
                "{\"profiles\":[{\"name\":\"default\",\"gateway_running\":\"yes\"}]}",
                "{\"profiles\":[{\"name\":\"default\",\"skill_count\":\"many\"}]}",
            )

        bodies.forEach { body ->
            assertNull("Expected null for $body", DashboardProfilesJsonParser.parse(body))
        }
    }
}
