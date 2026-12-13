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
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.RunReasoningBlock
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunSubagentRow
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

    @Test
    fun a_live_reasoning_block_shows_the_preview_label_and_opens_to_the_bounded_text() {
        renderReasoning(RunReasoningBlock(REASONING_PREVIEW, RunReasoningBlockState.LIVE))

        composeTestRule.onNodeWithText("reasoning preview · live").assertIsDisplayed()
        composeTestRule.onNodeWithText(REASONING_PREVIEW).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Show the reasoning preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-reasoning-block-reasoning:run-1").performClick()

        composeTestRule.onNodeWithContentDescription("Hide the reasoning preview").assertIsDisplayed()
        composeTestRule.onNodeWithText(REASONING_PREVIEW).assertIsDisplayed()
    }

    @Test
    fun a_settled_reasoning_block_states_that_it_settled() {
        renderReasoning(RunReasoningBlock(REASONING_PREVIEW, RunReasoningBlockState.SETTLED))

        composeTestRule.onNodeWithText("reasoning preview · settled").assertIsDisplayed()
    }

    @Test
    fun the_whole_reasoning_label_is_a_forty_eight_dp_target() {
        renderReasoning(RunReasoningBlock(REASONING_PREVIEW, RunReasoningBlockState.LIVE))

        val control = composeTestRule.onNodeWithTag("chat-reasoning-block-reasoning:run-1").fetchSemanticsNode()
        assertTrue(
            "the reasoning control must keep a 48 dp target",
            control.size.height >= with(composeTestRule.density) { 48.dp.toPx() },
        )
    }

    @Test
    fun the_reasoning_block_sits_above_the_answer_inside_the_assistant_row() {
        renderReasoning(RunReasoningBlock(REASONING_PREVIEW, RunReasoningBlockState.LIVE), body = ANSWER_BODY)

        val header = composeTestRule.onNodeWithText("ASSISTANT").fetchSemanticsNode().boundsInRoot
        val control = composeTestRule.onNodeWithText("reasoning preview · live").fetchSemanticsNode().boundsInRoot
        val answer = composeTestRule.onNodeWithText(ANSWER_BODY).fetchSemanticsNode().boundsInRoot
        assertTrue("The block must follow the header", header.bottom <= control.top)
        assertTrue("The answer must follow the block", control.bottom <= answer.top)
    }

    @Test
    fun a_running_subagent_row_shows_its_label_and_state_and_reveals_the_preview_on_tap() {
        renderSubagent(listOf(RunSubagentRow("sub-1", "researcher", preview = SUBAGENT_PREVIEW)))

        composeTestRule.onNodeWithText("researcher").assertIsDisplayed()
        composeTestRule.onNodeWithText("running").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Show the delegation preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-subagent-row-sub-1").performClick()

        composeTestRule.onNodeWithText(SUBAGENT_PREVIEW).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Hide the delegation preview").assertIsDisplayed()
    }

    @Test
    fun a_subagent_row_without_a_label_states_the_placeholder_the_design_names() {
        renderSubagent(listOf(RunSubagentRow("sub-2", label = null, preview = SUBAGENT_PREVIEW)))

        composeTestRule.onNodeWithText("Subagent").assertIsDisplayed()
        composeTestRule.onNodeWithText("running").assertIsDisplayed()
    }

    @Test
    fun a_settled_subagent_row_states_its_duration_after_the_state_dot() {
        renderSubagent(
            listOf(
                RunSubagentRow(
                    "sub-3",
                    "researcher",
                    RunToolRowState.SETTLED,
                    preview = SUBAGENT_RESULT,
                    durationSeconds = 3.4,
                ),
            ),
        )

        composeTestRule.onNodeWithText("3.4 s").assertIsDisplayed()
        composeTestRule.onNodeWithText("researcher").assertIsDisplayed()
    }

    @Test
    fun a_subagent_row_is_indented_one_spacing_step_under_the_tool_rows() {
        renderSubagent(
            rows = listOf(RunSubagentRow("sub-4", "researcher")),
            toolRows = listOf(RunToolRow("call-9", "grep")),
        )

        val tool = composeTestRule.onNodeWithText("grep").fetchSemanticsNode().boundsInRoot
        val subagent = composeTestRule.onNodeWithText("researcher").fetchSemanticsNode().boundsInRoot
        val indent = subagent.left - tool.left
        assertTrue(
            "the delegation row must sit one 16 dp step to the right of the tool row, was $indent px",
            indent >= with(composeTestRule.density) { 16.dp.toPx() } - 1f,
        )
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

    private fun renderReasoning(
        block: RunReasoningBlock,
        body: String = "",
    ) {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = body.takeIf(String::isNotEmpty),
                isStreaming = block.state == RunReasoningBlockState.LIVE,
                transcriptRows = listOf(block.toTranscriptRow("reasoning:run-1")),
            )
        composeTestRule.setContent {
            HermesTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ChatMessageRow(
                        row = chatRow(message, showReasoning = true),
                        callbacks = inertRowCallbacks(),
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun renderSubagent(
        rows: List<RunSubagentRow>,
        toolRows: List<RunToolRow> = emptyList(),
        body: String = "",
    ) {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = body.takeIf(String::isNotEmpty),
                isStreaming = true,
                transcriptRows =
                    toolRows.map(RunToolRow::toTranscriptRow) + rows.map(RunSubagentRow::toTranscriptRow),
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

    private companion object {
        const val REASONING_PREVIEW = "Checking the baseline. The manifest pins every PNG."

        const val ANSWER_BODY = "The answer follows the block."

        const val SUBAGENT_PREVIEW = "Scan the parser tree for the tool_call_id default and report every read site."

        const val SUBAGENT_RESULT = "4 read sites, no default found"
    }
}
