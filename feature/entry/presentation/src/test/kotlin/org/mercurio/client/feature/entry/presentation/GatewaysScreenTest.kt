package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GatewaysScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun the_gateways_list_marks_the_active_gateway_once_and_offers_use_on_the_other() {
        val defaultId = ConnectionId.forConnection("https://gateway.example", "default")
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        gatewaysState(
                            savedGateways =
                                listOf(
                                    savedGateway("default", defaultId, isActive = true),
                                    savedGateway("beta", betaId, isActive = false),
                                ),
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Gateways").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("gateway.example").assertCountEquals(2)
        composeTestRule.onNodeWithContentDescription("Active gateway").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ use ]").assertHasClickAction().performClick()
        composeTestRule.onNodeWithText("Add gateway").assertIsDisplayed()

        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.UseGatewayClicked(betaId)), events)
    }

    @Test
    fun tapping_a_gateway_row_opens_its_detail() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        gatewaysState(
                            savedGateways = listOf(savedGateway("beta", betaId, isActive = false)),
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("beta").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaId)), events)
    }

    @Test
    fun the_gateways_list_empty_state_states_what_is_missing_and_offers_add_gateway() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = gatewaysState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithText("No gateways").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Add your Gateway’s address and its credential. You can add more gateways later.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Add gateway").assertHasClickAction().performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.AddGatewayClicked), events)
    }

    @Test
    fun the_gateways_list_pinned_add_gateway_opens_the_add_form() {
        val defaultId = ConnectionId.forConnection("https://gateway.example", "default")
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        gatewaysState(
                            savedGateways = listOf(savedGateway("default", defaultId, isActive = true)),
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Add gateway").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.AddGatewayClicked), events)
    }

    @Test
    fun the_active_unreachable_gateway_keeps_its_row_and_states_no_answer() {
        val defaultId = ConnectionId.forConnection("https://gateway.example", "default")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        gatewaysState(
                            savedGateways = listOf(savedGateway("default", defaultId, isActive = true)),
                        ).copy(errorCategory = EntryErrorCategory.GATEWAY_REQUEST_FAILED),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("default").assertIsDisplayed()
        composeTestRule.onNodeWithText("gateway.example · no answer").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Active gateway").assertIsDisplayed()
    }

    @Test
    fun the_gateways_list_back_returns_to_settings() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = gatewaysState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.CloseGatewaysClicked), events)
    }

    @Test
    fun the_gateway_detail_shows_the_read_only_facts_and_its_actions() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = detailState(detail("beta", betaId).copy(isActive = true)),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Gateway").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("beta").assertCountEquals(2)
        composeTestRule
            .onNodeWithText("This phone uses this gateway until you choose another one.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Verified").assertIsDisplayed()
        composeTestRule.onNodeWithText("09:41 · sessions, streaming and models").assertIsDisplayed()
        composeTestRule.onNodeWithText("Address").assertIsDisplayed()
        composeTestRule.onNodeWithText("https://gateway.example").assertIsDisplayed()
        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("Machine label").assertIsDisplayed()
        composeTestRule.onNodeWithText("gateway.example").assertIsDisplayed()
        composeTestRule.onNodeWithText("Credential").assertIsDisplayed()
        composeTestRule.onNodeWithText("Last verified").assertIsDisplayed()
        composeTestRule.onNodeWithText("09:41").assertIsDisplayed()
        composeTestRule.onNodeWithText("Change values").assertHasClickAction().performClick()
        composeTestRule.onNodeWithText("Remove gateway").assertHasClickAction().performClick()

        assertEquals(
            listOf(
                GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked,
                GatewayUiEvent.Detail.GatewayDetailRemoveClicked,
            ),
            events,
        )
    }

    @Test
    fun the_gateway_detail_credential_can_be_revealed_and_hidden_in_place() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = detailState(detail("beta", betaId)),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("synthetic-token").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Show credential").performClick()
        composeTestRule.onNodeWithText("synthetic-token").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Hide credential").performClick()
        composeTestRule.onNodeWithText("synthetic-token").assertDoesNotExist()
    }

    @Test
    fun the_gateway_detail_unreachable_state_keeps_the_record_and_names_the_reason() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = detailState(detail("beta", betaId).copy(isUnreachable = true)),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Not verified").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("No answer from the Gateway. The record is unchanged; check the address or the network.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Change values").assertIsDisplayed()
        composeTestRule.onNodeWithText("Remove gateway").assertIsDisplayed()
    }

    @Test
    fun the_gateway_detail_edit_form_edits_the_label_and_credential_and_routes_save_and_cancel() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        val events = mutableListOf<EntryUiEvent>()
        val initial =
            detailState(
                detail("beta", betaId, machineLabel = "", credential = "")
                    .copy(isActive = true, isEditing = true),
            )
        composeTestRule.setContent {
            var current by remember { mutableStateOf(initial) }
            HermesTheme {
                EntryScreen(
                    state = current,
                    onEvent = { event ->
                        events += event
                        current = reduceEditEvent(current, event)
                    },
                )
            }
        }

        composeTestRule
            .onNodeWithText(
                "The label and the credential can change. The profile and the address stay; " +
                    "add another gateway for either.",
            )
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Your name for this computer.").assertIsDisplayed()
        composeTestRule.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextInput("mac-mini")
        composeTestRule.onAllNodes(hasSetTextAction())[1].performTextInput("new-token")
        composeTestRule.onNodeWithText("Verify and save").assertHasClickAction().performClick()
        composeTestRule.onNodeWithText("Cancel").performClick()

        assertEquals(
            listOf(
                GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged("mac-mini"),
                GatewayUiEvent.Detail.GatewayDetailCredentialChanged("new-token"),
                GatewayUiEvent.Detail.GatewayDetailSaveClicked,
                GatewayUiEvent.Detail.GatewayDetailCancelEditClicked,
            ),
            events,
        )
    }

    @Test
    fun the_gateway_detail_edit_form_disables_save_without_a_credential_and_shows_a_rejected_key() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        detailState(
                            detail("beta", betaId, credential = "")
                                .copy(
                                    isEditing = true,
                                    errorCategory = EntryErrorCategory.AUTHENTICATION_FAILED,
                                ),
                        ),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Verify and save").assertIsNotEnabled()
        composeTestRule
            .onNodeWithText("The Gateway rejected this credential. Check for a copy error, or get a new one.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Not verified").assertIsDisplayed()
    }

    @Test
    fun the_gateway_detail_save_failure_shows_the_storage_banner() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        detailState(
                            detail("beta", betaId)
                                .copy(
                                    isEditing = true,
                                    errorCategory = EntryErrorCategory.CREDENTIAL_STORAGE_FAILED,
                                ),
                        ),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("The phone would not save the credential. Try again.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Verify and save").assertHasClickAction()
    }

    @Test
    fun the_remove_gateway_confirmation_names_what_leaves_the_phone_and_its_actions() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        detailState(
                            detail("beta", betaId).copy(isRemoveConfirmationOpen = true),
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Remove this gateway?").assertIsDisplayed()
        composeTestRule
            .onNodeWithText(
                "The address, the profile and the credential are deleted from this phone. " +
                    "Your sessions stay on the Gateway.",
            )
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Detail.CancelRemoveGatewayClicked), events)

        events.clear()
        composeTestRule.onNodeWithText("Remove").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked), events)
    }

    @Test
    fun the_add_gateway_form_offers_the_optional_profile_and_machine_label_with_registering_events() {
        val events = mutableListOf<EntryUiEvent>()
        val initial =
            EntryUiState(
                title = UiText.Resource(R.string.entry_title_verify_new),
                supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
                actionLabel = UiText.Resource(R.string.entry_action_verify),
                isSettingsOpen = true,
                gatewayRoute = GatewayRoute.Add,
                connectionSetupRequested = true,
                endpoint = "https://gateway.example",
            )
        composeTestRule.setContent {
            var current by remember { mutableStateOf(initial) }
            HermesTheme {
                EntryScreen(
                    state = current,
                    onEvent = { event ->
                        events += event
                        current = reduceEditEvent(current, event)
                    },
                )
            }
        }

        composeTestRule.onNodeWithText("Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("Leave blank to use the default profile.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Machine label").assertIsDisplayed()
        composeTestRule.onNodeWithText("Leave blank to use the address.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Gateway credential", substring = true).assertIsDisplayed()
        composeTestRule.onAllNodes(hasSetTextAction())[2].performTextInput("beta")
        composeTestRule.onAllNodes(hasSetTextAction())[3].performTextInput("mac-mini")
        composeTestRule.onNodeWithText("Connect").assertIsNotEnabled()

        assertEquals(
            listOf(
                GatewayUiEvent.AddForm.GatewayProfileChanged("beta"),
                GatewayUiEvent.AddForm.GatewayMachineLabelChanged("mac-mini"),
            ),
            events,
        )
    }

    @Test
    fun the_add_gateway_form_places_the_primary_fields_before_the_optional_ones() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = addFormState(), onEvent = {})
            }
        }

        val address = composeTestRule.onNodeWithText("Gateway address", substring = true)
        val credential = composeTestRule.onNodeWithText("Gateway credential", substring = true)
        val profile = composeTestRule.onNodeWithText("Profile")
        val connect = composeTestRule.onNodeWithText("Connect")
        address.assertIsDisplayed()
        credential.assertIsDisplayed()
        profile.assertIsDisplayed()
        connect.assertIsDisplayed()

        val addressTop = address.getUnclippedBoundsInRoot().top
        val credentialTop = credential.getUnclippedBoundsInRoot().top
        val profileTop = profile.getUnclippedBoundsInRoot().top
        val connectTop = connect.getUnclippedBoundsInRoot().top
        assertTrue(addressTop < credentialTop)
        assertTrue(credentialTop < profileTop)
        assertTrue(profileTop < connectTop)
    }

    @Test
    @Config(qualifiers = "w411dp-h460dp")
    fun the_add_gateway_form_keeps_the_primary_fields_and_connect_visible_on_a_short_viewport() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = addFormState(), onEvent = {})
            }
        }

        val address = composeTestRule.onNodeWithText("Gateway address", substring = true)
        val credential = composeTestRule.onNodeWithText("Gateway credential", substring = true)
        val connect = composeTestRule.onNodeWithText("Connect")
        address.assertIsDisplayed()
        credential.assertIsDisplayed()
        connect.assertIsDisplayed()

        val credentialBounds = credential.fetchSemanticsNode().boundsInRoot
        val connectBounds = connect.fetchSemanticsNode().boundsInRoot
        assertTrue(credentialBounds.top < connectBounds.top)
        assertTrue(credentialBounds.bottom <= connectBounds.top)
    }

    @Test
    fun the_add_gateway_form_back_returns_to_the_gateways_list() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        EntryUiState(
                            title = UiText.Resource(R.string.entry_title_verify_new),
                            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
                            actionLabel = UiText.Resource(R.string.entry_action_verify),
                            isSettingsOpen = true,
                            gatewayRoute = GatewayRoute.Add,
                            connectionSetupRequested = true,
                        ),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf<EntryUiEvent>(GatewayUiEvent.Navigation.CloseGatewayAddClicked), events)
    }

    @Test
    fun the_gateway_screens_stay_readable_at_double_the_font_scale() {
        val defaultId = ConnectionId.forConnection("https://gateway.example", "default")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                HermesTheme {
                    EntryScreen(
                        state =
                            gatewaysState(
                                savedGateways = listOf(savedGateway("default", defaultId, isActive = true)),
                            ),
                        onEvent = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Gateways").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ use ]").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Active gateway").assertIsDisplayed()
    }

    @Test
    fun the_gateway_detail_never_verified_fact_uses_the_unverified_word() {
        val betaId = ConnectionId.forConnection("https://gateway.example", "beta")
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = detailState(detail("beta", betaId, credential = "").copy(lastVerifiedLabel = null)),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText("not yet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not saved").assertIsDisplayed()
    }

    private fun reduceEditEvent(
        state: EntryUiState,
        event: EntryUiEvent,
    ): EntryUiState =
        when {
            event is GatewayUiEvent.AddForm.GatewayProfileChanged -> state.copy(profileName = event.value)
            event is GatewayUiEvent.AddForm.GatewayMachineLabelChanged -> state.copy(machineLabel = event.value)
            event is GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged ->
                state.copy(gatewayDetail = state.gatewayDetail?.copy(machineLabel = event.value))
            event is GatewayUiEvent.Detail.GatewayDetailCredentialChanged ->
                state.copy(gatewayDetail = state.gatewayDetail?.copy(credential = event.value))
            else -> state
        }

    private fun gatewaysState(savedGateways: List<SavedGatewayUiState> = emptyList()): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Value(""),
            actionLabel = UiText.Value(""),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.List,
            savedGateways = savedGateways,
        )

    private fun addFormState(): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
        )

    private fun detailState(detail: GatewayDetailUiState): EntryUiState =
        gatewaysState().copy(
            gatewayRoute = GatewayRoute.Detail(detail.connectionId),
            gatewayDetail = detail,
            savedGateways =
                listOf(
                    SavedGatewayUiState(
                        id = detail.connectionId,
                        profileName = detail.profileName,
                        machineLabel = detail.machineLabel,
                        apiOrigin = detail.apiOrigin,
                        isActive = detail.isActive,
                    ),
                ),
        )

    private fun savedGateway(
        profileName: String,
        id: ConnectionId,
        isActive: Boolean,
    ): SavedGatewayUiState =
        SavedGatewayUiState(
            id = id,
            profileName = profileName,
            machineLabel = "gateway.example",
            apiOrigin = "https://gateway.example",
            isActive = isActive,
            lastVerifiedAtMillis = VERIFIED_AT_MILLIS,
        )

    private fun detail(
        profileName: String,
        id: ConnectionId,
        machineLabel: String = "gateway.example",
        credential: String = "synthetic-token",
    ): GatewayDetailUiState =
        GatewayDetailUiState(
            connectionId = id,
            profileName = profileName,
            apiOrigin = "https://gateway.example",
            machineLabel = machineLabel,
            credential = credential,
            lastVerifiedLabel = "09:41",
            isActive = false,
            isEditing = false,
            errorCategory = null,
            isRemoveConfirmationOpen = false,
            isUnreachable = false,
        )

    private companion object {
        const val VERIFIED_AT_MILLIS = 1_000L
    }
}
