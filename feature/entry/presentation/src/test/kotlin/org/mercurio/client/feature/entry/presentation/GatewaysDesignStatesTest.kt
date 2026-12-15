package org.mercurio.client.feature.entry.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class GatewaysDesignStatesTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val roborazziRule = RoborazziRule()

    @Test
    fun gateways_01_two_gateways_light() = capture(twoGatewaysState())

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateways_01_two_gateways_dark() = capture(twoGatewaysState(), dark = true)

    @Test
    fun gateways_02_empty_light() = capture(gatewaysBaseState())

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateways_02_empty_dark() = capture(gatewaysBaseState(), dark = true)

    @Test
    fun gateways_03_active_unreachable_light() =
        capture(
            gatewaysBaseState(
                savedGateways = listOf(savedGateway("default", defaultId(), isActive = true)),
            ).copy(errorCategory = EntryErrorCategory.GATEWAY_REQUEST_FAILED),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateways_03_active_unreachable_dark() =
        capture(
            gatewaysBaseState(
                savedGateways = listOf(savedGateway("default", defaultId(), isActive = true)),
            ).copy(errorCategory = EntryErrorCategory.GATEWAY_REQUEST_FAILED),
            dark = true,
        )

    @Test
    fun gateway_detail_01_verified_light() =
        capture(detailState(detailStateFor("default", defaultId(), isActive = true, isEditing = false)))

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_detail_01_verified_dark() =
        capture(detailState(detailStateFor("default", defaultId(), isActive = true, isEditing = false)), dark = true)

    @Test
    fun gateway_detail_02_edit_light() = capture(detailState(detailStateFor("beta", betaId(), isEditing = true)))

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_detail_02_edit_dark() =
        capture(detailState(detailStateFor("beta", betaId(), isEditing = true)), dark = true)

    @Test
    fun gateway_detail_03_remove_confirmation_light() =
        capture(
            detailState(detailStateFor("beta", betaId()).copy(isRemoveConfirmationOpen = true)),
            dialog = true,
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_detail_03_remove_confirmation_dark() =
        capture(
            detailState(detailStateFor("beta", betaId()).copy(isRemoveConfirmationOpen = true)),
            dark = true,
            dialog = true,
        )

    @Test
    fun gateway_detail_04_save_failed_light() =
        capture(
            detailState(
                detailStateFor("beta", betaId(), isEditing = true)
                    .copy(errorCategory = EntryErrorCategory.AUTHENTICATION_FAILED),
            ),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_detail_04_save_failed_dark() =
        capture(
            detailState(
                detailStateFor("beta", betaId(), isEditing = true)
                    .copy(errorCategory = EntryErrorCategory.AUTHENTICATION_FAILED),
            ),
            dark = true,
        )

    @Test
    fun gateway_add_01_profile_field_light() = capture(addWithProfileState())

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun gateway_add_01_profile_field_dark() = capture(addWithProfileState(), dark = true)

    private fun capture(
        state: EntryUiState,
        dark: Boolean = false,
        dialog: Boolean = false,
    ) {
        composeTestRule.activity.actionBar?.hide()
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                HermesTheme(darkTheme = dark) {
                    EntryScreen(state = state, onEvent = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        if (dialog) {
            composeTestRule.onNode(isDialog()).captureRoboImage()
        } else {
            captureScreenRoboImage()
        }
    }

    private fun gatewaysBaseState(savedGateways: List<SavedGatewayUiState> = emptyList()): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Value(""),
            actionLabel = UiText.Value(""),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.List,
            savedGateways = savedGateways,
        )

    private fun twoGatewaysState(): EntryUiState =
        gatewaysBaseState(
            savedGateways =
                listOf(
                    savedGateway("hermes-agent", defaultId(), isActive = true),
                    savedGateway("records-dev", betaId(), isActive = false),
                ),
        )

    private fun detailState(detail: GatewayDetailUiState): EntryUiState =
        gatewaysBaseState(
            savedGateways =
                listOf(
                    savedGateway(
                        profileName = detail.profileName,
                        id = detail.connectionId,
                        isActive = detail.isActive,
                    ),
                ),
        ).copy(
            gatewayRoute = GatewayRoute.Detail(detail.connectionId),
            gatewayDetail = detail,
        )

    private fun detailStateFor(
        profileName: String,
        id: ConnectionId,
        isActive: Boolean = false,
        isEditing: Boolean = false,
    ): GatewayDetailUiState =
        GatewayDetailUiState(
            connectionId = id,
            profileName = profileName,
            apiOrigin = "https://gateway.example.com",
            machineLabel = "mac-mini",
            credential = "synthetic-token",
            lastVerifiedLabel = "09:41",
            isActive = isActive,
            isEditing = isEditing,
            errorCategory = null,
            isRemoveConfirmationOpen = false,
        )

    private fun addWithProfileState(): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example.com",
            profileName = "beta",
            machineLabel = "mac-mini",
            bearerCredential = "synthetic-token",
        )

    private fun savedGateway(
        profileName: String,
        id: ConnectionId,
        isActive: Boolean,
    ): SavedGatewayUiState =
        SavedGatewayUiState(
            id = id,
            profileName = profileName,
            machineLabel = "mac-mini",
            apiOrigin = "https://gateway.example.com",
            isActive = isActive,
            lastVerifiedAtMillis = 1_000L,
        )

    private fun defaultId(): ConnectionId = ConnectionId.forConnection("https://gateway.example.com", "default")

    private fun betaId(): ConnectionId = ConnectionId.forConnection("https://gateway.example.com", "beta")
}
