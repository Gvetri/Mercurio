package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The approved checking notice: the square information band between the run line and the
 * composer, its leading spinner, the run line reading `checking`, and the composer field and
 * `[ send ]` disabled under the reason line `Reconciling the Run state.`. The notice offers no
 * action; the check needs none, and `Clear send warning` waits for the stale composer.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class ChatCheckingNoticeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun the_checking_notice_sits_between_the_run_line_and_the_composer_with_the_approved_copy() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_checking_result)).assertIsDisplayed()
        composeTestRule.onNodeWithText(copy(R.string.chat_run_state_checking)).assertIsDisplayed()
        composeTestRule.onNodeWithText(copy(R.string.chat_reason_reconciling)).assertIsDisplayed()

        val notice = composeTestRule.onNodeWithTag("conversation-checking-notice")
        val runLine = composeTestRule.onNodeWithText(copy(R.string.chat_run_state_checking))
        val composer = composeTestRule.onNodeWithTag("conversation-composer-tail")
        val noticeBounds = notice.getUnclippedBoundsInRoot()
        val runLineBounds = runLine.getUnclippedBoundsInRoot()
        val composerBounds = composer.getUnclippedBoundsInRoot()
        assertTrue(
            "The notice must sit below the run line and above the composer.",
            noticeBounds.top >= runLineBounds.bottom && noticeBounds.top <= composerBounds.top,
        )
    }

    @Test
    fun the_composer_is_disabled_under_the_checking_notice() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-message-input").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("conversation-send").assertIsNotEnabled()
    }

    @Test
    fun the_notice_leaves_when_the_run_is_no_longer_checking() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(null), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_checking_result)).assertDoesNotExist()
    }

    @Test
    fun a_closed_check_clears_the_notice_without_claiming_the_failure_band() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CLOSED), onEvent = {})
            }
        }

        composeTestRule.onNodeWithText(copy(R.string.chat_notice_checking_result)).assertDoesNotExist()
        composeTestRule.onNodeWithText(copy(R.string.chat_run_state_checking)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("conversation-send").assertIsNotEnabled()
    }

    @Test
    fun the_composer_stays_enabled_and_silent_without_the_checking_state() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(null).withCleanSubmission(), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-send").assertIsEnabled()
    }

    @Test
    fun the_checking_state_hides_the_clear_send_warning() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-discard-unsent").assertDoesNotExist()
    }

    @Test
    fun the_stale_state_keeps_the_clear_send_warning() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(null), onEvent = {})
            }
        }

        composeTestRule.onNodeWithTag("conversation-discard-unsent").assertIsDisplayed()
    }

    @Test
    fun the_band_uses_the_approved_information_tone_in_light() {
        composeTestRule.setContent {
            HermesTheme(darkTheme = false) {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        assertEquals(
            HermesLightTokens.colorScheme.surfaceContainerLow.toArgb(),
            bandTone(HermesLightTokens),
        )
    }

    @Test
    fun the_band_uses_the_approved_information_tone_in_dark() {
        composeTestRule.setContent {
            HermesTheme(darkTheme = true) {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        assertEquals(
            HermesDarkTokens.colorScheme.surfaceContainerHigh.toArgb(),
            bandTone(HermesDarkTokens),
        )
    }

    @Test
    fun the_band_draws_the_spinner_before_the_copy() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        val spinner =
            composeTestRule
                .onNodeWithTag("conversation-checking-spinner")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val copy =
            composeTestRule
                .onNodeWithText(copy(R.string.chat_notice_checking_result))
                .getUnclippedBoundsInRoot()
        assertTrue("The spinner must lead the copy.", spinner.right <= copy.left)
    }

    @Test
    fun the_band_is_a_square_row() {
        composeTestRule.setContent {
            HermesTheme {
                EntryScreen(state = checkingState(UnknownRunCheck.CHECKING), onEvent = {})
            }
        }

        assertEquals(
            HermesLightTokens.colorScheme.surfaceContainerLow.toArgb(),
            bandCorner(HermesLightTokens),
        )
    }

    private fun bandTone(tokens: HermesDesignTokens): Int {
        val image = composeTestRule.onNodeWithTag("conversation-checking-notice").captureToImage().toPixelMap()
        val y = with(composeTestRule.density) { tokens.spacing.s.roundToPx() }
        return image[image.width / 2, y].toArgb()
    }

    private fun bandCorner(tokens: HermesDesignTokens): Int {
        val image = composeTestRule.onNodeWithTag("conversation-checking-notice").captureToImage().toPixelMap()
        val x = with(composeTestRule.density) { (tokens.spacing.m + 1.dp).roundToPx() }
        val y = with(composeTestRule.density) { (tokens.spacing.xs + 1.dp).roundToPx() }
        return image[x, y].toArgb()
    }

    private fun checkingState(check: UnknownRunCheck?): EntryUiState =
        entryState(
            SessionListUiState(
                openedSession =
                    OpenSessionUiState(
                        session = SessionItemUiState(SessionId("session-1"), "Session", null, false),
                        messages =
                            listOf(
                                SessionMessageUiState(
                                    id = "message-checked",
                                    role = "user",
                                    content = "Ship it",
                                    runId = RunId("run-unknown"),
                                ),
                            ),
                        composerText = "Ship it",
                        latestRun = Run(RunId("run-unknown"), SessionId("session-1"), "unknown"),
                        latestRunState = RunPresentationState.UNCERTAIN,
                        hasUnresolvedSubmission = true,
                        unknownRunCheck = check,
                    ),
            ),
        )

    private fun EntryUiState.withCleanSubmission(): EntryUiState =
        copy(
            sessionList =
                sessionList?.copy(
                    openedSession =
                        sessionList.openedSession?.copy(
                            latestRun = null,
                            latestRunState = null,
                            hasUnresolvedSubmission = false,
                        ),
                ),
        )
}
