package org.mercurio.client.feature.entry.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class GatewayDiscoveryDesignStatesTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val roborazziRule = RoborazziRule()

    @Test
    fun gateway_discovery_01_unavailable_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Unavailable),
            scrollTo = RETRY_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_01_unavailable_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Unavailable),
            dark = true,
            scrollTo = RETRY_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_01_unavailable_200_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Unavailable),
            fontScale = 2f,
            scrollTo = RETRY_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_01_unavailable_200_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Unavailable),
            dark = true,
            fontScale = 2f,
            scrollTo = RETRY_DESCRIPTION,
            byDescription = true,
        )

    @Test
    fun gateway_discovery_02_loading_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Loading),
            scrollTo = LOADING_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_02_loading_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Loading),
            dark = true,
            scrollTo = LOADING_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_02_loading_200_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Loading),
            fontScale = 2f,
            scrollTo = LOADING_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_02_loading_200_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.Loading),
            dark = true,
            fontScale = 2f,
            scrollTo = LOADING_BODY_TEXT,
        )

    @Test
    fun gateway_discovery_03_profiles_light() =
        capture(
            discoveryState(availableDiscovery(), profileName = "default"),
            scrollTo = LAST_PROFILE_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_03_profiles_dark() =
        capture(
            discoveryState(availableDiscovery(), profileName = "default"),
            dark = true,
            scrollTo = LAST_PROFILE_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_03_profiles_200_light() =
        capture(
            discoveryState(availableDiscovery(), profileName = "default"),
            fontScale = 2f,
            scrollTo = LAST_PROFILE_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_03_profiles_200_dark() =
        capture(
            discoveryState(availableDiscovery(), profileName = "default"),
            dark = true,
            fontScale = 2f,
            scrollTo = LAST_PROFILE_TEXT,
        )

    @Test
    fun gateway_discovery_04_empty_profiles_light() =
        capture(
            discoveryState(availableDiscovery(profiles = emptyList())),
            scrollTo = EMPTY_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_04_empty_profiles_dark() =
        capture(
            discoveryState(availableDiscovery(profiles = emptyList())),
            dark = true,
            scrollTo = EMPTY_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_04_empty_profiles_200_light() =
        capture(
            discoveryState(availableDiscovery(profiles = emptyList())),
            fontScale = 2f,
            scrollTo = EMPTY_BODY_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_04_empty_profiles_200_dark() =
        capture(
            discoveryState(availableDiscovery(profiles = emptyList())),
            dark = true,
            fontScale = 2f,
            scrollTo = EMPTY_BODY_TEXT,
        )

    @Test
    fun gateway_discovery_05_ungated_refused_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.UngatedRefused),
            scrollTo = UNGATED_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_05_ungated_refused_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.UngatedRefused),
            dark = true,
            scrollTo = UNGATED_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_05_ungated_refused_200_light() =
        capture(
            discoveryState(GatewayDiscoveryUiState.UngatedRefused),
            fontScale = 2f,
            scrollTo = UNGATED_TEXT,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_05_ungated_refused_200_dark() =
        capture(
            discoveryState(GatewayDiscoveryUiState.UngatedRefused),
            dark = true,
            fontScale = 2f,
            scrollTo = UNGATED_TEXT,
        )

    @Test
    fun gateway_discovery_06_profile_not_served_light() =
        capture(
            discoveryState(
                availableDiscovery(),
                profileName = "hermes-agent",
                errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED,
            ),
            scrollTo = CHOOSE_ANOTHER_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_discovery_06_profile_not_served_dark() =
        capture(
            discoveryState(
                availableDiscovery(),
                profileName = "hermes-agent",
                errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED,
            ),
            dark = true,
            scrollTo = CHOOSE_ANOTHER_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_discovery_06_profile_not_served_200_light() =
        capture(
            discoveryState(
                availableDiscovery(),
                profileName = "hermes-agent",
                errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED,
            ),
            fontScale = 2f,
            scrollTo = CHOOSE_ANOTHER_DESCRIPTION,
            byDescription = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_discovery_06_profile_not_served_200_dark() =
        capture(
            discoveryState(
                availableDiscovery(),
                profileName = "hermes-agent",
                errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED,
            ),
            dark = true,
            fontScale = 2f,
            scrollTo = CHOOSE_ANOTHER_DESCRIPTION,
            byDescription = true,
        )

    private fun capture(
        state: EntryUiState,
        dark: Boolean = false,
        fontScale: Float = 1f,
        scrollTo: String,
        byDescription: Boolean = false,
    ) {
        composeTestRule.activity.actionBar?.hide()
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                HermesTheme(darkTheme = dark) {
                    EntryScreen(state = state, onEvent = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        if (byDescription) {
            composeTestRule.onNodeWithContentDescription(scrollTo).performScrollTo()
        } else {
            composeTestRule.onNodeWithText(scrollTo, substring = true).performScrollTo()
        }
        composeTestRule.waitForIdle()
        captureScreenRoboImage()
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
        profiles: List<String> = listOf("default", "records-dev", "background-sync"),
    ): GatewayDiscoveryUiState.Available =
        GatewayDiscoveryUiState.Available(
            dashboardOrigin = "https://gateway.example",
            installId = "synthetic-install-1",
            version = "1.2.3",
            gatewayMode = DashboardGatewayMode.MULTIPLEX,
            profiles = profiles,
        )

    private companion object {
        const val RETRY_DESCRIPTION = "Retry profile discovery"
        const val CHOOSE_ANOTHER_DESCRIPTION = "Choose another profile"
        const val LOADING_BODY_TEXT = "Reading the status probe"
        const val LAST_PROFILE_TEXT = "background-sync"
        const val EMPTY_BODY_TEXT = "This instance serves no profiles"
        const val UNGATED_TEXT = "This dashboard has no sign-in"
    }
}
