package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.RoborazziRule
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSpacing
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * The approved Chat design's states, captured at the design's own review size. Each capture is
 * compared with the design page by the reviewer checklist, not by a pixel diff across renderers.
 *
 * Two states are named with the issue that owns their renderer instead of being drawn here: the
 * image states wait on #257 and the math states on #259. The pipe table and its viewer are frames
 * 21 and 30, drawn by #256. The Session switch waits on the Session list's own run status.
 *
 * Frame 14 differs from frame 13 only by the keyboard, which the design itself calls chrome: the
 * IME band is not app UI, so the two captures share the app's part.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatDesignStatesTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val roborazziRule = RoborazziRule()

    private lateinit var originalTimeZone: TimeZone

    @Before
    fun fixTheTimeZoneTheDesignPrints() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
    }

    @After
    fun restoreTheTimeZone() {
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun chat_01_empty_history_light() = captureChat(ChatDesignFixtures.empty(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_01_empty_history_dark() = captureChat(ChatDesignFixtures.empty(), dark = true)

    @Test
    fun chat_02_loading_history_light() = captureChat(ChatDesignFixtures.loading(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_02_loading_history_dark() = captureChat(ChatDesignFixtures.loading(), dark = true)

    @Test
    fun chat_03_cached_refreshing_light() = captureChat(ChatDesignFixtures.cachedRefreshing(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_03_cached_refreshing_dark() = captureChat(ChatDesignFixtures.cachedRefreshing(), dark = true)

    @Test
    fun chat_04_cached_unavailable_light() = captureChat(ChatDesignFixtures.cachedUnavailable(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_04_cached_unavailable_dark() = captureChat(ChatDesignFixtures.cachedUnavailable(), dark = true)

    @Test
    fun chat_05_history_unavailable_light() = captureChat(ChatDesignFixtures.unavailable(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_05_history_unavailable_dark() = captureChat(ChatDesignFixtures.unavailable(), dark = true)

    @Test
    fun chat_06_populated_idle_light() = captureChat(ChatDesignFixtures.populated(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_06_populated_idle_dark() = captureChat(ChatDesignFixtures.populated(), dark = true)

    @Test
    fun chat_07_sending_pending_row_light() = captureChat(ChatDesignFixtures.sending(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_07_sending_pending_row_dark() = captureChat(ChatDesignFixtures.sending(), dark = true)

    @Test
    fun chat_08_run_streaming_light() = captureChat(ChatDesignFixtures.streaming(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_08_run_streaming_dark() = captureChat(ChatDesignFixtures.streaming(), dark = true)

    @Test
    fun chat_09_run_failed_light() = captureChat(ChatDesignFixtures.failed(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_09_run_failed_dark() = captureChat(ChatDesignFixtures.failed(), dark = true)

    @Test
    fun chat_10_run_interrupted_light() = captureChat(ChatDesignFixtures.interrupted(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_10_run_interrupted_dark() = captureChat(ChatDesignFixtures.interrupted(), dark = true)

    @Test
    fun chat_11_stale_run_light() = captureChat(ChatDesignFixtures.stale(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_11_stale_run_dark() = captureChat(ChatDesignFixtures.stale(), dark = true)

    @Test
    fun chat_12_reconciling_light() = captureChat(ChatDesignFixtures.reconciling(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_12_reconciling_dark() = captureChat(ChatDesignFixtures.reconciling(), dark = true)

    @Test
    fun chat_13_composer_empty_light() = captureChat(ChatDesignFixtures.populated(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_13_composer_empty_dark() = captureChat(ChatDesignFixtures.populated(), dark = true)

    @Test
    fun chat_14_composer_focused_light() = captureChat(ChatDesignFixtures.populated(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_14_composer_focused_dark() = captureChat(ChatDesignFixtures.populated(), dark = true)

    @Test
    fun chat_15_composer_draft_light() = captureChat(ChatDesignFixtures.draft(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_15_composer_draft_dark() = captureChat(ChatDesignFixtures.draft(), dark = true)

    @Test
    fun chat_16_composer_run_active_light() = captureChat(ChatDesignFixtures.streamingWithDraft(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_16_composer_run_active_dark() = captureChat(ChatDesignFixtures.streamingWithDraft(), dark = true)

    @Test
    fun chat_17_composer_disabled_reason_light() = captureChat(ChatDesignFixtures.staleWithDraft(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_17_composer_disabled_reason_dark() = captureChat(ChatDesignFixtures.staleWithDraft(), dark = true)

    @Test
    fun chat_18_long_message_collapsed_light() = captureChat(ChatDesignFixtures.longMessage(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_18_long_message_collapsed_dark() = captureChat(ChatDesignFixtures.longMessage(), dark = true)

    @Test
    fun chat_19_long_message_expanded_light() {
        captureChat(
            detail = ChatDesignFixtures.longMessage(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-fold-message-2").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_19_long_message_expanded_dark() {
        captureChat(
            detail = ChatDesignFixtures.longMessage(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-fold-message-2").performClick() },
        )
    }

    @Test
    fun chat_20_code_block_light() = captureChat(ChatDesignFixtures.codeBlock(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_20_code_block_dark() = captureChat(ChatDesignFixtures.codeBlock(), dark = true)

    @Test
    fun chat_21_pipe_table_light() = captureChat(ChatDesignFixtures.pipeTable(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_21_pipe_table_dark() = captureChat(ChatDesignFixtures.pipeTable(), dark = true)

    @Test
    @Config(qualifiers = "w360dp-h520dp-notnight")
    fun chat_21_pipe_table_font_scale_200_light() =
        captureChat(
            detail = ChatDesignFixtures.pipeTable(),
            dark = false,
            fontScale = 2f,
            beforeCapture = { composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2) },
        )

    @Test
    @Config(qualifiers = "w360dp-h520dp-night")
    fun chat_21_pipe_table_font_scale_200_dark() =
        captureChat(
            detail = ChatDesignFixtures.pipeTable(),
            dark = true,
            fontScale = 2f,
            beforeCapture = { composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2) },
        )

    @Test
    fun chat_30_table_viewer_light() {
        captureChat(
            detail = ChatDesignFixtures.tableExpanded(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("table-expand").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_30_table_viewer_dark() {
        captureChat(
            detail = ChatDesignFixtures.tableExpanded(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("table-expand").performClick() },
        )
    }

    @Test
    fun chat_27_message_action_menu_light() {
        captureChat(
            detail = ChatDesignFixtures.populated(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-message-actions-message-2").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_27_message_action_menu_dark() {
        captureChat(
            detail = ChatDesignFixtures.populated(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-message-actions-message-2").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h520dp-notnight")
    fun chat_29_font_scale_200_light() {
        captureChat(ChatDesignFixtures.streamingWithDraft(), dark = false, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "w360dp-h520dp-night")
    fun chat_29_font_scale_200_dark() {
        captureChat(ChatDesignFixtures.streamingWithDraft(), dark = true, fontScale = 2f)
    }

    @Test
    fun chat_38_run_stop_available_light() = captureChat(ChatDesignFixtures.streaming(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_38_run_stop_available_dark() = captureChat(ChatDesignFixtures.streaming(), dark = true)

    @Test
    fun chat_39_run_stopping_light() = captureChat(ChatDesignFixtures.stopping(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_39_run_stopping_dark() = captureChat(ChatDesignFixtures.stopping(), dark = true)

    @Test
    fun chat_40_run_finished_light() = captureChat(ChatDesignFixtures.stopFinished(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_40_run_finished_dark() = captureChat(ChatDesignFixtures.stopFinished(), dark = true)

    @Test
    fun chat_41_approval_single_light() = captureChat(ChatDesignFixtures.approval(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_41_approval_single_dark() = captureChat(ChatDesignFixtures.approval(), dark = true)

    @Test
    fun chat_42_approval_permanent_allow_light() = captureChat(ChatDesignFixtures.permanentAllow(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_42_approval_permanent_allow_dark() = captureChat(ChatDesignFixtures.permanentAllow(), dark = true)

    @Test
    fun chat_43_approval_edit_light() = captureChat(ChatDesignFixtures.editApproval(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_43_approval_edit_dark() = captureChat(ChatDesignFixtures.editApproval(), dark = true)

    @Test
    fun chat_44_approval_sending_light() = captureChat(ChatDesignFixtures.approvalSending(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_44_approval_sending_dark() = captureChat(ChatDesignFixtures.approvalSending(), dark = true)

    @Test
    fun chat_45_approval_stale_light() = captureChat(ChatDesignFixtures.approvalStale(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_45_approval_stale_dark() = captureChat(ChatDesignFixtures.approvalStale(), dark = true)

    @Test
    fun chat_46_clarification_single_light() = captureChat(ChatDesignFixtures.clarification(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_46_clarification_single_dark() = captureChat(ChatDesignFixtures.clarification(), dark = true)

    @Test
    fun chat_47_clarification_multi_light() = captureChat(ChatDesignFixtures.clarificationMulti(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_47_clarification_multi_dark() = captureChat(ChatDesignFixtures.clarificationMulti(), dark = true)

    @Test
    fun chat_48_pending_stack_light() = captureChat(ChatDesignFixtures.stackedPrompts(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_48_pending_stack_dark() = captureChat(ChatDesignFixtures.stackedPrompts(), dark = true)

    @Test
    fun chat_49_prompt_timeout_light() = captureChat(ChatDesignFixtures.promptTimeout(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_49_prompt_timeout_dark() = captureChat(ChatDesignFixtures.promptTimeout(), dark = true)

    @Test
    @Config(qualifiers = "w360dp-h740dp-notnight")
    fun chat_50_font_scale_200_light() {
        captureChat(ChatDesignFixtures.clarificationFontScale200(), dark = false, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-night")
    fun chat_50_font_scale_200_dark() {
        captureChat(ChatDesignFixtures.clarificationFontScale200(), dark = true, fontScale = 2f)
    }

    @Test
    fun chat_51_approval_with_draft_light() = captureChat(ChatDesignFixtures.approvalWithDraft(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_51_approval_with_draft_dark() = captureChat(ChatDesignFixtures.approvalWithDraft(), dark = true)

    @Test
    fun chat_52_clarification_five_options_light() =
        captureChat(ChatDesignFixtures.clarificationFiveOptions(), dark = false)

    @Test
    fun chat_53_text_default_light() = captureChat(ChatDesignFixtures.codeBlock(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_53_text_default_dark() = captureChat(ChatDesignFixtures.codeBlock(), dark = true)

    @Test
    fun chat_54_mono_text_font_light() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = false,
            textSettings = TextSettings(textFont = TextFont.PlexMono),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_54_mono_text_font_dark() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = true,
            textSettings = TextSettings(textFont = TextFont.PlexMono),
        )

    @Test
    fun chat_55_text_max_relaxed_light() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = false,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty, spacing = TextSpacing.Relaxed),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_55_text_max_relaxed_dark() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = true,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty, spacing = TextSpacing.Relaxed),
        )

    @Test
    fun chat_56_text_min_compact_light() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = false,
            textSettings = TextSettings(textScale = TextScale.Ninety, spacing = TextSpacing.Compact),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_56_text_min_compact_dark() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = true,
            textSettings = TextSettings(textScale = TextScale.Ninety, spacing = TextSpacing.Compact),
        )

    @Test
    fun chat_57_code_max_light() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = false,
            textSettings = TextSettings(codeScale = CodeScale.OneHundredTwentyFive),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_57_code_max_dark() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = true,
            textSettings = TextSettings(codeScale = CodeScale.OneHundredTwentyFive),
        )

    @Test
    fun chat_58_font_scale_200_text_light() = captureChat(ChatDesignFixtures.codeBlock(), dark = false, fontScale = 2f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_58_font_scale_200_text_dark() = captureChat(ChatDesignFixtures.codeBlock(), dark = true, fontScale = 2f)

    @Test
    fun chat_59_combined_scale_250_light() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = false,
            fontScale = 2f,
            textSettings =
                TextSettings(
                    textScale = TextScale.OneHundredForty,
                    codeScale = CodeScale.OneHundredTwentyFive,
                ),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_59_combined_scale_250_dark() =
        captureChat(
            ChatDesignFixtures.codeBlock(),
            dark = true,
            fontScale = 2f,
            textSettings =
                TextSettings(
                    textScale = TextScale.OneHundredForty,
                    codeScale = CodeScale.OneHundredTwentyFive,
                ),
        )

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_52_clarification_five_options_dark() =
        captureChat(ChatDesignFixtures.clarificationFiveOptions(), dark = true)

    @Test
    fun chat_60_unknown_run_checking_light() = captureChat(ChatDesignFixtures.unknownChecking(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_60_unknown_run_checking_dark() = captureChat(ChatDesignFixtures.unknownChecking(), dark = true)

    @Test
    fun chat_61_lost_send_restored_light() = captureChat(ChatDesignFixtures.lostSendRestored(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_61_lost_send_restored_dark() = captureChat(ChatDesignFixtures.lostSendRestored(), dark = true)

    @Test
    fun chat_62_lost_send_conflict_light() = captureChat(ChatDesignFixtures.lostSendConflict(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_62_lost_send_conflict_dark() = captureChat(ChatDesignFixtures.lostSendConflict(), dark = true)

    @Test
    fun chat_63_lost_send_original_light() = captureChat(ChatDesignFixtures.lostSendOriginal(), dark = false)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_63_lost_send_original_dark() = captureChat(ChatDesignFixtures.lostSendOriginal(), dark = true)

    @Test
    @Config(qualifiers = "w360dp-h740dp-notnight")
    fun chat_64_lost_send_scale_200_light() {
        captureChat(ChatDesignFixtures.lostSendConflict(), dark = false, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-night")
    fun chat_64_lost_send_scale_200_dark() {
        captureChat(ChatDesignFixtures.lostSendConflict(), dark = true, fontScale = 2f)
    }

    @Test
    fun chat_65_lost_send_scale_250_light() {
        captureChat(
            ChatDesignFixtures.lostSendRestored(),
            dark = false,
            fontScale = 2f,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_65_lost_send_scale_250_dark() {
        captureChat(
            ChatDesignFixtures.lostSendRestored(),
            dark = true,
            fontScale = 2f,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty),
        )
    }

    @Test
    fun chat_66_tool_row_running_light() {
        captureChat(detail = ChatDesignFixtures.toolRowRunning(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_66_tool_row_running_dark() {
        captureChat(detail = ChatDesignFixtures.toolRowRunning(), dark = true)
    }

    @Test
    fun chat_67_tool_row_running_expanded_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowRunning(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-1").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_67_tool_row_running_expanded_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowRunning(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-1").performClick() },
        )
    }

    @Test
    fun chat_68_tool_row_settled_light() {
        captureChat(detail = ChatDesignFixtures.toolRowSettled(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_68_tool_row_settled_dark() {
        captureChat(detail = ChatDesignFixtures.toolRowSettled(), dark = true)
    }

    @Test
    fun chat_69_tool_row_settled_preview_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowSettledPreview(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-3").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_69_tool_row_settled_preview_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowSettledPreview(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-3").performClick() },
        )
    }

    @Test
    fun chat_70_tool_row_error_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowFailed(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-4").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_70_tool_row_error_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowFailed(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-4").performClick() },
        )
    }

    @Test
    fun chat_71_tool_row_cap_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowCapped(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-5").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_71_tool_row_cap_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowCapped(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-5").performClick() },
        )
    }

    @Test
    fun chat_72_tool_row_ended_without_a_result_light() {
        captureChat(detail = ChatDesignFixtures.toolRowEnded(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_72_tool_row_ended_without_a_result_dark() {
        captureChat(detail = ChatDesignFixtures.toolRowEnded(), dark = true)
    }

    @Test
    fun chat_73_tool_rows_arrival_order_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowsInArrivalOrder(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-11").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_73_tool_rows_arrival_order_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowsInArrivalOrder(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-11").performClick() },
        )
    }

    @Test
    fun chat_74_tool_row_scale_200_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowCapped(),
            dark = false,
            fontScale = 2f,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-5").performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_74_tool_row_scale_200_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowCapped(),
            dark = true,
            fontScale = 2f,
            beforeCapture = { composeTestRule.onNodeWithTag("chat-tool-row-call-5").performClick() },
        )
    }

    @Test
    fun chat_75_tool_row_long_name_scale_250_light() {
        captureChat(
            detail = ChatDesignFixtures.toolRowLongName(),
            dark = false,
            fontScale = 2f,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_75_tool_row_long_name_scale_250_dark() {
        captureChat(
            detail = ChatDesignFixtures.toolRowLongName(),
            dark = true,
            fontScale = 2f,
            textSettings = TextSettings(textScale = TextScale.OneHundredForty),
        )
    }

    @Test
    fun chat_76_reasoning_block_live_light() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockLive(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_76_reasoning_block_live_dark() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockLive(), dark = true)
    }

    @Test
    fun chat_77_reasoning_block_settled_light() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockSettled(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_77_reasoning_block_settled_dark() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockSettled(), dark = true)
    }

    @Test
    fun chat_78_reasoning_block_expanded_light() {
        captureChat(
            detail = ChatDesignFixtures.reasoningBlockSettled(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag(reasoningBlockTag()).performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_78_reasoning_block_expanded_dark() {
        captureChat(
            detail = ChatDesignFixtures.reasoningBlockSettled(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag(reasoningBlockTag()).performClick() },
        )
    }

    @Test
    fun chat_79_reasoning_block_scale_200_light() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockLive(), dark = false, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_79_reasoning_block_scale_200_dark() {
        captureChat(detail = ChatDesignFixtures.reasoningBlockLive(), dark = true, fontScale = 2f)
    }

    @Test
    fun chat_80_subagent_row_running_light() {
        captureChat(detail = ChatDesignFixtures.subagentRowRunning(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_80_subagent_row_running_dark() {
        captureChat(detail = ChatDesignFixtures.subagentRowRunning(), dark = true)
    }

    @Test
    fun chat_81_subagent_row_running_expanded_light() {
        captureChat(
            detail = ChatDesignFixtures.subagentRowRunning(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag(SUBAGENT_ROW_TAG).performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_81_subagent_row_running_expanded_dark() {
        captureChat(
            detail = ChatDesignFixtures.subagentRowRunning(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag(SUBAGENT_ROW_TAG).performClick() },
        )
    }

    @Test
    fun chat_82_subagent_row_settled_expanded_light() {
        captureChat(
            detail = ChatDesignFixtures.subagentRowSettled(),
            dark = false,
            beforeCapture = { composeTestRule.onNodeWithTag(SUBAGENT_ROW_TAG).performClick() },
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_82_subagent_row_settled_expanded_dark() {
        captureChat(
            detail = ChatDesignFixtures.subagentRowSettled(),
            dark = true,
            beforeCapture = { composeTestRule.onNodeWithTag(SUBAGENT_ROW_TAG).performClick() },
        )
    }

    @Test
    fun chat_83_subagent_row_without_a_label_light() {
        captureChat(detail = ChatDesignFixtures.subagentRowWithoutALabel(), dark = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night")
    fun chat_83_subagent_row_without_a_label_dark() {
        captureChat(detail = ChatDesignFixtures.subagentRowWithoutALabel(), dark = true)
    }

    private fun reasoningBlockTag(): String =
        "chat-reasoning-block-" + CHAT_REASONING_ROW_KEY_PREFIX + ChatDesignFixtures.runId.value

    private fun captureChat(
        detail: SessionDetailState,
        dark: Boolean,
        fontScale: Float = 1f,
        textSettings: TextSettings = TextSettings(),
        beforeCapture: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                HermesTheme(darkTheme = dark, textSettings = textSettings) {
                    SessionDetailContent(detail = detail, onEvent = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        beforeCapture()
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage()
    }

    private companion object {
        const val SUBAGENT_ROW_TAG = "chat-subagent-row-sub-researcher"
    }
}
