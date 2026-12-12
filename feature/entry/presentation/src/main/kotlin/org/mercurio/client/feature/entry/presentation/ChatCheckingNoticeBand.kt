package org.mercurio.client.feature.entry.presentation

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

/**
 * The checking notice: the information band between the run line and the composer while the single
 * resolve-unknown check of an unknown Run is in flight. The band carries no action: the check needs
 * none, and the composer's own `[ send ]` stays the surface's only action.
 */
@Composable
internal fun ChatCheckingNoticeBand(
    state: OpenSessionUiState,
    modifier: Modifier = Modifier,
) {
    if (state.unknownRunCheck != UnknownRunCheck.CHECKING) return
    val tokens = LocalHermesDesignTokens.current
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.xs),
        color = tokens.colorScheme.secondaryContainer,
        shape = tokens.shapes.small,
    ) {
        Text(
            text = stringResource(R.string.chat_notice_checking_result),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSecondaryContainer,
            modifier =
                Modifier
                    .padding(tokens.spacing.s)
                    .testTag("conversation-checking-notice")
                    .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
