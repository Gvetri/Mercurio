package org.mercurio.client.feature.entry.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
class TranscriptRowRenderingTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun a_running_row_shows_its_name_and_state_and_reveals_the_preview_on_tap() {
        render(listOf(RunToolRow("call-1", "shell", preview = "rg -n tool_call_id")))

        composeTestRule.onNodeWithText("shell").assertIsDisplayed()
        composeTestRule.onNodeWithText("running").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Show the preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-tool-row-call-1").performClick()

        composeTestRule.onNodeWithText("rg -n tool_call_id").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Hide the preview").assertIsDisplayed()
    }

    @Test
    fun a_settled_row_states_its_duration() {
        render(listOf(RunToolRow("call-2", "grep", RunToolRowState.SETTLED, durationSeconds = 0.4)))

        composeTestRule.onNodeWithText("grep").assertIsDisplayed()
        composeTestRule.onNodeWithText("0.4 s").assertIsDisplayed()
    }

    @Test
    fun a_settled_row_without_a_duration_states_that_it_settled() {
        render(listOf(RunToolRow("call-7", "grep", RunToolRowState.SETTLED)))

        composeTestRule.onNodeWithText("settled").assertIsDisplayed()
    }

    @Test
    fun a_failure_without_a_duration_states_that_it_failed() {
        render(listOf(RunToolRow("call-8", "web_fetch", RunToolRowState.FAILED, error = "502")))

        composeTestRule.onNodeWithText("failed").assertIsDisplayed()
    }

    @Test
    fun a_failed_row_states_the_failure_and_the_duration_without_a_second_banner() {
        render(
            listOf(
                RunToolRow(
                    "call-3",
                    "web_fetch",
                    RunToolRowState.FAILED,
                    durationSeconds = 0.9,
                    error = "Fetch failed: the host answered 502.",
                ),
            ),
        )

        composeTestRule.onNodeWithText("failed · 0.9 s").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-tool-row-call-3").performClick()
        composeTestRule.onNodeWithText("Fetch failed: the host answered 502.").assertIsDisplayed()
    }

    @Test
    fun an_ended_row_states_that_no_result_arrived_and_offers_no_disclosure() {
        render(listOf(RunToolRow("call-4", "shell", RunToolRowState.ENDED_WITHOUT_RESULT)))

        composeTestRule.onNodeWithText("ended without a result").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-tool-row-call-4").assertHasNoClickAction()
    }

    @Test
    fun a_capped_preview_states_the_cap_after_the_reveal() {
        render(listOf(RunToolRow("call-5", "grep", RunToolRowState.SETTLED, preview = "a".repeat(600))))

        composeTestRule.onNodeWithTag("chat-tool-row-call-5").performClick()

        composeTestRule.onNodeWithText("cap · 500 characters").assertIsDisplayed()
    }

    @Test
    fun the_rows_sit_above_the_answer_inside_the_assistant_row() {
        render(
            listOf(RunToolRow("call-6", "grep", RunToolRowState.SETTLED, durationSeconds = 0.4)),
            body = "The answer follows the rows.",
        )

        val header = composeTestRule.onNodeWithText("ASSISTANT").fetchSemanticsNode().boundsInRoot
        val row = composeTestRule.onNodeWithText("grep").fetchSemanticsNode().boundsInRoot
        val body = composeTestRule.onNodeWithText("The answer follows the rows.").fetchSemanticsNode().boundsInRoot
        assertTrue("The rows must follow the header", header.bottom <= row.top)
        assertTrue("The answer must follow the rows", row.bottom <= body.top)
    }

    private fun render(
        rows: List<RunToolRow>,
        body: String = "",
    ) {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = body.takeIf(String::isNotEmpty),
                isStreaming = true,
                transcriptRows = rows.map(RunToolRow::toTranscriptRow),
            )
        composeTestRule.setContent {
            HermesTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ChatMessageRow(
                        row = chatRow(message, showTranscriptRows = true),
                        callbacks = inertRowCallbacks(),
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun inertRowCallbacks(): ChatCallbacks =
        ChatCallbacks(
            actions = MessageActions(openLink = {}, copy = {}, share = {}),
            retryEnabled = false,
            onRetry = {},
            onTableExpand = {},
            onEvent = {},
        )
}
