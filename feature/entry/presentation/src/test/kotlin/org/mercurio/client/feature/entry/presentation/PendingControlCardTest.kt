package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunControlCapabilities
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-notnight")
class PendingControlCardTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val events = mutableListOf<EntryUiEvent>()

    @Test
    fun an_approval_card_draws_the_command_the_description_and_the_advertised_choices() {
        showApproval()

        composeTestRule.onNodeWithText("Approval needed").assertIsDisplayed()
        composeTestRule.onNodeWithText("rm build/tmp").assertIsDisplayed()
        composeTestRule.onNodeWithText("Remove the temporary build output.").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ once ]").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ deny ]").assertIsDisplayed()
        composeTestRule.onNodeWithText("closes in 120 s").assertIsDisplayed()
    }

    @Test
    fun the_permanent_allow_choice_asks_for_confirmation_before_it_sends() {
        showApproval()

        composeTestRule.onNodeWithText("[ always ]").performClick()
        composeTestRule.onNodeWithText("Allow every time?").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ allow always ]").performClick()

        assertEquals(
            listOf(
                EntryUiEvent.ApprovalChoiceClicked(
                    requestId = "prompt-1",
                    executionGeneration = 3,
                    choice = "always",
                ),
            ),
            events,
        )
    }

    @Test
    fun a_stale_card_keeps_its_copy_and_offers_no_action() {
        showApproval(phase = PendingControlPhase.Stale)

        composeTestRule.onNodeWithText("no longer pending").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat-approval-choice-once").assertDoesNotExist()
    }

    @Test
    fun a_clarification_card_is_not_drawn_without_its_capability_row() {
        composeTestRule.setContent {
            HermesTheme {
                ChatPendingControls(
                    content = content(clarificationControl()),
                    runControl = RunControlCapabilities(stop = true, approval = true, clarify = false),
                    onEvent = { event -> events += event },
                )
            }
        }

        composeTestRule.onNodeWithTag("chat-clarification-card").assertDoesNotExist()
    }

    private fun showApproval(phase: PendingControlPhase = PendingControlPhase.Idle) {
        composeTestRule.setContent {
            HermesTheme {
                ChatPendingControls(
                    content = content(approvalControl(), phase),
                    runControl = RunControlCapabilities(stop = true, approval = true),
                    onEvent = { event -> events += event },
                )
            }
        }
    }

    private fun content(
        control: PendingControl,
        phase: PendingControlPhase = PendingControlPhase.Idle,
    ): OpenSessionUiState =
        OpenSessionUiState(
            session =
                SessionItemUiState(
                    id = SessionId("session-1"),
                    title = "Session",
                    preview = null,
                    pinned = false,
                ),
            messages = emptyList(),
            latestRun =
                Run(
                    id = RunId("run-1"),
                    sessionId = SessionId("session-1"),
                    status = "waiting_for_approval",
                    pendingControls = listOf(control),
                ),
            pendingControlPhases = mapOf(control.promptId to phase),
        )

    private companion object {
        fun approvalControl(): PendingControl.Approval =
            PendingControl.Approval(
                promptId = "prompt-1",
                executionGeneration = 3,
                choices = listOf("once", "session", "always", "deny"),
                timeoutSeconds = 120,
                command = "rm build/tmp",
                description = "Remove the temporary build output.",
            )

        fun clarificationControl(): PendingControl.Clarification =
            PendingControl.Clarification(
                promptId = "prompt-2",
                executionGeneration = 3,
                choices = listOf("keep", "delete"),
                timeoutSeconds = null,
                question = "Keep the cache?",
                multiSelect = false,
            )
    }
}
