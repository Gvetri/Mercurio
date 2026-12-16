package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GatewayDetailProfileMetadataTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun a_signed_in_detail_shows_the_matching_profile_metadata_and_the_verified_row() {
        setContent(dashboardDetailState(DashboardAuthUiState.SignedIn(profiles())))

        composeTestRule.onNodeWithText("Display name").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Hermes Agent").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Model").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("claude-sonnet · anthropic").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Description").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Main assistant profile").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Running").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("yes").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Verified").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun an_expired_detail_keeps_the_last_read_profile_metadata() {
        setContent(dashboardDetailState(DashboardAuthUiState.Expired(profiles())))

        composeTestRule
            .onNodeWithText("Your dashboard session expired. The profile data above is from the last read.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Hermes Agent").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("claude-sonnet · anthropic").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("yes").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun stale_metadata_reporting_a_profile_running_never_overrides_a_failed_verification() {
        setContent(
            dashboardDetailState(
                auth = DashboardAuthUiState.SignedIn(profiles()),
                errorCategory = EntryErrorCategory.AUTHENTICATION_FAILED,
                isUnreachable = true,
            ),
        )

        composeTestRule.onNodeWithText("Not verified").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Hermes Agent").performScrollTo().assertIsDisplayed()
    }

    private fun setContent(state: EntryUiState) {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = state, onEvent = {})
            }
        }
    }

    private fun dashboardDetailState(
        auth: DashboardAuthUiState,
        errorCategory: EntryErrorCategory? = null,
        isUnreachable: Boolean = false,
    ): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Resource(R.string.entry_supporting_connected),
            actionLabel = UiText.Resource(R.string.entry_action_connected),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Detail(CONNECTION_ID),
            gatewayDetail =
                GatewayDetailUiState(
                    connectionId = CONNECTION_ID,
                    profileName = "hermes-agent",
                    apiOrigin = "https://gateway.example",
                    machineLabel = "gateway.example",
                    credential = "synthetic-token",
                    lastVerifiedLabel = "09:41",
                    isActive = true,
                    errorCategory = errorCategory,
                    isUnreachable = isUnreachable,
                    dashboardAuth = auth,
                ),
        )

    private fun profiles(): List<DashboardProfile> =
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
                name = "background-sync",
                gatewayRunning = false,
                displayName = "Background Sync",
            ),
        )

    private companion object {
        val CONNECTION_ID = ConnectionId.forConnection("https://gateway.example", "hermes-agent")
    }
}
