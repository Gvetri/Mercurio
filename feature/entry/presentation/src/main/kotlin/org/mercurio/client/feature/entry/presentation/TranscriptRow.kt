package org.mercurio.client.feature.entry.presentation

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.takeOrElse

/**
 * The base of the run-event row family, drawn as the approved design draws it: a 24 dp state
 * glyph column, the label, the state or duration meta, a 48 dp disclosure control and the bounded
 * preview. The glyph carries the state, only the running row takes the accent, and a failure is an
 * 8 dp dot in the error role rather than an exclamation mark. The row keeps its one-line header
 * and its arrival slot: expanding it changes no transcript item, so it never moves a reader.
 *
 * The reasoning block is the family's second variant: one text control that reads
 * `reasoning preview · <state>` with a chevron that points down while closed and up once open, and
 * the bounded preview under it. The whole control is the 48 dp target, so the label itself opens
 * the block. The delegation row is the third: an indented child row with a branch glyph and a state
 * dot before the state word or the duration.
 */
@Composable
internal fun TranscriptRow(
    row: TranscriptRowUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (row.kind) {
        TranscriptRowKind.TOOL ->
            ToolTranscriptRow(row = row, expanded = expanded, onToggle = onToggle, modifier = modifier)
        TranscriptRowKind.REASONING ->
            ReasoningTranscriptRow(row = row, expanded = expanded, onToggle = onToggle, modifier = modifier)
        TranscriptRowKind.SUBAGENT ->
            SubagentTranscriptRow(row = row, expanded = expanded, onToggle = onToggle, modifier = modifier)
    }
}

@Composable
private fun ToolTranscriptRow(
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
                .testTag("chat-tool-row-${row.key}")
                .then(
                    if (preview !=
                        null
                    ) {
                        Modifier.rowDisclosure(
                            kind = TranscriptRowKind.TOOL,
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
        Box(modifier = Modifier.width(TRANSCRIPT_ROW_GLYPH_COLUMN), contentAlignment = Alignment.Center) {
            TranscriptRowGlyph(state = row.state, color = colors.glyph)
        }
        Column(modifier = Modifier.weight(1f).padding(start = tokens.spacing.xs)) {
            TranscriptRowHead(row = row, colors = colors)
            if (expanded) {
                row.preview?.let { preview -> TranscriptRowPreview(preview = preview, capNote = row.capNote) }
            }
        }
        if (preview != null) {
            TranscriptRowDisclosure(expanded = expanded, tint = colors.toggle)
        }
    }
}

/**
 * The rows of one assistant turn, in arrival order. The disclosure state is keyed on the row key,
 * never on the Message id, so settling a row or writing more answer leaves an opened row open.
 */
@Composable
internal fun TranscriptRows(
    rows: List<TranscriptRowUi>,
    modifier: Modifier = Modifier,
) {
    val openRows = remember { mutableStateMapOf<String, Boolean>() }
    Column(modifier = modifier.fillMaxWidth()) {
        rows.forEach { row ->
            key(row.key) {
                TranscriptRow(
                    row = row,
                    expanded = openRows[row.key] == true,
                    onToggle = { openRows[row.key] = openRows[row.key] != true },
                )
            }
        }
    }
}

@Composable
private fun TranscriptRowHead(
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
        Text(
            text = row.meta.resolve(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.meta,
            maxLines = 1,
            modifier = Modifier.padding(start = tokens.spacing.xs),
        )
    }
}

@Composable
internal fun TranscriptRowPreview(
    preview: String,
    capNote: UiText?,
) {
    val tokens = LocalHermesDesignTokens.current
    val body = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    val cap =
        with(density) {
            val lineHeight = body.lineHeight.takeOrElse { body.fontSize }
            (lineHeight * TRANSCRIPT_ROW_PREVIEW_LINES.toFloat()).toDp()
        }
    Text(
        text = preview,
        style = body,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = tokens.spacing.xxs)
                .heightIn(max = cap)
                .verticalScroll(rememberScrollState()),
    )
    capNote?.let { note ->
        Text(
            text = note.resolve(),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = tokens.spacing.xxs),
        )
    }
}

@Composable
internal fun TranscriptRowDisclosure(
    expanded: Boolean,
    tint: Color,
) {
    Box(modifier = Modifier.width(TRANSCRIPT_ROW_CHEVRON_COLUMN).heightIn(min = TRANSCRIPT_ROW_CHEVRON_COLUMN)) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(TRANSCRIPT_ROW_CHEVRON)
                    .rotate(if (expanded) CHEVRON_OPEN_DEGREES else 0f),
            tint = tint,
        )
    }
}

internal fun Modifier.rowDisclosure(
    kind: TranscriptRowKind,
    expanded: Boolean,
    onToggle: () -> Unit,
): Modifier =
    composed {
        val description = stringResource(kind.disclosureLabel(expanded))
        semantics {
            contentDescription = description
        }.clickable(role = Role.Button, onClick = onToggle)
    }

@StringRes
internal fun TranscriptRowKind.disclosureLabel(expanded: Boolean): Int =
    when (this) {
        TranscriptRowKind.TOOL ->
            if (expanded) R.string.chat_tool_row_hide_preview else R.string.chat_tool_row_show_preview
        TranscriptRowKind.REASONING ->
            if (expanded) R.string.chat_reasoning_hide_preview else R.string.chat_reasoning_show_preview
        TranscriptRowKind.SUBAGENT ->
            if (expanded) {
                R.string.chat_subagent_row_hide_preview
            } else {
                R.string.chat_subagent_row_show_preview
            }
    }

@Composable
private fun TranscriptRowGlyph(
    state: TranscriptRowState,
    color: Color,
) {
    Canvas(modifier = Modifier.size(TRANSCRIPT_ROW_GLYPH)) {
        val stroke = TRANSCRIPT_ROW_STROKE.toPx()
        when (state) {
            TranscriptRowState.RUNNING ->
                drawCircle(
                    color = color,
                    radius = (size.minDimension - stroke) / 2f,
                    style =
                        Stroke(
                            width = stroke,
                            pathEffect =
                                PathEffect.dashPathEffect(
                                    floatArrayOf(size.minDimension * DASH_ON, size.minDimension * DASH_OFF),
                                ),
                        ),
                )
            TranscriptRowState.SETTLED ->
                drawPath(
                    path = checkPath(size.minDimension),
                    color = color,
                    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            TranscriptRowState.FAILED -> drawCircle(color = color, radius = size.minDimension / 2f)
            TranscriptRowState.ENDED_WITHOUT_RESULT ->
                drawLine(
                    color = color,
                    start = Offset(size.width * DASH_LINE_START, size.height / 2f),
                    end = Offset(size.width * DASH_LINE_END, size.height / 2f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
        }
    }
}

internal data class TranscriptRowColors(
    val glyph: Color,
    val label: Color,
    val meta: Color,
    val toggle: Color,
)

@Composable
internal fun transcriptRowColors(state: TranscriptRowState): TranscriptRowColors {
    val tokens = LocalHermesDesignTokens.current
    val quiet = tokens.colorScheme.onSurfaceVariant
    return when (state) {
        TranscriptRowState.RUNNING ->
            TranscriptRowColors(
                glyph = tokens.colorScheme.primary,
                label = tokens.colorScheme.primary,
                meta = tokens.colorScheme.primary,
                toggle = tokens.colorScheme.primary,
            )
        TranscriptRowState.SETTLED ->
            TranscriptRowColors(
                glyph = quiet,
                label = tokens.colorScheme.onSurface,
                meta = quiet,
                toggle = quiet,
            )
        TranscriptRowState.FAILED ->
            TranscriptRowColors(
                glyph = tokens.colorScheme.error,
                label = tokens.colorScheme.onSurface,
                meta = tokens.colorScheme.error,
                toggle = tokens.colorScheme.error,
            )
        TranscriptRowState.ENDED_WITHOUT_RESULT ->
            TranscriptRowColors(glyph = quiet, label = quiet, meta = quiet, toggle = quiet)
    }
}

private fun checkPath(side: Float): Path {
    val scale = side / GLYPH_GRID
    return Path().apply {
        moveTo(CHECK_START_X * scale, CHECK_START_Y * scale)
        lineTo(CHECK_ELBOW_X * scale, CHECK_ELBOW_Y * scale)
        lineTo(CHECK_END_X * scale, CHECK_END_Y * scale)
    }
}

private val TRANSCRIPT_ROW_GLYPH_COLUMN = 24.dp

private val TRANSCRIPT_ROW_GLYPH = 16.dp

internal val TRANSCRIPT_ROW_CHEVRON = 20.dp

private val TRANSCRIPT_ROW_CHEVRON_COLUMN = 24.dp

private val TRANSCRIPT_ROW_STROKE = 1.5.dp

private const val TRANSCRIPT_ROW_PREVIEW_LINES = 6

private const val CHEVRON_OPEN_DEGREES = 90f

private const val GLYPH_GRID = 24f

private const val DASH_ON = 7f / GLYPH_GRID

private const val DASH_OFF = 5f / GLYPH_GRID

private const val DASH_LINE_START = 0.25f

private const val DASH_LINE_END = 0.75f

private const val CHECK_START_X = 5f

private const val CHECK_START_Y = 12.5f

private const val CHECK_ELBOW_X = 9.5f

private const val CHECK_ELBOW_Y = 17f

private const val CHECK_END_X = 19f

private const val CHECK_END_Y = 7f
