package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.util.Locale

/**
 * The failure notice: the square error band in the same slot as the checking notice, directly
 * between the run line and the composer. The check closes the checking notice and this band takes
 * its place in one state change, so nothing moves and nothing flickers.
 *
 * The band carries the InlineBanner error tone, an explanation and at most one action. Its copy
 * comes from the composer: the failed text restored into an empty composer, or the reader's new
 * text kept with the failed text behind the one control. The control appears only while something
 * is hidden, and the open original draws the card grammar the design fixes for a quoted block.
 */
@Composable
internal fun ChatLostSendNotice(
    state: OpenSessionUiState,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lost = state.lostSend ?: return
    val copy = state.lostSendCopy() ?: return
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.xs)
                .background(tokens.colorScheme.errorContainer)
                .padding(tokens.spacing.s)
                .testTag("conversation-lost-send-notice"),
    ) {
        Text(
            text = stringResource(copy.messageRes()),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onErrorContainer,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
        )
        if (copy == ChatLostSendCopy.CONFLICT) {
            ChatTextControl(
                label =
                    stringResource(
                        if (lost.originalVisible) {
                            R.string.chat_notice_hide_original
                        } else {
                            R.string.chat_notice_show_original
                        },
                    ),
                enabled = true,
                onClick = { onEvent(EntryUiEvent.ToggleLostSendOriginalClicked) },
                modifier =
                    Modifier
                        .align(Alignment.End)
                        .testTag("conversation-lost-send-control"),
                color = tokens.colorScheme.onErrorContainer,
            )
        }
        if (copy == ChatLostSendCopy.CONFLICT && lost.originalVisible) {
            ChatLostSendOriginal(text = lost.text)
        }
    }
}

@Composable
private fun ChatLostSendOriginal(text: String) {
    val tokens = LocalHermesDesignTokens.current
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = tokens.spacing.xs)
                .testTag("conversation-lost-send-original-block"),
        color = tokens.colorScheme.surface,
        shape = tokens.shapes.extraSmall,
        border = BorderStroke(1.dp, tokens.colorScheme.outlineVariant),
    ) {
        Column(
            modifier =
                Modifier.padding(
                    horizontal = tokens.spacing.s,
                    vertical = tokens.spacing.xs,
                ),
        ) {
            Text(
                text = stringResource(R.string.chat_original_message_label).uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.12.em,
                color = tokens.colorScheme.onSurfaceVariant,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colorScheme.onSurface,
                modifier = Modifier.padding(top = tokens.spacing.xxs),
            )
        }
    }
}

private fun ChatLostSendCopy.messageRes(): Int =
    when (this) {
        ChatLostSendCopy.RESTORED -> R.string.chat_notice_send_lost_restored
        ChatLostSendCopy.CONFLICT -> R.string.chat_notice_send_lost_conflict
    }
