package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.SessionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The approved failure notice: the square error band between the run line and the composer.
 *
 * The restored case states the text is back in the composer, shows no control because nothing is
 * hidden, and leaves the composer ready to send again. The conflict case keeps the reader's new
 * text and puts the failed text behind `[ show original ]`, which opens the card-grammar block
 * labelled `Original message`. The run line stays neutral and reads `no answer`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ChatLostSendNoticeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun the_restored_failure_notice_sits_between_the_run_line_and_the_composer_with_the_approved_copy() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = lostSendState(composerText = FAILED_TEXT), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_send_lost_restored)).assertIsDisplayed()
        composeTestRule.onNodeWithText(noAnswerLine()).assertIsDisplayed()

        val notice = composeTestRule.onNodeWithTag("conversation-lost-send-notice")
        val runLine = composeTestRule.onNodeWithText(noAnswerLine())
        val composer = composeTestRule.onNodeWithTag("conversation-composer-tail")
        val noticeBounds = notice.getUnclippedBoundsInRoot()
        val runLineBounds = runLine.getUnclippedBoundsInRoot()
        val composerBounds = composer.getUnclippedBoundsInRoot()
        assertTrue(
            "The failure notice must sit below the run line and above the composer.",
            noticeBounds.top >= runLineBounds.bottom && noticeBounds.top <= composerBounds.top,
        )
    }

    @Test
    fun the_restored_failure_leaves_the_composer_enabled_with_no_reason_and_no_clear_control() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = lostSendState(composerText = FAILED_TEXT), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-message-input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("conversation-send").assertIsEnabled()
        composeTestRule.onNodeWithText(copy(R.string.chat_reason_stale_run)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("conversation-discard-unsent").assertDoesNotExist()
        composeTestRule.onAllNodesWithText(FAILED_TEXT).assertCountEquals(2)
    }

    @Test
    fun the_band_uses_the_error_tone_in_light() {
        composeTestRule.setContent {
            HermesTheme(darkTheme = false) {
                EntryScreen(state = lostSendState(composerText = FAILED_TEXT), onEvent = {})
            }
        }

        assertEquals(
            HermesLightTokens.colorScheme.errorContainer.toArgb(),
            bandTone(HermesLightTokens),
        )
    }

    @Test
    fun the_band_uses_the_error_tone_in_dark() {
        composeTestRule.setContent {
            HermesTheme(darkTheme = true) {
                EntryScreen(state = lostSendState(composerText = FAILED_TEXT), onEvent = {})
            }
        }

        assertEquals(
            HermesDarkTokens.colorScheme.errorContainer.toArgb(),
            bandTone(HermesDarkTokens),
        )
    }

    @Test
    fun the_band_is_square() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = lostSendState(composerText = FAILED_TEXT), onEvent = {})
            }
        }

        assertEquals(
            HermesLightTokens.colorScheme.errorContainer.toArgb(),
            bandCorner(HermesLightTokens),
        )
    }

    @Test
    fun a_recovered_answer_shows_no_failure_notice_and_restores_nothing() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = recoveredState(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-lost-send-notice").assertDoesNotExist()
        composeTestRule.onNodeWithTag("conversation-checking-notice").assertDoesNotExist()
        composeTestRule.onNodeWithTag("conversation-message-input").assertIsDisplayed()
        composeTestRule.onAllNodesWithText(FAILED_TEXT).assertCountEquals(1)
    }

    @Test
    fun the_checking_state_shows_the_checking_notice_without_the_failure_notice() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state =
                        lostSendState(
                            composerText = FAILED_TEXT,
                            check = UnknownRunCheck.CHECKING,
                        ),
                    onEvent = {
                    },
                )
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_checking_result)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("conversation-lost-send-notice").assertDoesNotExist()
    }

    @Test
    fun the_conflict_notice_keeps_the_new_text_and_offers_the_original() {
        val events = mutableListOf<EntryUiEvent>()
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = lostSendState(composerText = NEW_TEXT), onEvent = { events += it })
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_send_lost_conflict)).assertIsDisplayed()
        composeTestRule.onNodeWithText(copy(R.string.chat_notice_send_lost_restored)).assertDoesNotExist()
        composeTestRule.onAllNodesWithText(NEW_TEXT).assertCountEquals(1)
        composeTestRule.onAllNodesWithText(FAILED_TEXT).assertCountEquals(1)
        composeTestRule.onNodeWithText(
            copy(R.string.chat_original_message_label),
            ignoreCase = true,
        ).assertDoesNotExist()

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_show_original)).performClick()
        assertEquals(listOf<EntryUiEvent>(EntryUiEvent.ToggleLostSendOriginalClicked), events)
    }

    @Test
    fun the_open_original_shows_the_failed_text_under_the_control_in_the_card_grammar() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = lostSendState(composerText = NEW_TEXT, originalVisible = true),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_hide_original)).assertIsDisplayed()
        composeTestRule.onNodeWithText(copy(R.string.chat_notice_show_original)).assertDoesNotExist()
        composeTestRule.onAllNodesWithText(FAILED_TEXT).assertCountEquals(2)
        composeTestRule.onAllNodesWithText(NEW_TEXT).assertCountEquals(1)

        val labelText = copy(R.string.chat_original_message_label)
        composeTestRule
            .onNodeWithTag("conversation-lost-send-original-block")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(labelText, ignoreCase = true).assertIsDisplayed()
        val control =
            composeTestRule.onNodeWithText(
                copy(R.string.chat_notice_hide_original),
            ).getUnclippedBoundsInRoot()
        val block = composeTestRule.onNodeWithTag("conversation-lost-send-original-block").getUnclippedBoundsInRoot()
        val copy =
            composeTestRule.onNodeWithText(
                copy(R.string.chat_notice_send_lost_conflict),
            ).getUnclippedBoundsInRoot()
        assertTrue("The control must sit under the explanation.", control.top >= copy.bottom)
        assertTrue("The original must sit under the control.", block.top >= control.bottom)
    }

    @Test
    fun the_composer_keeps_its_new_text_when_the_original_is_opened() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(
                    state = lostSendState(composerText = NEW_TEXT, originalVisible = true),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("conversation-send").assertIsEnabled()
        composeTestRule.onAllNodesWithText(NEW_TEXT).assertCountEquals(1)
    }

    private fun bandTone(tokens: HermesDesignTokens): Int {
        val image = composeTestRule.onNodeWithTag("conversation-lost-send-notice").captureToImage().toPixelMap()
        val y = with(composeTestRule.density) { tokens.spacing.s.roundToPx() }
        return image[image.width / 2, y].toArgb()
    }

    private fun bandCorner(tokens: HermesDesignTokens): Int {
        val image = composeTestRule.onNodeWithTag("conversation-lost-send-notice").captureToImage().toPixelMap()
        val x = with(composeTestRule.density) { (tokens.spacing.m + 1.dp).roundToPx() }
        val y = with(composeTestRule.density) { (tokens.spacing.xs + 1.dp).roundToPx() }
        return image[x, y].toArgb()
    }

    private fun noAnswerLine(): String =
        RuntimeEnvironment.getApplication().getString(R.string.chat_run_state_no_answer, RUN_LABEL)

    private fun lostSendState(
        composerText: String,
        check: UnknownRunCheck = UnknownRunCheck.CLOSED,
        originalVisible: Boolean = false,
    ): EntryUiState =
        entryState(
            SessionListUiState(
                openedSession =
                    OpenSessionUiState(
                        session = SessionItemUiState(SessionId("session-1"), "Session", null, false),
                        messages = listOf(sentMessage()),
                        composerText = composerText,
                        latestRun = Run(RUN_ID, SessionId("session-1"), "unknown"),
                        latestRunState = RunPresentationState.UNCERTAIN,
                        unknownRunCheck = check,
                        lostSend =
                            if (check == UnknownRunCheck.CLOSED) {
                                ChatLostSendState(RUN_ID, FAILED_TEXT, originalVisible)
                            } else {
                                null
                            },
                    ),
            ),
        )

    private fun recoveredState(): EntryUiState =
        entryState(
            SessionListUiState(
                openedSession =
                    OpenSessionUiState(
                        session = SessionItemUiState(SessionId("session-1"), "Session", null, false),
                        messages =
                            listOf(
                                sentMessage(),
                                SessionMessageUiState(
                                    id = "message-answer",
                                    role = "assistant",
                                    content = "The answer arrived.",
                                    runId = RUN_ID,
                                ),
                            ),
                        latestRun = Run(RUN_ID, SessionId("session-1"), "completed"),
                        latestRunState = RunPresentationState.SUCCEEDED,
                    ),
            ),
        )

    private fun sentMessage(): SessionMessageUiState =
        SessionMessageUiState(
            id = "message-sent",
            role = "user",
            content = FAILED_TEXT,
            runId = RUN_ID,
        )

    private companion object {
        const val RUN_LABEL = "4b2a"
        const val FAILED_TEXT = "Re-run the gate."
        const val NEW_TEXT = "keep the last APK"
        val RUN_ID = RunId("$RUN_LABEL-6c1e-9f31")
    }
}
