package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.takeOrElse

/**
 * The reasoning variant of [TranscriptRow]: one text control that reads
 * `reasoning preview · <state>` with a chevron that points down while the preview is closed and up
 * once it opens, and the bounded preview under it. The whole control is the 48 dp target, so the
 * label itself opens the block; the collapsed preview keeps one clamped line, and the open one
 * shows the bounded text the Gateway sent inside its own scroll.
 */
@Composable
internal fun ReasoningTranscriptRow(
    row: TranscriptRowUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    val colors = transcriptRowColors(row.state)
    Column(modifier = modifier.fillMaxWidth().padding(vertical = tokens.spacing.xxs)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = CHAT_TOUCH_TARGET)
                    .semantics { testTagsAsResourceId = true }
                    .testTag("chat-reasoning-block-${row.key}")
                    .rowDisclosure(
                        kind = TranscriptRowKind.REASONING,
                        expanded = expanded,
                        onToggle = onToggle,
                    ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.chat_reasoning_control, row.label.resolve(), row.meta.resolve()),
                style = MaterialTheme.typography.labelLarge,
                color = colors.glyph,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier =
                    Modifier
                        .size(TRANSCRIPT_ROW_CHEVRON)
                        .rotate(if (expanded) CHEVRON_FLIP_DEGREES else 0f),
                tint = colors.glyph,
            )
        }
        row.preview?.let { preview ->
            if (expanded) {
                ReasoningBlockExpanded(text = preview)
            } else {
                ReasoningBlockCollapsed(text = preview)
            }
        }
    }
}

@Composable
private fun ReasoningBlockCollapsed(text: String) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.xxs),
    )
}

@Composable
private fun ReasoningBlockExpanded(text: String) {
    val tokens = LocalHermesDesignTokens.current
    val body = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val cap =
        with(density) {
            val lineHeight = body.lineHeight.takeOrElse { body.fontSize }
            (lineHeight * REASONING_BLOCK_LINES.toFloat()).toDp()
        }
    Text(
        text = text,
        style = body,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = tokens.spacing.xxs)
                .heightIn(max = cap)
                .verticalScroll(rememberScrollState()),
    )
}

private const val REASONING_BLOCK_LINES = 12

private const val CHEVRON_FLIP_DEGREES = 180f
