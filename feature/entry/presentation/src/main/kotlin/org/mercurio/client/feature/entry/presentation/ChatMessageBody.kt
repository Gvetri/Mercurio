package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One Message body: the Markdown blocks the shell renders, folded after twelve rendered lines the
 * way the approved design draws a long Message. The folded height is twelve times the active
 * body-large line height, so the fold follows the scale instead of a fixed number of points. The
 * fold discloses itself only when the rendered body passes that height, and it announces its state
 * through the control's label. A row the Run is still writing never folds: its newest line must
 * stay on screen.
 */
@Composable
internal fun ChatMessageBody(
    row: ChatRow,
    callbacks: ChatCallbacks,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(row.id) { mutableStateOf(false) }
    val foldCapPx = chatFoldCapPx(MaterialTheme.typography.bodyLarge, LocalDensity.current)
    val overflow = remember(row.id) { mutableStateOf(false) }
    val foldable = overflow.value && !row.streaming
    Column(modifier = modifier.fillMaxWidth()) {
        ChatFoldedSurface(
            folded = foldable && !expanded,
            capPx = foldCapPx,
            onOverflow = { overflow.value = it },
        ) {
            row.body?.let { content ->
                MarkdownContent(
                    markdown = content,
                    actions = callbacks.actions,
                    blockSpacing = LocalHermesDesignTokens.current.proseParagraphGap,
                    onTableExpand = callbacks.onTableExpand,
                )
            }
            if (row.streaming) ChatStreamingCaret(modifier = Modifier.padding(top = 2.dp))
        }
        if (foldable) {
            ChatTextControl(
                label =
                    stringResource(
                        if (expanded) R.string.chat_show_less else R.string.chat_show_more,
                    ),
                enabled = true,
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("chat-fold-${row.id}"),
            )
        }
    }
}

@Composable
private fun ChatFoldedSurface(
    folded: Boolean,
    capPx: Float,
    onOverflow: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = if (folded) with(density) { capPx.toDp() } else Dp.Infinity)
                .clipToBounds(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .measureOverflowPast(capPx, onOverflow),
        ) {
            content()
        }
    }
}

private const val OVERFLOW_TOLERANCE_PX = 0.5f

private fun Modifier.measureOverflowPast(
    capPx: Float,
    onOverflow: (Boolean) -> Unit,
): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
        onOverflow(placeable.height - capPx > OVERFLOW_TOLERANCE_PX)
        val height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(placeable.width, height) { placeable.placeRelative(0, 0) }
    }
