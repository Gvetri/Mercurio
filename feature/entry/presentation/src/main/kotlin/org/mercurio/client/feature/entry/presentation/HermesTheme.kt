package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.mercurio.client.feature.entry.domain.TextSettings

/**
 * Applies the Hermes design tokens for the current theme mode and follows the
 * system setting by default. Pass an explicit [darkTheme] value only where a
 * deliberate light or dark contract is required, such as a screenshot test.
 *
 * [textSettings] drives the one type builder: the Material roles, the code style and the prose
 * paragraph gap reach every screen from here, read against the current system font scale so the
 * combined scale stays within its cap. Defaults render the base token set unchanged.
 */
@Composable
fun HermesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    textSettings: TextSettings = TextSettings(),
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) HermesDarkTokens else HermesLightTokens
    val systemFontScale = LocalDensity.current.fontScale
    val typeScale =
        remember(base, textSettings, systemFontScale) {
            buildHermesTypeScale(base, textSettings, systemFontScale)
        }
    val tokens =
        if (typeScale.typography === base.typography) {
            base
        } else {
            base.copy(
                typography = typeScale.typography,
                codeStyle = typeScale.codeStyle,
                proseParagraphGap = textSettings.spacing.paragraphGapDp.dp,
            )
        }
    CompositionLocalProvider(LocalHermesDesignTokens provides tokens) {
        MaterialTheme(
            colorScheme = tokens.colorScheme,
            typography = tokens.typography,
            shapes = tokens.shapes,
            content = content,
        )
    }
}
