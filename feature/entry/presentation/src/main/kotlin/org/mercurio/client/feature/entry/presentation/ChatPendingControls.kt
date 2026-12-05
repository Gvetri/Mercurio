package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import org.mercurio.client.feature.entry.domain.ApprovalChoice
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.RunControlCapabilities

internal fun visiblePendingControls(
    controls: List<PendingControl>,
    runControl: RunControlCapabilities,
): List<PendingControl> =
    controls.filter { control ->
        when (control) {
            is PendingControl.Approval -> runControl.approval
            is PendingControl.Clarification -> runControl.clarify
        }
    }

/**
 * The pending prompts of the current Run: one card per advertised control, in arrival order.
 * A card that the discovered capability table does not authorize is not drawn at all, so an
 * absent optional row never shows a dead control.
 */
@Composable
internal fun ChatPendingControls(
    content: OpenSessionUiState,
    runControl: RunControlCapabilities,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val controls =
        visiblePendingControls(
            controls = content.latestRun?.pendingControls.orEmpty(),
            runControl = runControl,
        )
    if (controls.isEmpty()) return
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        controls.forEach { control ->
            val phase = content.pendingControlPhases[control.promptId] ?: PendingControlPhase.Idle
            when (control) {
                is PendingControl.Approval -> ChatApprovalCard(control, phase, onEvent)
                is PendingControl.Clarification ->
                    ChatClarificationCard(
                        control = control,
                        phase = phase,
                        selection = content.clarificationSelections[control.promptId].orEmpty(),
                        onEvent = onEvent,
                    )
            }
        }
    }
}

@Composable
private fun ChatApprovalCard(
    control: PendingControl.Approval,
    phase: PendingControlPhase,
    onEvent: (EntryUiEvent) -> Unit,
) {
    var confirmingPermanentAllow by remember(control.promptId) { mutableStateOf(false) }
    val enabled = phase == PendingControlPhase.Idle
    PendingCard(modifier = Modifier.testTag("chat-approval-card")) {
        Text(
            text = stringResource(R.string.chat_approval_title),
            style = MaterialTheme.typography.labelLarge,
        )
        ApprovalCommand(control.command)
        control.description?.takeIf(String::isNotBlank)?.let { description ->
            Text(text = description, style = MaterialTheme.typography.bodyMedium)
        }
        PendingCardStatus(control.timeoutSeconds, phase)
        if (enabled) {
            ApprovalChoices(
                control = control,
                onPermanentAllow = { confirmingPermanentAllow = true },
                onEvent = onEvent,
            )
        }
    }
    if (confirmingPermanentAllow) {
        PermanentAllowConfirmation(
            onConfirm = {
                confirmingPermanentAllow = false
                onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = control.promptId,
                        executionGeneration = control.executionGeneration,
                        choice = ApprovalChoice.PERMANENT_ALWAYS,
                    ),
                )
            },
            onDismiss = { confirmingPermanentAllow = false },
        )
    }
}

@Composable
private fun ApprovalCommand(command: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = command,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(LocalHermesDesignTokens.current.spacing.s),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalChoices(
    control: PendingControl.Approval,
    onPermanentAllow: () -> Unit,
    onEvent: (EntryUiEvent) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LocalHermesDesignTokens.current.spacing.xs)) {
        control.choices.forEach { choice ->
            ChatTextControl(
                label = approvalChoiceLabel(choice).resolve(),
                enabled = true,
                onClick = {
                    if (choice == ApprovalChoice.PERMANENT_ALWAYS) {
                        onPermanentAllow()
                    } else {
                        onEvent(
                            EntryUiEvent.ApprovalChoiceClicked(
                                requestId = control.promptId,
                                executionGeneration = control.executionGeneration,
                                choice = choice,
                            ),
                        )
                    }
                },
                modifier = Modifier.testTag("chat-approval-choice-$choice"),
            )
        }
    }
}

@Composable
private fun PermanentAllowConfirmation(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.chat_permanent_allow_title)) },
        text = { Text(text = stringResource(R.string.chat_permanent_allow_body)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            ) {
                Text(text = stringResource(R.string.chat_permanent_allow_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                Text(text = stringResource(R.string.chat_permanent_allow_cancel))
            }
        },
    )
}

@Composable
private fun ChatClarificationCard(
    control: PendingControl.Clarification,
    phase: PendingControlPhase,
    selection: Set<String>,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val enabled = phase == PendingControlPhase.Idle
    PendingCard(modifier = Modifier.testTag("chat-clarification-card")) {
        Text(
            text = stringResource(R.string.chat_clarification_title),
            style = MaterialTheme.typography.labelLarge,
        )
        Text(text = control.question, style = MaterialTheme.typography.bodyMedium)
        if (control.multiSelect) {
            Text(
                text = stringResource(R.string.chat_clarification_multi_select),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PendingCardStatus(control.timeoutSeconds, phase)
        if (enabled) {
            if (control.multiSelect) {
                ClarificationMultiSelect(control, selection, onEvent)
            } else {
                ClarificationSingleSelect(control, onEvent)
            }
        }
    }
}

@Composable
private fun ClarificationMultiSelect(
    control: PendingControl.Clarification,
    selection: Set<String>,
    onEvent: (EntryUiEvent) -> Unit,
) {
    Column {
        control.choices.forEach { choice ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = choice in selection,
                            enabled = true,
                            role = Role.Checkbox,
                            onValueChange = {
                                onEvent(
                                    EntryUiEvent.ClarificationChoiceToggled(
                                        requestId = control.promptId,
                                        choice = choice,
                                    ),
                                )
                            },
                        )
                        .padding(vertical = LocalHermesDesignTokens.current.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = choice in selection, onCheckedChange = null)
                Text(text = choice, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    ChatTextControl(
        label = stringResource(R.string.chat_clarification_submit),
        enabled = selection.isNotEmpty(),
        onClick = {
            onEvent(
                EntryUiEvent.ClarificationSubmitted(
                    requestId = control.promptId,
                    executionGeneration = control.executionGeneration,
                ),
            )
        },
        modifier = Modifier.testTag("chat-clarification-submit"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClarificationSingleSelect(
    control: PendingControl.Clarification,
    onEvent: (EntryUiEvent) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LocalHermesDesignTokens.current.spacing.xs)) {
        control.choices.forEach { choice ->
            ChatTextControl(
                label = choice,
                enabled = true,
                onClick = {
                    onEvent(
                        EntryUiEvent.ClarificationChoiceToggled(
                            requestId = control.promptId,
                            choice = choice,
                        ),
                    )
                    onEvent(
                        EntryUiEvent.ClarificationSubmitted(
                            requestId = control.promptId,
                            executionGeneration = control.executionGeneration,
                        ),
                    )
                },
                modifier = Modifier.testTag("chat-clarification-choice-$choice"),
            )
        }
    }
}
