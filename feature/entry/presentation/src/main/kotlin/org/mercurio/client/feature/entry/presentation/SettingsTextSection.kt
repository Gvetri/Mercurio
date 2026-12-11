package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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

/** The five choice menus of the Text block; at most one is open at a time. */
private enum class TextChoiceMenu {
    TextFont,
    CodeFont,
    TextSize,
    CodeSize,
    Spacing,
}

/** The choices of one row: which menu it opens, its values, the current one, and the copy. */
private class TextChoiceOptions<T>(
    val key: TextChoiceMenu,
    val items: List<T>,
    val current: T,
    val labelOf: @Composable (T) -> String,
    val tagOf: (T) -> String,
)

/** Which menu is open, with the two transitions the rows drive. */
private class TextMenuState(
    val openMenu: TextChoiceMenu?,
    val onToggle: (TextChoiceMenu) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * The Appearance section: the Text block with its five choice rows, the live type preview and the
 * reset action, placed under the Media section as the approved design page composes it. No icon
 * row: one shipped icon needs no switcher.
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
                labelOf = { it.displayLabel() },
                tagOf = { "text-font-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_text_font_row),
        value = settings.textFont.displayLabel(),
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
                labelOf = { it.displayLabel() },
                tagOf = { "code-font-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_code_font_row),
        value = settings.codeFont.displayLabel(),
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
        value = stringResource(R.string.settings_size_percent, settings.textScale.percent),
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
        value = stringResource(R.string.settings_size_percent, settings.codeScale.percent),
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
                labelOf = { it.displayLabel() },
                tagOf = { "spacing-${it.persistedKey}" },
            ),
        menu = menu,
        label = stringResource(R.string.settings_spacing_row),
        value = settings.spacing.displayLabel(),
        tag = SETTINGS_SPACING_ROW_TAG,
        onPick = { onEvent(EntryUiEvent.TextSpacingChanged(it)) },
    )
}

/**
 * A choice row with its single-select menu: the row keeps its label and current value behind the
 * open menu, and the menu is a sibling of the clickable row inside the choice anchor. The menu
 * marks exactly one choice with a fixed 24 dp marker column.
 */
@Composable
private fun <T> TextChoiceRow(
    options: TextChoiceOptions<T>,
    menu: TextMenuState,
    label: String,
    value: String,
    tag: String,
    onPick: (T) -> Unit,
) {
    val expanded = menu.openMenu == options.key
    val tokens = LocalHermesDesignTokens.current
    val choiceMark = stringResource(R.string.settings_choice_mark)
    val menuMark = stringResource(R.string.settings_text_menu_mark)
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
        DropdownMenu(expanded = expanded, onDismissRequest = menu.onDismiss) {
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
                        menu.onDismiss()
                    },
                    modifier = Modifier.testTag(options.tagOf(choice)),
                )
            }
        }
    }
}

@Composable
private fun TextFont.displayLabel(): String =
    when (this) {
        TextFont.PlexSans -> stringResource(R.string.settings_font_plex_sans)
        TextFont.PlexMono -> stringResource(R.string.settings_font_plex_mono)
        TextFont.SystemSans -> stringResource(R.string.settings_font_system_sans)
    }

@Composable
private fun CodeFont.displayLabel(): String =
    when (this) {
        CodeFont.PlexMono -> stringResource(R.string.settings_font_plex_mono)
        CodeFont.SystemMono -> stringResource(R.string.settings_font_system_mono)
    }

@Composable
private fun TextSpacing.displayLabel(): String =
    when (this) {
        TextSpacing.Compact -> stringResource(R.string.settings_spacing_compact)
        TextSpacing.Normal -> stringResource(R.string.settings_spacing_normal)
        TextSpacing.Relaxed -> stringResource(R.string.settings_spacing_relaxed)
    }

/**
 * The live type preview: prose with inline code, a code block and a label, built from the scaled
 * roles so the reader sees the effect before leaving the screen. The code block follows the code
 * step alone; prose and label follow the text step. The preview adds no control.
 */
@Composable
private fun SettingsTypePreview() {
    val tokens = LocalHermesDesignTokens.current
    val prose =
        buildAnnotatedString {
            append(stringResource(R.string.settings_text_preview_prose_start))
            withStyle(SpanStyle(fontFamily = tokens.codeStyle.fontFamily)) {
                append(stringResource(R.string.settings_text_preview_inline_code))
            }
            append(stringResource(R.string.settings_text_preview_prose_end))
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(SETTINGS_TYPE_PREVIEW_TAG)
                .padding(vertical = tokens.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(tokens.proseParagraphGap),
    ) {
        Text(
            text = prose,
            style = tokens.typography.bodyLarge,
            modifier = Modifier.testTag(SETTINGS_PREVIEW_PROSE_TAG),
        )
        SettingsPreviewCodeBlock()
        Text(
            text = stringResource(R.string.settings_text_preview_label),
            style = tokens.typography.labelLarge,
            modifier =
                Modifier
                    .testTag(SETTINGS_PREVIEW_LABEL_TAG)
                    .width(IntrinsicSize.Max)
                    .clip(tokens.shapes.small)
                    .background(tokens.componentColors.inset)
                    .padding(horizontal = tokens.spacing.xs, vertical = tokens.spacing.xxs),
        )
    }
}

@Composable
private fun SettingsPreviewCodeBlock() {
    val tokens = LocalHermesDesignTokens.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.small)
                .background(tokens.syntaxColors.codeSurface)
                .padding(tokens.spacing.s),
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
