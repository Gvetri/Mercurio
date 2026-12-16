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
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class GatewayRichProfileListDesignStatesTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val roborazziRule = RoborazziRule()

    @Test
    fun gateway_profiles_01_s22_rich_list_light() = capture(richListState(), RICH_LIST_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_01_s22_rich_list_dark() = capture(richListState(), RICH_LIST_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_01_s22_rich_list_200_light() = capture(richListState(), RICH_LIST_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_01_s22_rich_list_200_dark() =
        capture(richListState(), RICH_LIST_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_profiles_02_s24_no_endpoint_row_light() = capture(noEndpointRowState(), NO_ENDPOINT_ROW_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_02_s24_no_endpoint_row_dark() =
        capture(noEndpointRowState(), NO_ENDPOINT_ROW_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_02_s24_no_endpoint_row_200_light() =
        capture(noEndpointRowState(), NO_ENDPOINT_ROW_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_02_s24_no_endpoint_row_200_dark() =
        capture(noEndpointRowState(), NO_ENDPOINT_ROW_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_profiles_03_s29_expired_list_light() = capture(expiredListState(), EXPIRED_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_03_s29_expired_list_dark() = capture(expiredListState(), EXPIRED_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_03_s29_expired_list_200_light() =
        capture(expiredListState(), EXPIRED_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_03_s29_expired_list_200_dark() =
        capture(expiredListState(), EXPIRED_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_profiles_04_s31_no_endpoint_targeted_light() = capture(targetedNoEndpointState(), CHOOSE_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_04_s31_no_endpoint_targeted_dark() =
        capture(targetedNoEndpointState(), CHOOSE_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_04_s31_no_endpoint_targeted_200_light() =
        capture(targetedNoEndpointState(), CHOOSE_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_04_s31_no_endpoint_targeted_200_dark() =
        capture(targetedNoEndpointState(), CHOOSE_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_profiles_05_detail_s2_signed_in_light() =
        capture(detailDashboardState(DashboardAuthUiState.SignedIn(detailProfiles())), DETAIL_SIGN_OUT_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_05_detail_s2_signed_in_dark() =
        capture(
            detailDashboardState(DashboardAuthUiState.SignedIn(detailProfiles())),
            DETAIL_SIGN_OUT_TARGET.copy(dark = true),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_05_detail_s2_signed_in_200_light() =
        capture(
            detailDashboardState(DashboardAuthUiState.SignedIn(detailProfiles())),
            DETAIL_SIGN_OUT_TARGET.copy(fontScale = 2f),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_05_detail_s2_signed_in_200_dark() =
        capture(
            detailDashboardState(DashboardAuthUiState.SignedIn(detailProfiles())),
            DETAIL_SIGN_OUT_TARGET.copy(dark = true, fontScale = 2f),
        )

    @Test
    fun gateway_profiles_06_detail_s6_expired_light() =
        capture(detailDashboardState(DashboardAuthUiState.Expired(detailProfiles())), DETAIL_EXPIRED_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_profiles_06_detail_s6_expired_dark() =
        capture(
            detailDashboardState(DashboardAuthUiState.Expired(detailProfiles())),
            DETAIL_EXPIRED_TARGET.copy(dark = true),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_profiles_06_detail_s6_expired_200_light() =
        capture(
            detailDashboardState(DashboardAuthUiState.Expired(detailProfiles())),
            DETAIL_EXPIRED_TARGET.copy(fontScale = 2f),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_profiles_06_detail_s6_expired_200_dark() =
        capture(
            detailDashboardState(DashboardAuthUiState.Expired(detailProfiles())),
            DETAIL_EXPIRED_TARGET.copy(dark = true, fontScale = 2f),
        )

    private fun capture(
        state: EntryUiState,
        target: CaptureTarget,
    ) {
        composeTestRule.activity.actionBar?.hide()
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, target.fontScale)) {
                HermesTheme(darkTheme = target.dark) {
                    EntryScreen(state = state, onEvent = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        if (target.byDescription) {
            composeTestRule.onNodeWithContentDescription(target.text).performScrollTo()
        } else {
            composeTestRule.onNodeWithText(target.text, substring = true).performScrollTo()
        }
        composeTestRule.waitForIdle()
        captureScreenRoboImage()
    }

    private fun richListState(): EntryUiState = addState(DashboardAuthUiState.SignedIn(richProfiles()), "hermes-agent")

    private fun noEndpointRowState(): EntryUiState =
        addState(
            auth = DashboardAuthUiState.SignedIn(richProfiles().filter { profile -> profile.name != "records-dev" }),
            profileName = "hermes-agent",
            bearerCredential = "",
        )

    private fun expiredListState(): EntryUiState =
        addState(DashboardAuthUiState.Expired(richProfiles()), "hermes-agent")

    private fun targetedNoEndpointState(): EntryUiState =
        addState(DashboardAuthUiState.SignedIn(richProfiles()), "background-sync")

    private fun addState(
        auth: DashboardAuthUiState,
        profileName: String,
        bearerCredential: String = "synthetic-token",
    ): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
            bearerCredential = bearerCredential,
            profileName = profileName,
            gatewayDiscovery =
                GatewayDiscoveryUiState.Available(
                    dashboardOrigin = "https://gateway.example",
                    installId = "synthetic-install-1",
                    version = "1.2.3",
                    gatewayMode = DashboardGatewayMode.MULTIPLEX,
                    profiles = listOf("hermes-agent", "records-dev", "background-sync"),
                    gatewayRunning = true,
                    authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                ),
            dashboardAuth = auth,
        )

    private fun detailDashboardState(auth: DashboardAuthUiState): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Resource(R.string.entry_supporting_connected),
            actionLabel = UiText.Resource(R.string.entry_action_connected),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Detail(DETAIL_CONNECTION_ID),
            savedGateways =
                listOf(
                    SavedGatewayUiState(
                        id = DETAIL_CONNECTION_ID,
                        profileName = "hermes-agent",
                        machineLabel = "mac-mini",
                        apiOrigin = "https://gateway.example.com",
                        isActive = true,
                        lastVerifiedAtMillis = 1_000L,
                    ),
                ),
            gatewayDetail =
                GatewayDetailUiState(
                    connectionId = DETAIL_CONNECTION_ID,
                    profileName = "hermes-agent",
                    apiOrigin = "https://gateway.example.com",
                    machineLabel = "mac-mini",
                    credential = "synthetic-token",
                    lastVerifiedLabel = "09:41",
                    isActive = true,
                    dashboardAuth = auth,
                    dashboardGatewayMode = DashboardGatewayMode.MULTIPLEX,
                    dashboardGatewayRunning = true,
                ),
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

    private fun detailProfiles(): List<DashboardProfile> = richProfiles()

    private data class CaptureTarget(
        val text: String,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
        val byDescription: Boolean = false,
    )

    private companion object {
        val RICH_LIST_TARGET = CaptureTarget(text = "Keeps the records in sync.")
        val NO_ENDPOINT_ROW_TARGET = CaptureTarget(text = "Keeps the records in sync.")
        val EXPIRED_TARGET = CaptureTarget(text = "Your dashboard session expired. These names are from the last read.")
        val CHOOSE_TARGET = CaptureTarget(text = "Choose another profile", byDescription = true)
        val DETAIL_SIGN_OUT_TARGET = CaptureTarget(text = "Sign out of the dashboard", byDescription = true)
        val DETAIL_EXPIRED_TARGET =
            CaptureTarget(text = "Your dashboard session expired. The profile data above is from the last read.")
        val DETAIL_CONNECTION_ID = ConnectionId.forConnection("https://gateway.example.com", "hermes-agent")
    }
}
