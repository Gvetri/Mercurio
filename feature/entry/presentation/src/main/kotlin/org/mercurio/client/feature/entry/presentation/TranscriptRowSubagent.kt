package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The delegation variant of [TranscriptRow], drawn as the approved design draws it: indented one
 * spacing step under the turn, the branch glyph in the lead slot, the agent label, a state dot
 * before the state word or the duration — never a pill — and the bounded preview behind the same
 * disclosure control the family uses.
 */
@Composable
internal fun SubagentTranscriptRow(
    row: TranscriptRowUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    val colors = transcriptRowColors(row.state)
    val preview = row.preview
    Row(
        modifier =
            modifier
                .padding(start = tokens.spacing.l)
                .fillMaxWidth()
                .drawBehind {
                    drawLine(
                        color = tokens.colorScheme.outlineVariant,
                        start = Offset.Zero,
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                .heightIn(min = CHAT_TOUCH_TARGET)
                .semantics { testTagsAsResourceId = true }
                .testTag("chat-subagent-row-${row.key}")
                .then(
                    if (preview != null) {
                        Modifier.rowDisclosure(
                            kind = TranscriptRowKind.SUBAGENT,
                            expanded = expanded,
                            onToggle = onToggle,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = tokens.spacing.xs),
        verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(TRANSCRIPT_ROW_SUBAGENT_GLYPH_COLUMN), contentAlignment = Alignment.Center) {
            TranscriptRowBranchGlyph(color = colors.glyph)
        }
        Column(modifier = Modifier.weight(1f).padding(start = tokens.spacing.xs)) {
            SubagentRowHead(row = row, colors = colors)
            if (expanded) {
                row.preview?.let { preview -> TranscriptRowPreview(preview = preview, capNote = null) }
            }
        }
        if (preview != null) {
            TranscriptRowDisclosure(expanded = expanded, tint = colors.toggle)
        }
    }
}

@Composable
private fun SubagentRowHead(
    row: TranscriptRowUi,
    colors: TranscriptRowColors,
) {
    val tokens = LocalHermesDesignTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = row.label.resolve(),
            style = MaterialTheme.typography.labelLarge,
            color = colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = tokens.spacing.xs),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(TRANSCRIPT_ROW_STATE_DOT)
                        .background(color = colors.meta, shape = CircleShape),
            )
            Text(
                text = row.meta.resolve(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.meta,
                maxLines = 1,
                modifier = Modifier.padding(start = tokens.spacing.xxs),
            )
        }
    }
}

@Composable
private fun TranscriptRowBranchGlyph(color: Color) {
    Canvas(modifier = Modifier.size(TRANSCRIPT_ROW_GLYPH)) {
        drawPath(
            path = branchPath(size.minDimension),
            color = color,
            style = Stroke(width = TRANSCRIPT_ROW_STROKE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun branchPath(side: Float): Path {
    val scale = side / GLYPH_GRID
    return Path().apply {
        moveTo(BRANCH_STEM_X * scale, BRANCH_TOP_Y * scale)
        lineTo(BRANCH_STEM_X * scale, BRANCH_BEND_Y * scale)
        cubicTo(
            BRANCH_STEM_X * scale,
            BRANCH_ARC_CONTROL_Y * scale,
            BRANCH_ARC_CONTROL_X * scale,
            BRANCH_ARM_Y * scale,
            BRANCH_ARC_END_X * scale,
            BRANCH_ARM_Y * scale,
        )
        lineTo(BRANCH_ARM_END_X * scale, BRANCH_ARM_Y * scale)
        moveTo(BRANCH_HEAD_X * scale, BRANCH_HEAD_TOP_Y * scale)
        lineTo(BRANCH_HEAD_TIP_X * scale, BRANCH_ARM_Y * scale)
        lineTo(BRANCH_HEAD_X * scale, BRANCH_HEAD_BOTTOM_Y * scale)
    }
}

private val TRANSCRIPT_ROW_SUBAGENT_GLYPH_COLUMN = 24.dp

private val TRANSCRIPT_ROW_GLYPH = 16.dp

private val TRANSCRIPT_ROW_STROKE = 1.5.dp

private val TRANSCRIPT_ROW_STATE_DOT = 8.dp

private const val GLYPH_GRID = 24f

private const val BRANCH_STEM_X = 7f

private const val BRANCH_TOP_Y = 4f

private const val BRANCH_BEND_Y = 12f

private const val BRANCH_ARC_CONTROL_Y = 14f

private const val BRANCH_ARC_CONTROL_X = 9f

private const val BRANCH_ARC_END_X = 11f

private const val BRANCH_ARM_Y = 16f

private const val BRANCH_ARM_END_X = 16f

private const val BRANCH_HEAD_X = 14f

private const val BRANCH_HEAD_TIP_X = 16.5f

private const val BRANCH_HEAD_TOP_Y = 13.5f

private const val BRANCH_HEAD_BOTTOM_Y = 18.5f
