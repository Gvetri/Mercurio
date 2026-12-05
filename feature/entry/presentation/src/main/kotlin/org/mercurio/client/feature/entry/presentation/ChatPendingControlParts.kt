package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import org.mercurio.client.feature.entry.domain.ApprovalChoice

@Composable
internal fun PendingCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = tokens.elevation.level1,
    ) {
        Column(
            modifier = Modifier.padding(tokens.spacing.m),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            content()
        }
    }
}

@Composable
internal fun PendingCardStatus(
    timeoutSeconds: Int?,
    phase: PendingControlPhase,
) {
    val message =
        when (phase) {
            PendingControlPhase.Sending -> stringResource(R.string.chat_approval_sending)
            PendingControlPhase.Stale -> stringResource(R.string.chat_approval_stale)
            PendingControlPhase.Resolved -> stringResource(R.string.chat_approval_resolved)
            PendingControlPhase.Idle ->
                timeoutSeconds?.let { seconds ->
                    stringResource(R.string.chat_approval_timeout, seconds)
                }
        } ?: return
    Text(
        text = message,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun approvalChoiceLabel(choice: String): UiText =
    when (choice) {
        ApprovalChoice.ONCE -> UiText.Resource(R.string.chat_choice_once)
        ApprovalChoice.SESSION -> UiText.Resource(R.string.chat_choice_session)
        ApprovalChoice.ALWAYS -> UiText.Resource(R.string.chat_choice_always)
        ApprovalChoice.DENY -> UiText.Resource(R.string.chat_choice_deny)
        else -> UiText.Value(choice)
    }
