package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSpacing

private enum class TextChoiceMenu {
    TextFont,
    CodeFont,
    TextSize,
    CodeSize,
    Spacing,
}

private class TextChoiceOptions<T>(
    val key: TextChoiceMenu,
    val items: List<T>,
    val current: T,
    val labelOf: @Composable (T) -> String,
    val tagOf: (T) -> String,
)

private class TextMenuState(
    val openMenu: TextChoiceMenu?,
    val onToggle: (TextChoiceMenu) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * The Appearance section: the Text block with its five choice rows, the live type preview and the
 * reset action, placed under the Media section as the approved design page composes it. No icon
 * row: one shipped icon needs no switcher. Each row keeps its label and current value behind its
 * open menu; at most one menu is open at a time, the menu is a sibling of the clickable row
 * inside the choice anchor and marks exactly one choice with a fixed 24 dp column. The preview
 * shows prose with inline code, a code block and a label: the code block follows the code step
 * alone, prose and label follow the text step, and the preview adds no control. The preview is the
 * approved page's preview container: a surface closed by a top hairline, sixteen dp of padding and
 * a fixed sixteen dp slot gap that the spacing step never moves. Its inline code and code block sit
 * on the code surface, the code block carries the outline hairline at the medium shape, and its
 * label is plain mono in the variant on-surface colour.
 */
@Composable
internal fun SettingsAppearanceSection(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    var openMenu by remember { mutableStateOf<TextChoiceMenu?>(null) }
    val menu =
        TextMenuState(
            openMenu = openMenu,
            onToggle = { key -> openMenu = if (openMenu == key) null else key },
            onDismiss = { openMenu = null },
        )
    Column(modifier = Modifier.semantics { testTagsAsResourceId = true }) {
        SettingsSectionHeader(stringResource(R.string.settings_section_appearance))
        SettingsSectionHeader(stringResource(R.string.settings_section_text))
        TextFontRow(settings = state.textSettings, menu = menu, onEvent = onEvent)
        CodeFontRow(settings = state.textSettings, menu = menu, onEvent = onEvent)
        TextSizeRow(settings = state.textSettings, menu = menu, onEvent = onEvent)
        CodeSizeRow(settings = state.textSettings, menu = menu, onEvent = onEvent)
        SpacingRow(settings = state.textSettings, menu = menu, onEvent = onEvent)
        SettingsTypePreview()
        SettingsActionRow(
            label = stringResource(R.string.settings_text_reset),
            enabled = !state.textSettings.isDefault,
            onClick = { onEvent(EntryUiEvent.ResetTextSettingsClicked) },
        )
    }
}

@Composable
private fun TextFontRow(
    settings: TextSettings,
    menu: TextMenuState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    TextChoiceRow(
        options =
            TextChoiceOptions(
                key = TextChoiceMenu.TextFont,
                items = TextFont.entries.toList(),
                current = settings.textFont,
                labelOf = {
                    when (it) {
                        TextFont.PlexSans -> stringResource(R.string.settings_font_plex_sans)
                        TextFont.PlexMono -> stringResource(R.string.settings_font_plex_mono)
                        TextFont.SystemSans -> stringResource(R.string.settings_font_system_sans)
                    }
                },
                tagOf = { "text-font-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_text_font_row),
        tag = SETTINGS_TEXT_FONT_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.TextFontChanged(it)) },
    )
}

@Composable
private fun CodeFontRow(
    settings: TextSettings,
    menu: TextMenuState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    TextChoiceRow(
        options =
            TextChoiceOptions(
                key = TextChoiceMenu.CodeFont,
                items = CodeFont.entries.toList(),
                current = settings.codeFont,
                labelOf = {
                    when (it) {
                        CodeFont.PlexMono -> stringResource(R.string.settings_font_plex_mono)
                        CodeFont.SystemMono -> stringResource(R.string.settings_font_system_mono)
                    }
                },
                tagOf = { "code-font-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_code_font_row),
        tag = SETTINGS_CODE_FONT_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.CodeFontChanged(it)) },
    )
}

@Composable
private fun TextSizeRow(
    settings: TextSettings,
    menu: TextMenuState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    TextChoiceRow(
        options =
            TextChoiceOptions(
                key = TextChoiceMenu.TextSize,
                items = TextScale.entries.toList(),
                current = settings.textScale,
                labelOf = { stringResource(R.string.settings_size_percent, it.percent) },
                tagOf = { "text-size-${it.percent}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_text_size_row),
        tag = SETTINGS_TEXT_SIZE_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.TextScaleChanged(it)) },
    )
}

@Composable
private fun CodeSizeRow(
    settings: TextSettings,
    menu: TextMenuState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    TextChoiceRow(
        options =
            TextChoiceOptions(
                key = TextChoiceMenu.CodeSize,
                items = CodeScale.entries.toList(),
                current = settings.codeScale,
                labelOf = { stringResource(R.string.settings_size_percent, it.percent) },
                tagOf = { "code-size-${it.percent}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_code_size_row),
        tag = SETTINGS_CODE_SIZE_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.CodeScaleChanged(it)) },
    )
}

@Composable
private fun SpacingRow(
    settings: TextSettings,
    menu: TextMenuState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    TextChoiceRow(
        options =
            TextChoiceOptions(
                key = TextChoiceMenu.Spacing,
                items = TextSpacing.entries.toList(),
                current = settings.spacing,
                labelOf = {
                    when (it) {
                        TextSpacing.Compact -> stringResource(R.string.settings_spacing_compact)
                        TextSpacing.Normal -> stringResource(R.string.settings_spacing_normal)
                        TextSpacing.Relaxed -> stringResource(R.string.settings_spacing_relaxed)
                    }
                },
                tagOf = { "spacing-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_spacing_row),
        tag = SETTINGS_SPACING_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.TextSpacingChanged(it)) },
    )
}

@Composable
private fun <T> TextChoiceRow(
    options: TextChoiceOptions<T>,
    menu: TextMenuState,
    label: String,
    tag: String,
    onPick: (T) -> Unit,
) {
    val expanded = menu.openMenu == options.key
    val value = options.labelOf(options.current)
    val tokens = LocalHermesDesignTokens.current
    val choiceMark = stringResource(R.string.settings_choice_mark)
    Box {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(tag)
                    .heightIn(min = SETTINGS_ROW_HEIGHT)
                    .clickable(role = Role.Button, onClick = { menu.onToggle(options.key) })
                    .padding(vertical = tokens.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(modifier = Modifier.width(SETTINGS_CHOICE_MARK_COLUMN_WIDTH)) {
                Text(text = choiceMark, style = MaterialTheme.typography.labelMedium)
            }
        }
        TextChoiceMenu(
            options = options,
            expanded = expanded,
            menuMark = stringResource(R.string.settings_text_menu_mark),
            onDismiss = menu.onDismiss,
            onPick = onPick,
        )
    }
}

@Composable
private fun <T> TextChoiceMenu(
    options: TextChoiceOptions<T>,
    expanded: Boolean,
    menuMark: String,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        options.items.forEach { choice ->
            DropdownMenuItem(
                text = { Text(text = options.labelOf(choice)) },
                leadingIcon = {
                    Box(modifier = Modifier.width(SETTINGS_CHOICE_MARK_COLUMN_WIDTH)) {
                        if (choice == options.current) {
                            Text(text = menuMark, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                onClick = {
                    onPick(choice)
                    onDismiss()
                },
                modifier = Modifier.testTag(options.tagOf(choice)),
            )
        }
    }
}

@Composable
private fun SettingsTypePreview() {
    val tokens = LocalHermesDesignTokens.current
    val prose =
        buildAnnotatedString {
            append(stringResource(R.string.settings_text_preview_prose_start))
            withStyle(
                SpanStyle(
                    fontFamily = tokens.codeStyle.fontFamily,
                    background = tokens.syntaxColors.codeSurface,
                ),
            ) {
                append(stringResource(R.string.settings_text_preview_inline_code))
            }
            append(stringResource(R.string.settings_text_preview_prose_end))
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(SETTINGS_TYPE_PREVIEW_TAG)
                .background(tokens.colorScheme.surface),
    ) {
        HorizontalDivider(thickness = 1.dp, color = tokens.colorScheme.outlineVariant)
        Column(
            modifier = Modifier.padding(tokens.spacing.l),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.l),
        ) {
            Text(
                text = prose,
                style = tokens.typography.bodyLarge,
                modifier = Modifier.testTag(SETTINGS_PREVIEW_PROSE_TAG),
            )
            SettingsPreviewCodeBlock()
            Text(
                text = stringResource(R.string.settings_text_preview_label),
                style = tokens.typography.labelLarge.copy(color = tokens.colorScheme.onSurfaceVariant),
                modifier = Modifier.testTag(SETTINGS_PREVIEW_LABEL_TAG),
            )
        }
    }
}

@Composable
private fun SettingsPreviewCodeBlock() {
    val tokens = LocalHermesDesignTokens.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.medium)
                .background(tokens.syntaxColors.codeSurface)
                .border(1.dp, tokens.colorScheme.outlineVariant, tokens.shapes.medium)
                .padding(tokens.spacing.m),
    ) {
        Text(
            text = stringResource(R.string.settings_text_preview_code),
            style = tokens.codeStyle,
            modifier = Modifier.testTag(SETTINGS_PREVIEW_CODE_TAG),
        )
    }
}

internal const val SETTINGS_TEXT_FONT_ROW_TAG = "settings-text-font-row"
internal const val SETTINGS_CODE_FONT_ROW_TAG = "settings-code-font-row"
internal const val SETTINGS_TEXT_SIZE_ROW_TAG = "settings-text-size-row"
internal const val SETTINGS_CODE_SIZE_ROW_TAG = "settings-code-size-row"
internal const val SETTINGS_SPACING_ROW_TAG = "settings-spacing-row"
internal const val SETTINGS_TYPE_PREVIEW_TAG = "settings-type-preview"
internal const val SETTINGS_PREVIEW_PROSE_TAG = "settings-preview-prose"
internal const val SETTINGS_PREVIEW_CODE_TAG = "settings-preview-code"
internal const val SETTINGS_PREVIEW_LABEL_TAG = "settings-preview-label"

private val SETTINGS_CHOICE_MARK_COLUMN_WIDTH = 24.dp
