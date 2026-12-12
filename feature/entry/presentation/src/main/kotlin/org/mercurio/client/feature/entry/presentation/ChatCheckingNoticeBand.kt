package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/**
 * The checking notice: the square information band between the run line and the composer while the
 * single resolve-unknown check of an unknown Run is in flight. The band carries the InlineBanner
 * information tone: `surface-container-low` in the light theme, `surface-container-high` in the
 * dark theme, and `on-surface-variant` text. Its leading spinner is the only activity cue the band
 * needs, and it carries no action: the check needs none, and the composer's own `[ send ]` stays
 * the surface's only action.
 */
@Composable
internal fun ChatCheckingNoticeBand(
    state: OpenSessionUiState,
    modifier: Modifier = Modifier,
) {
    if (state.unknownRunCheck != UnknownRunCheck.CHECKING) return
    val tokens = LocalHermesDesignTokens.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.xs)
                .background(informationTone(tokens))
                .padding(tokens.spacing.s)
                .testTag("conversation-checking-notice"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        ChatSpinner(modifier = Modifier.testTag("conversation-checking-spinner"))
        Text(
            text = stringResource(R.string.chat_notice_checking_result),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private fun informationTone(tokens: HermesDesignTokens): Color =
    if (tokens.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE) {
        tokens.colorScheme.surfaceContainerHigh
    } else {
        tokens.colorScheme.surfaceContainerLow
    }

private const val DARK_SURFACE_LUMINANCE = 0.5f
