package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GatewayDiscoveryScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun the_add_form_shows_loading_while_the_status_probe_runs() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = discoveryState(GatewayDiscoveryUiState.Loading), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("Loading profiles").assertIsDisplayed()
        composeTestRule.onNodeWithText("in progress").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reading the status probe on the dashboard origin…").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect").assertIsEnabled()
    }

    @Test
    fun an_available_status_shows_the_instance_metadata_and_selectable_profiles() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        discoveryState(
                            availableDiscovery(profiles = listOf("default", "records-dev")),
                            profileName = "default",
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Version 1.2.3 · gateway mode multiplex").assertIsDisplayed()
        composeTestRule.onNodeWithText("PROFILES 2").assertIsDisplayed()
        composeTestRule.onNodeWithText("records-dev").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("default selected").assertIsDisplayed()
        composeTestRule.onNodeWithText("records-dev").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Discovery.DiscoveredProfileSelected("records-dev")), events)
    }

    @Test
    fun an_available_status_with_no_profiles_shows_the_empty_copy_and_keeps_the_typed_profile_field() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = discoveryState(availableDiscovery(profiles = emptyList())), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("No profiles").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("This instance serves no profiles. Type a profile name and its key, or check the address.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
    }

    @Test
    fun an_unavailable_probe_shows_the_calm_notice_and_retry_without_an_error_banner() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = discoveryState(GatewayDiscoveryUiState.Unavailable), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithText("No answer from this instance. The profile list needs it.").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ try again ]").assertDoesNotExist()
        composeTestRule
            .onNodeWithText("No answer from the Gateway. Check the address and your connection, then try again.")
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect").assertIsEnabled()
        composeTestRule.onNodeWithContentDescription("Retry profile discovery").performClick()
        assertEquals(
            listOf<EntryUiEvent>(GatewayUiEvent.Discovery.RetryProfileDiscoveryClicked),
            events,
        )
    }

    @Test
    fun an_ungated_dashboard_shows_the_refusal_notice_and_keeps_the_typed_profile_field() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = discoveryState(GatewayDiscoveryUiState.UngatedRefused), onEvent = {})
            }
        }

        composeTestRule
            .onNodeWithText(
                "This dashboard has no sign-in. Mercurio refuses an ungated dashboard. " +
                    "Type a profile name and its key, or check the address.",
            )
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("PROFILES", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("records-dev").assertDoesNotExist()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect").assertIsEnabled()
    }

    @Test
    fun a_profile_not_served_failure_shows_the_named_notice_and_choose_another() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        discoveryState(
                            availableDiscovery(profiles = listOf("default", "hermes-agent")),
                            profileName = "hermes-agent",
                            errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED,
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("This instance does not serve the profile hermes-agent.").assertIsDisplayed()
        composeTestRule.onNodeWithText("This profile is not served on this gateway.").assertDoesNotExist()
        composeTestRule.onNodeWithText("[ try again ]").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Choose another profile").performClick()
        assertEquals(
            listOf<EntryUiEvent>(GatewayUiEvent.Discovery.ChooseAnotherProfileClicked),
            events,
        )
    }

    @Test
    fun the_add_form_orders_address_and_credential_before_discovery_and_the_profile_field_below_it() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = discoveryState(availableDiscovery()),
                    onEvent = {},
                )
            }
        }

        val address = composeTestRule.onNodeWithText("Gateway address", substring = true).fetchSemanticsNode()
        val credential = composeTestRule.onNodeWithText("Gateway credential", substring = true).fetchSemanticsNode()
        val discovery = composeTestRule.onNodeWithText("PROFILES 2").fetchSemanticsNode()
        val profile = composeTestRule.onNodeWithText("Profile").fetchSemanticsNode()
        val connect = composeTestRule.onNodeWithText("Connect").fetchSemanticsNode()

        assertTrue(address.boundsInRoot.top < credential.boundsInRoot.top)
        assertTrue(credential.boundsInRoot.top < discovery.boundsInRoot.top)
        assertTrue(discovery.boundsInRoot.top < profile.boundsInRoot.top)
        assertTrue(profile.boundsInRoot.top < connect.boundsInRoot.top)
    }

    @Test
    @Config(qualifiers = "w411dp-h460dp")
    fun a_short_viewport_keeps_address_credential_and_connect_visible_with_a_discovery_notice() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = discoveryState(GatewayDiscoveryUiState.Unavailable), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("Gateway address", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Gateway credential", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect").assertIsDisplayed()
        val credentialBounds =
            composeTestRule.onNodeWithText("Gateway credential", substring = true).fetchSemanticsNode().boundsInRoot
        val connectBounds = composeTestRule.onNodeWithText("Connect").fetchSemanticsNode().boundsInRoot
        assertTrue(credentialBounds.bottom <= connectBounds.top)
    }

    @Test
    fun a_signed_in_list_shows_display_name_description_model_provider_and_running_state() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = richDashboardState(DashboardAuthUiState.SignedIn(richProfiles())),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Hermes Agent").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("hermes-agent").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Main assistant profile").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("claude-sonnet · anthropic · running").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Records Dev").performScrollTo().performClick()

        assertEquals(
            listOf<EntryUiEvent>(GatewayUiEvent.Discovery.DiscoveredProfileSelected("records-dev")),
            events,
        )
    }

    @Test
    fun a_no_endpoint_profile_row_shows_its_state_without_a_select_action() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = richDashboardState(DashboardAuthUiState.SignedIn(richProfiles())),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Background Sync").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("no API endpoint").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Background Sync").performClick()
        composeTestRule.waitForIdle()

        assertTrue(events.isEmpty())
    }

    @Test
    fun a_targeted_no_endpoint_profile_shows_the_notice_and_disables_connect() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        richDashboardState(
                            DashboardAuthUiState.SignedIn(richProfiles()),
                            profileName = "background-sync",
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule
            .onNodeWithText("This profile has no API endpoint. Choose another profile.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect").assertIsNotEnabled()
        composeTestRule
            .onNodeWithContentDescription("Choose another profile")
            .performScrollTo()
            .performClick()

        assertEquals(
            listOf<EntryUiEvent>(GatewayUiEvent.Discovery.ChooseAnotherProfileClicked),
            events,
        )
    }

    @Test
    fun an_expired_last_read_list_never_disables_connect_for_a_no_endpoint_row() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        richDashboardState(
                            DashboardAuthUiState.Expired(richProfiles()),
                            profileName = "background-sync",
                        ),
                    onEvent = {},
                )
            }
        }

        composeTestRule
            .onNodeWithText("Your dashboard session expired. These names are from the last read.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("This profile has no API endpoint. Choose another profile.")
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("Connect").assertIsEnabled()
    }

    private fun discoveryState(
        discovery: GatewayDiscoveryUiState,
        profileName: String = "",
        errorCategory: EntryErrorCategory? = null,
    ): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
            bearerCredential = "synthetic-token",
            profileName = profileName,
            gatewayDiscovery = discovery,
            errorCategory = errorCategory,
        )

    private fun availableDiscovery(
        profiles: List<String> = listOf("default", "records-dev"),
    ): GatewayDiscoveryUiState.Available =
        GatewayDiscoveryUiState.Available(
            dashboardOrigin = "https://gateway.example",
            installId = "synthetic-install-1",
            version = "1.2.3",
            gatewayMode = DashboardGatewayMode.MULTIPLEX,
            profiles = profiles,
        )

    private fun richDashboardState(
        auth: DashboardAuthUiState,
        profileName: String = "",
    ): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
            bearerCredential = "synthetic-token",
            profileName = profileName,
            gatewayDiscovery =
                GatewayDiscoveryUiState.Available(
                    dashboardOrigin = "https://gateway.example",
                    installId = "synthetic-install-1",
                    version = "1.2.3",
                    gatewayMode = DashboardGatewayMode.MULTIPLEX,
                    profiles = listOf("hermes-agent", "records-dev", "background-sync"),
                    authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                ),
            dashboardAuth = auth,
        )

    private fun richProfiles(): List<DashboardProfile> =
        listOf(
            DashboardProfile(
                name = "hermes-agent",
                isDefault = true,
                model = "claude-sonnet",
                provider = "anthropic",
                gatewayRunning = true,
                description = "Main assistant profile",
                displayName = "Hermes Agent",
            ),
            DashboardProfile(
                name = "records-dev",
                model = "claude-sonnet",
                gatewayRunning = true,
                displayName = "Records Dev",
            ),
            DashboardProfile(
                name = "background-sync",
                gatewayRunning = false,
                description = "Keeps the records in sync.",
                displayName = "Background Sync",
            ),
        )
}
