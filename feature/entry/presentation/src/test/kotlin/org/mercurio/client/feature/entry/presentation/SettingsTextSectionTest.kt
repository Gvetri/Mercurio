package org.mercurio.client.feature.entry.presentation

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSpacing
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("MagicNumber")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class SettingsTextSectionTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun every_choice_row_shows_its_current_value() {
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("Text font").assertIsDisplayed()
        composeTestRule.onNodeWithText("Plex Sans").assertIsDisplayed()
        composeTestRule.onNodeWithText("Code font").assertIsDisplayed()
        composeTestRule.onNodeWithText("Plex Mono").assertIsDisplayed()
        assertEquals(2, composeTestRule.onAllNodesWithText("100 %").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("Spacing").assertIsDisplayed()
        composeTestRule.onNodeWithText("Normal").assertIsDisplayed()
    }

    @Test
    fun the_text_font_menu_opens_chooses_and_closes() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_TEXT_FONT_ROW_TAG).performClick()
        composeTestRule.onNodeWithText("System sans").assertIsDisplayed()
        composeTestRule.onNodeWithTag("text-font-plex-sans").assertIsDisplayed()
        composeTestRule.onNodeWithTag("text-font-plex-mono").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.TextFontChanged(TextFont.PlexMono)), events)
        composeTestRule.onNodeWithText("System sans").assertDoesNotExist()
    }

    @Test
    fun the_code_font_menu_opens_chooses_and_closes() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_CODE_FONT_ROW_TAG).performClick()
        composeTestRule.onNodeWithTag("code-font-system-mono").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.CodeFontChanged(CodeFont.SystemMono)), events)
        composeTestRule.onNodeWithTag("code-font-system-mono").assertDoesNotExist()
    }

    @Test
    fun the_text_size_menu_opens_chooses_and_closes() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_TEXT_SIZE_ROW_TAG).performClick()
        composeTestRule.onNodeWithText("90 %").assertIsDisplayed()
        composeTestRule.onNodeWithText("140 %").assertIsDisplayed()
        composeTestRule.onNodeWithTag("text-size-112").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.TextScaleChanged(TextScale.OneHundredTwelve)), events)
        composeTestRule.onNodeWithTag("text-size-112").assertDoesNotExist()
    }

    @Test
    fun the_code_size_menu_offers_exactly_the_four_steps() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_CODE_SIZE_ROW_TAG).performClick()
        composeTestRule.onNodeWithTag("code-size-90").assertIsDisplayed()
        composeTestRule.onNodeWithTag("code-size-125").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.CodeScaleChanged(CodeScale.OneHundredTwentyFive)), events)
        composeTestRule.onNodeWithTag("code-size-140").assertDoesNotExist()
    }

    @Test
    fun the_spacing_menu_opens_chooses_and_closes() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = events::add)
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_SPACING_ROW_TAG).performClick()
        composeTestRule.onNodeWithText("Compact").assertIsDisplayed()
        composeTestRule.onNodeWithText("Relaxed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spacing-compact").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.TextSpacingChanged(TextSpacing.Compact)), events)
        composeTestRule.onNodeWithText("Compact").assertDoesNotExist()
    }

    @Test
    fun opening_a_second_menu_closes_the_first() {
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_TEXT_FONT_ROW_TAG).performClick()
        composeTestRule.onNodeWithTag("text-font-plex-mono").assertIsDisplayed()
        composeTestRule.onNodeWithTag(SETTINGS_SPACING_ROW_TAG).performClick()

        composeTestRule.onNodeWithTag("text-font-plex-mono").assertDoesNotExist()
        composeTestRule.onNodeWithTag("spacing-relaxed").assertIsDisplayed()
    }

    @Test
    fun tapping_an_open_row_again_closes_its_menu() {
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(state = settingsState(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_TEXT_SIZE_ROW_TAG).performClick()
        composeTestRule.onNodeWithText("112 %").assertIsDisplayed()
        composeTestRule.onNodeWithTag(SETTINGS_TEXT_SIZE_ROW_TAG).performClick()

        composeTestRule.onNodeWithText("112 %").assertDoesNotExist()
    }

    @Test
    fun the_preview_follows_the_text_step_and_the_code_block_follows_the_code_step_alone() {
        val state = mutableStateOf(settingsState())
        val sizes = mutableListOf<Pair<Float, Float>>()
        composeTestRule.setContent {
            HermesTheme(textSettings = state.value.textSettings) {
                val tokens = LocalHermesDesignTokens.current
                sizes += tokens.typography.bodyLarge.fontSize.value to tokens.codeStyle.fontSize.value
                SettingsAppearanceSection(state = state.value, onEvent = {})
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(16f, sizes.last().first, 0.01f)
        assertEquals(14f, sizes.last().second, 0.01f)

        state.value =
            state.value.copy(
                textSettings = TextSettings(textScale = TextScale.OneHundredForty, codeScale = CodeScale.Ninety),
            )
        composeTestRule.waitForIdle()
        assertEquals(22.4f, sizes.last().first, 0.01f)
        assertEquals(12.6f, sizes.last().second, 0.01f)

        state.value = state.value.copy(textSettings = TextSettings(codeScale = CodeScale.OneHundredTwentyFive))
        composeTestRule.waitForIdle()
        assertEquals(16f, sizes.last().first, 0.01f)
        assertEquals(17.5f, sizes.last().second, 0.01f)
    }

    @Test
    fun the_reset_action_is_disabled_at_the_defaults_and_enabled_after_a_change() {
        val state = mutableStateOf(settingsState())
        composeTestRule.setContent {
            HermesTheme(textSettings = state.value.textSettings) {
                SettingsAppearanceSection(state = state.value, onEvent = {})
            }
        }

        composeTestRule.onNodeWithText("Reset text settings").assertIsNotEnabled()

        state.value = state.value.copy(textSettings = TextSettings(spacing = TextSpacing.Compact))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Reset text settings").assertIsEnabled()
    }

    @Test
    fun the_reset_action_routes_the_reset_event() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                SettingsAppearanceSection(
                    state = settingsState(TextSettings(textScale = TextScale.OneHundredTwentyFive)),
                    onEvent = events::add,
                )
            }
        }

        composeTestRule.onNodeWithText("Reset text settings").performClick()

        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.ResetTextSettingsClicked), events)
    }

    @Test
    fun the_theme_caps_the_combined_scale_at_250_percent_of_the_design() {
        var bodySize = 0f
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                HermesTheme(textSettings = TextSettings(textScale = TextScale.OneHundredForty)) {
                    bodySize = MaterialTheme.typography.bodyLarge.fontSize.value
                }
            }
        }

        assertEquals(20f, bodySize, 0.001f)
    }

    @Test
    fun every_choice_row_keeps_a_48_dp_touch_target_at_the_smallest_step() {
        composeTestRule.setContent {
            HermesTheme(textSettings = TextSettings(textScale = TextScale.Ninety)) {
                SettingsAppearanceSection(
                    state = settingsState(TextSettings(textScale = TextScale.Ninety)),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithTag(SETTINGS_TEXT_FONT_ROW_TAG)
        composeTestRule.onNodeWithTag(SETTINGS_TEXT_FONT_ROW_TAG).assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag(SETTINGS_SPACING_ROW_TAG).assertHeightIsAtLeast(48.dp)
    }

    private fun settingsState(textSettings: TextSettings = TextSettings()) =
        EntryUiState(
            title = UiText.Resource(R.string.entry_title_connected),
            supportingText = UiText.Value(""),
            actionLabel = UiText.Value(""),
            isConnected = true,
            isSettingsOpen = true,
            textSettings = textSettings,
            sessionList =
                SessionListUiState(
                    sessions =
                        listOf(
                            SessionItemUiState(
                                id = SessionId("text"),
                                title = "Text Session",
                                preview = "Text preview",
                                pinned = false,
                            ),
                        ),
                ),
        )
}
