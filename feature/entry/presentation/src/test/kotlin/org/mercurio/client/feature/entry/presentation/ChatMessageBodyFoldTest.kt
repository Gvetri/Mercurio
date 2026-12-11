package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatMessageBodyFoldTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Suppress("MagicNumber")
    @Test
    fun the_fold_cap_derives_from_the_active_body_line_height() {
        val body = HermesLightTokens.typography.bodyLarge
        assertEquals(288f, chatFoldCapPx(body, Density(1f, 1f)), 0.01f)
        assertEquals(432f, chatFoldCapPx(body, Density(1f, 2f)), 0.01f)
    }

    @Suppress("MagicNumber")
    @Test
    fun the_fold_cap_follows_a_changed_body_line_height() {
        val body = HermesLightTokens.typography.bodyLarge
        assertEquals(240f, chatFoldCapPx(body.copy(lineHeight = 20.sp), Density(1f, 1f)), 0.01f)
        assertEquals(312f, chatFoldCapPx(body.copy(lineHeight = 26.sp), Density(1f, 1f)), 0.01f)
    }

    @Test
    fun a_message_of_exactly_twelve_rendered_lines_does_not_fold() {
        setShowBody(bodyWithLines(12))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat-fold-fold-row").assertDoesNotExist()
        composeTestRule.onNodeWithText("[ show more ]").assertDoesNotExist()
    }

    @Suppress("MagicNumber")
    @Test
    fun twelve_rendered_lines_beyond_the_old_character_estimate_stay_unfolded() {
        assertEquals(648, bodyWithLines(12).length)
        setShowBody(bodyWithLines(12))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat-fold-fold-row").assertDoesNotExist()
    }

    @Test
    fun a_message_past_twelve_rendered_lines_folds_and_the_control_discloses_the_rest() {
        setShowBody(bodyWithLines(14))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat-fold-fold-row").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ show more ]").performClick()
        composeTestRule.onNodeWithText("[ show less ]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ show less ]").performClick()
        composeTestRule.onNodeWithText("[ show more ]").assertIsDisplayed()
    }

    @Test
    fun a_streaming_row_never_folds() {
        composeTestRule.setContent {
            HermesTheme {
                ChatMessageBody(row = foldRow(body = bodyWithLines(30), streaming = true), callbacks = foldCallbacks())
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat-fold-fold-row").assertDoesNotExist()
    }

    private fun bodyWithLines(lines: Int): String =
        (ALPHA_UNITS_PER_LINE * lines).let { units ->
            "alpha ".repeat(units)
        }

    private fun setShowBody(body: String) {
        composeTestRule.setContent {
            HermesTheme {
                ChatMessageBody(row = foldRow(body = body), callbacks = foldCallbacks())
            }
        }
    }

    private fun foldRow(
        body: String,
        streaming: Boolean = false,
    ): ChatRow =
        ChatRow(
            id = "fold-row",
            kind = ChatRowKind.Assistant,
            label = UiText.Value("ASSISTANT"),
            timeLabel = null,
            body = body,
            failure = null,
            technicalDetail = null,
            retryAvailable = false,
            streaming = streaming,
            runId = null,
            runIdLabel = null,
            timestamp = null,
            payload = body,
        )

    private fun foldCallbacks(): ChatCallbacks =
        ChatCallbacks(
            actions = RecordingActions().asMessageActions(),
            retryEnabled = false,
            onRetry = {},
            onTableExpand = {},
            onEvent = {},
        )

    companion object {
        const val ALPHA_UNITS_PER_LINE = 9
    }
}
