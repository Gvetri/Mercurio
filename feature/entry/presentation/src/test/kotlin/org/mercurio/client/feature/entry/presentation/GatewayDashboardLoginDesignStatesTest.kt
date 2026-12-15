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
class GatewayDashboardLoginDesignStatesTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val roborazziRule = RoborazziRule()

    @Test
    fun gateway_dashboard_01_signed_out_light() =
        capture(dashboardState(DashboardAuthUiState.SignedOut), SIGN_IN_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_dashboard_01_signed_out_dark() =
        capture(dashboardState(DashboardAuthUiState.SignedOut), SIGN_IN_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_dashboard_01_signed_out_200_light() =
        capture(dashboardState(DashboardAuthUiState.SignedOut), SIGN_IN_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_dashboard_01_signed_out_200_dark() =
        capture(dashboardState(DashboardAuthUiState.SignedOut), SIGN_IN_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_dashboard_02_waiting_light() =
        capture(dashboardState(DashboardAuthUiState.WaitingForBrowser), WAITING_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_dashboard_02_waiting_dark() =
        capture(dashboardState(DashboardAuthUiState.WaitingForBrowser), WAITING_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_dashboard_02_waiting_200_light() =
        capture(dashboardState(DashboardAuthUiState.WaitingForBrowser), WAITING_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_dashboard_02_waiting_200_dark() =
        capture(
            dashboardState(DashboardAuthUiState.WaitingForBrowser),
            WAITING_TARGET.copy(dark = true, fontScale = 2f),
        )

    @Test
    fun gateway_dashboard_03_failed_light() = capture(dashboardState(DashboardAuthUiState.Failed), FAILED_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_dashboard_03_failed_dark() =
        capture(dashboardState(DashboardAuthUiState.Failed), FAILED_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_dashboard_03_failed_200_light() =
        capture(dashboardState(DashboardAuthUiState.Failed), FAILED_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_dashboard_03_failed_200_dark() =
        capture(dashboardState(DashboardAuthUiState.Failed), FAILED_TARGET.copy(dark = true, fontScale = 2f))

    @Test
    fun gateway_dashboard_04_expired_light() =
        capture(dashboardState(DashboardAuthUiState.Expired(lastReadProfiles())), EXPIRED_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_dashboard_04_expired_dark() =
        capture(dashboardState(DashboardAuthUiState.Expired(lastReadProfiles())), EXPIRED_TARGET.copy(dark = true))

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_dashboard_04_expired_200_light() =
        capture(dashboardState(DashboardAuthUiState.Expired(lastReadProfiles())), EXPIRED_TARGET.copy(fontScale = 2f))

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_dashboard_04_expired_200_dark() =
        capture(
            dashboardState(DashboardAuthUiState.Expired(lastReadProfiles())),
            EXPIRED_TARGET.copy(dark = true, fontScale = 2f),
        )

    @Test
    fun gateway_dashboard_05_signed_in_light() =
        capture(dashboardState(DashboardAuthUiState.SignedIn(lastReadProfiles())), SIGN_OUT_TARGET)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_dashboard_05_signed_in_dark() =
        capture(
            dashboardState(DashboardAuthUiState.SignedIn(lastReadProfiles())),
            SIGN_OUT_TARGET.copy(dark = true),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight")
    fun gateway_dashboard_05_signed_in_200_light() =
        capture(
            dashboardState(DashboardAuthUiState.SignedIn(lastReadProfiles())),
            SIGN_OUT_TARGET.copy(fontScale = 2f),
        )

    @Test
    @Config(qualifiers = "w360dp-h640dp-night")
    fun gateway_dashboard_05_signed_in_200_dark() =
        capture(
            dashboardState(DashboardAuthUiState.SignedIn(lastReadProfiles())),
            SIGN_OUT_TARGET.copy(dark = true, fontScale = 2f),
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
            composeTestRule.onNodeWithText(target.text, substring = !target.exact).performScrollTo()
        }
        composeTestRule.waitForIdle()
        captureScreenRoboImage()
    }

    private fun dashboardState(auth: DashboardAuthUiState): EntryUiState =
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
                    profiles = listOf("default", "records-dev", "background-sync"),
                    authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                ),
            dashboardAuth = auth,
        )

    private fun lastReadProfiles(): List<DashboardProfile> =
        listOf(
            DashboardProfile(name = "default", isDefault = true, gatewayRunning = true, displayName = "Default"),
            DashboardProfile(name = "records-dev", gatewayRunning = true, displayName = "Records Dev"),
            DashboardProfile(name = "background-sync", gatewayRunning = false, displayName = "Background Sync"),
        )

    private data class CaptureTarget(
        val text: String,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
        val byDescription: Boolean = false,
        val exact: Boolean = false,
    )

    private companion object {
        val SIGN_IN_TARGET = CaptureTarget(text = "Sign in", exact = true)
        val WAITING_TARGET = CaptureTarget(text = "Finish the sign-in in the browser")
        val FAILED_TARGET = CaptureTarget(text = "The sign-in did not finish")
        val EXPIRED_TARGET = CaptureTarget(text = "Your dashboard session expired")
        val SIGN_OUT_TARGET = CaptureTarget(text = "Sign out of the dashboard", byDescription = true)
    }
}
