package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

/** The clarification card body: the question, its options, and the Skip / Confirm actions. */
@Composable
internal fun ClarificationBody(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    ClarificationHeader(prompt)
    Text(
        text = prompt.control.question.orEmpty(),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.colorScheme.onSurface,
        modifier = Modifier.padding(top = tokens.spacing.xs),
    )
    Column(
        modifier =
            Modifier
                .padding(top = tokens.spacing.s)
                .then(if (prompt.control.multiSelect) Modifier else Modifier.selectableGroup()),
    ) {
        prompt.control.choices.forEach { option ->
            ClarificationOption(
                prompt = prompt,
                option = option,
                onEvent = onEvent,
            )
        }
    }
    ClarificationActions(prompt = prompt, onEvent = onEvent)
}

@Composable
private fun ClarificationHeader(prompt: PendingPromptUiState) {
    val tokens = LocalHermesDesignTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        PromptKindLabel(text = stringResource(R.string.chat_clarification), modifier = Modifier.weight(1f))
        Text(
            text =
                stringResource(
                    if (prompt.control.multiSelect) {
                        R.string.chat_clarification_select_all
                    } else {
                        R.string.chat_clarification_pick_one
                    },
                ),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClarificationActions(
    prompt: PendingPromptUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.xs)) {
        Text(
            text = stringResource(R.string.chat_clarification_count),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurfaceVariant,
        )
        if (!prompt.stale) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                ChatTextControl(
                    label = stringResource(R.string.chat_clarification_skip),
                    enabled = !prompt.sending,
                    onClick = { onEvent(EntryUiEvent.ClarificationSkipClicked(prompt.promptId)) },
                    modifier = Modifier.testTag("chat-prompt-clarify-skip"),
                )
                ChatTextControl(
                    label = stringResource(R.string.chat_clarification_confirm),
                    enabled = !prompt.sending && prompt.selectedChoices.isNotEmpty(),
                    onClick = { onEvent(EntryUiEvent.ClarificationConfirmClicked(prompt.promptId)) },
                    modifier = Modifier.testTag("chat-prompt-clarify-confirm"),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ClarificationOption(
    prompt: PendingPromptUiState,
    option: String,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val selected = option in prompt.selectedChoices
    val selectedColors =
        if (selected) {
            tokens.colorScheme.primaryContainer to tokens.colorScheme.onPrimaryContainer
        } else {
            tokens.componentColors.inset to tokens.colorScheme.onSurface
        }
    val enabled = !prompt.sending && !prompt.stale
    val toggle =
        if (prompt.control.multiSelect) {
            Modifier.toggleable(
                value = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onEvent(EntryUiEvent.ClarificationOptionToggled(prompt.promptId, option)) },
            )
        } else {
            Modifier.selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { onEvent(EntryUiEvent.ClarificationOptionToggled(prompt.promptId, option)) },
            )
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(selectedColors.first, tokens.shapes.extraSmall)
                .heightIn(min = CHAT_TOUCH_TARGET)
                .then(toggle)
                .padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.xs)
                .testTag("chat-prompt-option-$option"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = clarificationMark(prompt = prompt, selected = selected),
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) selectedColors.second else tokens.colorScheme.primary,
            modifier = Modifier.width(CHAT_CLARIFY_MARKER_WIDTH),
        )
        Text(
            text = option,
            style = MaterialTheme.typography.bodyMedium,
            color = selectedColors.second,
        )
    }
}

private fun clarificationMark(
    prompt: PendingPromptUiState,
    selected: Boolean,
): String =
    when {
        !selected -> "[ ]"
        prompt.control.multiSelect -> "[x]"
        else -> "[•]"
    }

internal fun formatPromptTimeout(seconds: Int): String =
    String.format(Locale.ROOT, "%d:%02d", seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)

private val CHAT_CLARIFY_MARKER_WIDTH = 28.dp

private const val SECONDS_PER_MINUTE = 60
