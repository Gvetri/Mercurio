package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import org.mercurio.client.feature.entry.domain.PendingControlKind
import java.util.Locale

/**
 * The pending prompts in the transcript: the current `pending_controls[]` in arrival order.
 * A prompt is a card inside an assistant row, never a dialog, so the command, the run line and
 * the history stay visible while the reader answers.
 */
@Composable
internal fun ChatPendingCards(
    prompts: List<PendingPromptUiState>,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (prompts.isEmpty()) return
    val tokens = LocalHermesDesignTokens.current
    Column(modifier = modifier.fillMaxWidth()) {
        val activeCount = prompts.count { prompt -> !prompt.stale }
        if (activeCount > 1) {
            Text(
                text = stringResource(R.string.chat_pending_prompts_count, activeCount),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = tokens.spacing.xs),
            )
        }
        prompts.forEach { prompt ->
            ChatPromptRow(prompt = prompt, onEvent = onEvent)
        }
    }
}

@Composable
private fun ChatPromptRow(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.s)) {
        Text(
            text = stringResource(R.string.chat_row_assistant).uppercase(Locale.getDefault()),
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 0.14.em,
            color = tokens.colorScheme.primary,
        )
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = tokens.spacing.xs)
                    .testTag("chat-prompt-${prompt.promptId}"),
            color = tokens.componentColors.inset,
            shape = tokens.shapes.medium,
            border = BorderStroke(1.dp, tokens.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(tokens.spacing.s)) {
                when (prompt.control.kind) {
                    PendingControlKind.APPROVAL -> ApprovalBody(prompt = prompt, onEvent = onEvent)
                    PendingControlKind.CLARIFY -> ClarificationBody(prompt = prompt, onEvent = onEvent)
                }
                PromptTimeoutLabel(prompt = prompt)
                PromptStateLabel(prompt = prompt)
            }
        }
    }
}

@Composable
private fun ApprovalBody(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val control = prompt.control
    PromptKindLabel(text = stringResource(R.string.chat_approval_needed))
    Text(
        text = stringResource(R.string.chat_approval_command_label).uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 0.12.em,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = tokens.spacing.xs),
    )
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.xs),
        color = tokens.colorScheme.surface,
        shape = tokens.shapes.extraSmall,
        border = BorderStroke(1.dp, tokens.colorScheme.outlineVariant),
    ) {
        Text(
            text = control.command.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.xs),
        )
    }
    Text(
        text = control.description.orEmpty(),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.colorScheme.onSurface,
        modifier = Modifier.padding(top = tokens.spacing.xs),
    )
    if (prompt.permanentAllowConfirmationOpen && !prompt.stale) {
        PermanentAllowConfirmation(prompt = prompt, onEvent = onEvent)
    } else if (!prompt.stale) {
        ApprovalChoices(prompt = prompt, onEvent = onEvent)
    }
}

@Composable
private fun PermanentAllowConfirmation(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.s),
        color = tokens.colorScheme.surface,
        shape = tokens.shapes.extraSmall,
        border = BorderStroke(1.dp, tokens.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(tokens.spacing.s)) {
            PromptKindLabel(
                text = stringResource(R.string.chat_approval_permanent_question),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.chat_approval_permanent_description, prompt.control.command.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = tokens.spacing.xs),
            )
            PromptActionRow {
                ChatTextControl(
                    label = stringResource(R.string.chat_approval_permanent_confirm),
                    enabled = !prompt.sending,
                    onClick = { onEvent(EntryUiEvent.PermanentAllowConfirmed(prompt.promptId)) },
                    modifier = Modifier.testTag("chat-prompt-always-allow"),
                )
                ChatTextControl(
                    label = stringResource(R.string.chat_approval_cancel),
                    enabled = !prompt.sending,
                    onClick = { onEvent(EntryUiEvent.PermanentAllowCancelled(prompt.promptId)) },
                    modifier = Modifier.testTag("chat-prompt-always-cancel"),
                )
            }
        }
    }
}

@Composable
private fun ApprovalChoices(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    PromptActionRow(modifier = Modifier.padding(top = tokens.spacing.s)) {
        prompt.control.choices.forEach { choice ->
            ChatTextControl(
                label = approvalChoiceLabel(choice).resolve(),
                enabled = !prompt.sending,
                onClick = { onEvent(EntryUiEvent.ApprovalChoiceClicked(prompt.promptId, choice)) },
                modifier = Modifier.testTag("chat-prompt-choice-$choice"),
            )
        }
    }
}

@Composable
internal fun PromptKindLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 0.12.em,
        fontWeight = FontWeight.Medium,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun PromptTimeoutLabel(prompt: PendingPromptUiState) {
    val tokens = LocalHermesDesignTokens.current
    prompt.control.timeoutSeconds?.let { seconds ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            Text(
                text = stringResource(R.string.chat_prompt_timeout, formatPromptTimeout(seconds)),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.chat_prompt_timeout_note),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PromptStateLabel(prompt: PendingPromptUiState) {
    val tokens = LocalHermesDesignTokens.current
    val text =
        when {
            prompt.sending -> stringResource(R.string.chat_approval_sending)
            prompt.stale -> stringResource(R.string.chat_approval_stale)
            else -> return
        }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .padding(top = tokens.spacing.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptActionRow(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
    ) {
        content()
    }
}

private fun approvalChoiceLabel(choice: String): UiText =
    when (choice) {
        "once" -> UiText.Resource(R.string.chat_approval_run)
        "session" -> UiText.Resource(R.string.chat_approval_allow_session)
        "always" -> UiText.Resource(R.string.chat_approval_always_allow)
        "deny" -> UiText.Resource(R.string.chat_approval_reject)
        else -> UiText.Value(choice)
    }
