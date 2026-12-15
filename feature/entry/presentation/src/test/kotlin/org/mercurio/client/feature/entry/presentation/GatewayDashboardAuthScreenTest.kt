package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GatewayDashboardAuthScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun an_instance_without_native_pkce_renders_no_sign_in_section() {
        setContent(
            dashboardState(
                auth = DashboardAuthUiState.Hidden,
                authFlows = setOf(DashboardAuthFlow.COOKIE),
            ),
        )

        composeTestRule.onNodeWithText("Sign in to this instance").assertDoesNotExist()
        composeTestRule.onNodeWithText("Sign in").assertDoesNotExist()
        composeTestRule.onNodeWithText("PROFILES 2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun a_signed_out_instance_shows_the_sign_in_copy_and_emits_the_sign_in_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(dashboardState(auth = DashboardAuthUiState.SignedOut), events)

        composeTestRule.onNodeWithText("Sign in to this instance").performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                "The dashboard session reads display names, models and running state for every profile. " +
                    "It signs in once per instance and never replaces the profile key.",
            ).assertIsDisplayed()
        composeTestRule.onNodeWithText("Sign in").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.SignInClicked), events)
    }

    @Test
    fun a_waiting_instance_shows_the_browser_copy_and_emits_the_cancel_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(dashboardState(auth = DashboardAuthUiState.WaitingForBrowser), events)

        composeTestRule.onNodeWithText("Waiting for the browser").performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Finish the sign-in in the browser, then return to Mercurio.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Cancel the sign-in").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.CancelSignInClicked), events)
    }

    @Test
    fun a_failed_instance_shows_the_failed_copy_and_emits_the_sign_in_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(dashboardState(auth = DashboardAuthUiState.Failed), events)

        composeTestRule
            .onNodeWithText("The sign-in did not finish. No session was created on this phone.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Try the dashboard sign-in again").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.SignInClicked), events)
    }

    @Test
    fun an_expired_instance_keeps_the_last_read_names_and_emits_the_sign_in_again_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(
            dashboardState(
                auth = DashboardAuthUiState.Expired(fakeDashboardProfiles()),
                discoveryProfiles = listOf("default"),
            ),
            events,
        )

        composeTestRule
            .onNodeWithText("Your dashboard session expired. These names are from the last read.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("records-dev").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Sign in to the dashboard again").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.SignInClicked), events)
    }

    @Test
    fun a_signed_in_instance_shows_the_sign_out_action_and_emits_the_sign_out_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(dashboardState(auth = DashboardAuthUiState.SignedIn(fakeDashboardProfiles())), events)

        composeTestRule.onNodeWithContentDescription("Sign out of the dashboard").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.SignOutClicked), events)
    }

    @Test
    fun a_detail_signed_out_connection_shows_the_detail_sign_in_action_and_emits_the_detail_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(detailState(auth = DashboardAuthUiState.SignedOut), events)

        composeTestRule.onNodeWithContentDescription("Sign in to this instance").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.DetailSignInClicked), events)
    }

    @Test
    fun a_detail_expired_connection_shows_the_detail_expired_copy_and_emits_the_detail_sign_in_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(detailState(auth = DashboardAuthUiState.Expired(fakeDashboardProfiles())), events)

        composeTestRule
            .onNodeWithText("Your dashboard session expired. The profile data above is from the last read.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Sign in to the dashboard again").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.DetailSignInClicked), events)
    }

    @Test
    fun a_detail_signed_in_connection_shows_the_sign_out_action_and_emits_the_detail_event() {
        val events = mutableListOf<EntryUiEvent>()
        setContent(detailState(auth = DashboardAuthUiState.SignedIn(fakeDashboardProfiles())), events)

        composeTestRule.onNodeWithContentDescription("Sign out of the dashboard").performScrollTo().performClick()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.DashboardAuth.DetailSignOutClicked), events)
    }

    private fun setContent(
        state: EntryUiState,
        events: MutableList<EntryUiEvent> = mutableListOf(),
    ) {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = state, onEvent = events::add)
            }
        }
    }

    private fun dashboardState(
        auth: DashboardAuthUiState,
        authFlows: Set<DashboardAuthFlow> = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
        discoveryProfiles: List<String> = listOf("default", "records-dev"),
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
            profileName = "default",
            gatewayDiscovery =
                GatewayDiscoveryUiState.Available(
                    dashboardOrigin = "https://gateway.example",
                    installId = "synthetic-install-1",
                    version = "1.2.3",
                    gatewayMode = DashboardGatewayMode.MULTIPLEX,
                    profiles = discoveryProfiles,
                    authFlows = authFlows,
                ),
            dashboardAuth = auth,
        )

    private fun detailState(auth: DashboardAuthUiState): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Resource(R.string.entry_supporting_connected),
            actionLabel = UiText.Resource(R.string.entry_action_connected),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Detail(DETAIL_ID),
            gatewayDetail =
                GatewayDetailUiState(
                    connectionId = DETAIL_ID,
                    profileName = "default",
                    apiOrigin = "https://gateway.example",
                    machineLabel = "gateway.example",
                    credential = "synthetic-token",
                    isActive = true,
                    dashboardAuth = auth,
                ),
        )

    private companion object {
        val DETAIL_ID = ConnectionId.forConnection("https://gateway.example", "default")
    }
}
