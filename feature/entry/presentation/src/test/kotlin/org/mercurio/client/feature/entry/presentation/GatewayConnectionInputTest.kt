package org.mercurio.client.feature.entry.presentation

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GatewayConnectionInputTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun credential_requests_a_password_keyboard_without_correction_or_capitalization() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = setupState(), onEvent = {})
            }
        }
        composeTestRule.onNodeWithText("Gateway credential", substring = true).performClick()
        composeTestRule.waitForIdle()

        val info = currentEditorInfo()

        assertEquals(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            info.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION),
        )
        assertEquals(0, info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        assertEquals(
            0,
            info.inputType and
                (
                    InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                        InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                ),
        )
    }

    @Test
    fun showing_and_hiding_the_credential_preserves_its_value_and_password_keyboard() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = setupState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithText("Gateway credential", substring = true)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        composeTestRule.onNodeWithContentDescription("Show credential").performClick()
        composeTestRule.onNodeWithText("Gateway credential", substring = true)
            .assertTextContains("synthetic-token")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Password))
            .performClick()
        val info = currentEditorInfo()
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, info.inputType and InputType.TYPE_MASK_VARIATION)
        composeTestRule.onNodeWithContentDescription("Hide credential").performClick()
        composeTestRule.onNodeWithText("Gateway credential", substring = true)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        assertTrue(events.isEmpty())
    }

    @Test
    fun an_unverified_address_does_not_offer_connection_removal() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = setupState(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("[ manage ]").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Connection actions").assertDoesNotExist()
    }

    @Test
    fun a_saved_connection_can_be_removed_before_reverification() {
        val holder =
            EntryStateHolder(
                EntryState(isGatewayConnectionConfigured = true, configuredEndpoint = "https://gateway.example"),
            )
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = holder.uiState.value, onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithContentDescription("Connection actions").performClick()
        composeTestRule.onNodeWithText("Remove connection").performClick()
        assertEquals(listOf(EntryUiEvent.RemoveGatewayConnectionClicked), events)
        holder.close()
    }

    @Test
    fun setup_has_a_bar_heading_a_form_heading_and_an_https_address_example() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = setupState().copy(endpoint = ""), onEvent = {})
            }
        }

        composeTestRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertCountEquals(2)
        composeTestRule.onNodeWithText("Address only. https:// is already added.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h480dp")
    fun verification_and_recovery_scroll_into_view_at_large_font_scale() {
        val state = mutableStateOf(setupState())
        val windowHeight = composeTestRule.activity.window.decorView.height
        val imeInset = windowHeight / 2
        val insets =
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeInset))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
        composeTestRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    HermesTheme {
                        EntryScreen(state = state.value, onEvent = {})
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("Gateway credential", substring = true).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        fun assertAboveKeyboard(text: String) {
            val action = composeTestRule.onNodeWithText(text).assertIsDisplayed()
            val bottom = action.fetchSemanticsNode().boundsInWindow.bottom
            assertTrue("$text must be above the keyboard (bottom=$bottom)", bottom <= windowHeight - imeInset + 1f)
        }

        assertAboveKeyboard("Connect")
        composeTestRule.runOnIdle {
            state.value = state.value.copy(errorCategory = EntryErrorCategory.GATEWAY_REQUEST_FAILED)
        }
        composeTestRule.onNodeWithText("[ try again ]").performScrollTo()
        assertAboveKeyboard("[ try again ]")
        composeTestRule.onNodeWithText(copy(R.string.gateway_error_network)).performScrollTo()
        assertAboveKeyboard(copy(R.string.gateway_error_network))
    }

    @Test
    fun address_next_moves_to_the_credential_and_the_optional_fields_move_to_the_label_without_verifying() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = setupState(), onEvent = events::add)
            }
        }
        composeTestRule.onNodeWithText("Gateway address", substring = true).performClick()
        val addressInfo = currentEditorInfo()
        assertEquals(InputType.TYPE_TEXT_VARIATION_URI, addressInfo.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(EditorInfo.IME_ACTION_NEXT, addressInfo.imeOptions and EditorInfo.IME_MASK_ACTION)
        composeTestRule.onNodeWithText("Gateway address", substring = true).performImeAction()
        composeTestRule.onNodeWithText("Gateway credential", substring = true).assertIsFocused()
        val credentialInfo = currentEditorInfo()
        assertEquals(EditorInfo.IME_ACTION_DONE, credentialInfo.imeOptions and EditorInfo.IME_MASK_ACTION)
        composeTestRule.onNodeWithText("Gateway credential", substring = true).performImeAction()
        composeTestRule.onNodeWithText("Profile").performClick()
        composeTestRule.onNodeWithText("Profile").performImeAction()
        composeTestRule.onNodeWithText("Machine label").assertIsFocused()
        assertTrue(events.isEmpty())
    }

    @Test
    fun rapid_profile_typing_survives_stale_echoes_without_reordering() {
        var state by mutableStateOf(addFormState(availableDiscovery()))
        val forwarded = mutableListOf<String>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = state,
                    onEvent = { event ->
                        if (event is GatewayUiEvent.AddForm.GatewayProfileChanged) {
                            forwarded += event.value
                        }
                    },
                )
            }
        }
        val profile = composeTestRule.onAllNodes(hasSetTextAction())[2]
        profile.performTextInput("b")
        profile.performTextInput("e")
        composeTestRule.runOnIdle { state = state.copy(profileName = "b") }
        composeTestRule.waitForIdle()
        profile.performTextInput("t")
        composeTestRule.runOnIdle { state = state.copy(profileName = "be") }
        composeTestRule.waitForIdle()
        profile.performTextInput("a")
        composeTestRule.runOnIdle { state = state.copy(profileName = forwarded.last()) }
        composeTestRule.waitForIdle()

        assertEquals(listOf("b", "be", "bet", "beta"), forwarded)
        assertEquals("beta", fieldText(2))
        assertEquals("beta", state.profileName)
    }

    @Test
    fun discovered_profile_selection_and_choose_another_adopt_into_the_profile_field() {
        var state by mutableStateOf(addFormState(availableDiscovery()))
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = state,
                    onEvent = { event ->
                        events += event
                        state = state.reduceGatewayEvent(event)
                    },
                )
            }
        }

        composeTestRule.onNodeWithText("records-dev").performClick()
        composeTestRule.waitForIdle()
        assertEquals(GatewayUiEvent.Discovery.DiscoveredProfileSelected("records-dev"), events.last())
        assertEquals("records-dev", fieldText(2))

        composeTestRule.runOnIdle { state = state.copy(errorCategory = EntryErrorCategory.PROFILE_NOT_SERVED) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Choose another profile").performClick()
        composeTestRule.waitForIdle()
        assertEquals(GatewayUiEvent.Discovery.ChooseAnotherProfileClicked, events.last())
        assertEquals("", fieldText(2))
    }

    @Test
    fun rapid_machine_label_typing_survives_stale_echoes_without_reordering() {
        var state by mutableStateOf(addFormState(availableDiscovery()))
        val forwarded = mutableListOf<String>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = state,
                    onEvent = { event ->
                        if (event is GatewayUiEvent.AddForm.GatewayMachineLabelChanged) {
                            forwarded += event.value
                        }
                    },
                )
            }
        }
        val label = composeTestRule.onAllNodes(hasSetTextAction())[3]
        label.performTextInput("m")
        label.performTextInput("a")
        composeTestRule.runOnIdle { state = state.copy(machineLabel = "m") }
        composeTestRule.waitForIdle()
        label.performTextInput("c")
        composeTestRule.runOnIdle { state = state.copy(machineLabel = forwarded.last()) }
        composeTestRule.waitForIdle()

        assertEquals(listOf("m", "ma", "mac"), forwarded)
        assertEquals("mac", fieldText(3))
        assertEquals("mac", state.machineLabel)
    }

    @Test
    fun rapid_detail_form_typing_survives_stale_echoes_without_reordering() {
        var state by mutableStateOf(detailFormState())
        val labelForwarded = mutableListOf<String>()
        val credentialForwarded = mutableListOf<String>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = state,
                    onEvent = { event ->
                        if (event is GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged) {
                            labelForwarded += event.value
                        } else if (event is GatewayUiEvent.Detail.GatewayDetailCredentialChanged) {
                            credentialForwarded += event.value
                        }
                    },
                )
            }
        }
        val label = composeTestRule.onAllNodes(hasSetTextAction())[0]
        label.performTextInput("m")
        label.performTextInput("a")
        composeTestRule.runOnIdle { state = state.withDetail(machineLabel = "m") }
        composeTestRule.waitForIdle()
        label.performTextInput("c")
        composeTestRule.runOnIdle { state = state.withDetail(machineLabel = labelForwarded.last()) }
        composeTestRule.waitForIdle()
        assertEquals(listOf("m", "ma", "mac"), labelForwarded)
        assertEquals("mac", fieldText(0))

        val credential = composeTestRule.onAllNodes(hasSetTextAction())[1]
        credential.performTextInput("k")
        credential.performTextInput("e")
        composeTestRule.runOnIdle { state = state.withDetail(credential = "k") }
        composeTestRule.waitForIdle()
        credential.performTextInput("y")
        composeTestRule.runOnIdle { state = state.withDetail(credential = credentialForwarded.last()) }
        composeTestRule.waitForIdle()
        assertEquals(listOf("k", "ke", "key"), credentialForwarded)
        assertEquals("•".repeat(3), fieldText(1))
    }

    private fun EntryUiState.reduceGatewayEvent(event: EntryUiEvent): EntryUiState =
        when {
            event is GatewayUiEvent.Discovery.DiscoveredProfileSelected -> copy(profileName = event.profileName)
            event == GatewayUiEvent.Discovery.ChooseAnotherProfileClicked ->
                copy(profileName = "", errorCategory = null)
            else -> this
        }

    private fun EntryUiState.withDetail(
        machineLabel: String? = null,
        credential: String? = null,
    ): EntryUiState {
        val detail = gatewayDetail ?: return this
        return copy(
            gatewayDetail =
                detail.copy(
                    machineLabel = machineLabel ?: detail.machineLabel,
                    credential = credential ?: detail.credential,
                ),
        )
    }

    private fun fieldText(index: Int): String {
        val node = composeTestRule.onAllNodes(hasSetTextAction())[index].fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "<none>"
    }

    private fun addFormState(discovery: GatewayDiscoveryUiState): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Add,
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
            bearerCredential = "synthetic-token",
            gatewayDiscovery = discovery,
        )

    private fun detailFormState(): EntryUiState {
        val connectionId = ConnectionId.forConnection("https://gateway.example", "beta")
        return EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Value(""),
            actionLabel = UiText.Value(""),
            isConnected = true,
            isSettingsOpen = true,
            gatewayRoute = GatewayRoute.Detail(connectionId),
            gatewayDetail =
                GatewayDetailUiState(
                    connectionId = connectionId,
                    profileName = "beta",
                    apiOrigin = "https://gateway.example",
                    machineLabel = "",
                    credential = "",
                    isEditing = true,
                ),
        )
    }

    private fun availableDiscovery(): GatewayDiscoveryUiState.Available =
        GatewayDiscoveryUiState.Available(
            dashboardOrigin = "https://gateway.example",
            installId = "synthetic-install-1",
            version = "1.2.3",
            gatewayMode = DashboardGatewayMode.MULTIPLEX,
            profiles = listOf("default", "records-dev"),
        )

    private fun currentEditorInfo(): EditorInfo {
        val info = EditorInfo()
        composeTestRule.runOnUiThread {
            val editor = composeTestRule.activity.window.decorView.findInputEditor()
            assertNotNull("The focused credential must have an input editor", editor)
            assertNotNull(editor!!.onCreateInputConnection(info))
        }
        return info
    }

    private fun setupState(): EntryUiState =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_verify_new),
            supportingText = UiText.Resource(R.string.entry_supporting_enter_credentials),
            actionLabel = UiText.Resource(R.string.entry_action_verify),
            connectionSetupRequested = true,
            endpoint = "https://gateway.example",
            bearerCredential = "synthetic-token",
        )

    private fun View.findInputEditor(): View? {
        if (onCheckIsTextEditor()) return this
        return (this as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { index -> group.getChildAt(index).findInputEditor() }
        }
    }
}
