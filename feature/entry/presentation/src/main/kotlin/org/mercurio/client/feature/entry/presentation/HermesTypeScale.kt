package org.mercurio.client.feature.entry.presentation

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextSettings
import kotlin.math.min

/** The largest product of the system font scale and an app type step. */
internal const val MAX_EFFECTIVE_TEXT_SCALE = 2.5f

/**
 * The app step that keeps the combined text scale within the cap: the product of the system font
 * scale and [step] never exceeds [MAX_EFFECTIVE_TEXT_SCALE], so a high system scale lowers the
 * step, below 100 % when that is what the cap needs. The platform multiplier is never bypassed:
 * the system scale always applies, and the app step is the term that drops. A product already
 * within the cap and a non-positive system scale leave the step untouched.
 */
internal fun cappedTextStep(
    systemFontScale: Float,
    step: Float,
): Float {
    if (systemFontScale <= 0f || systemFontScale * step <= MAX_EFFECTIVE_TEXT_SCALE) return step
    return min(step, MAX_EFFECTIVE_TEXT_SCALE / systemFontScale)
}

/** The one builder's output: the scaled Material roles and the scaled code style. */
internal data class HermesTypeScale(
    val typography: Typography,
    val codeStyle: TextStyle,
)

/**
 * The one preference-driven type builder. It scales [base]'s sixteen roles by [settings] and the
 * system font scale: the text step multiplies every role's size and line height, including the
 * label roles; the code step multiplies the code style alone; the spacing step moves the body and
 * title line heights of prose while display and headline roles keep their designed ratios. The
 * default settings return the base values untouched while the system scale alone stays within the
 * cap, so the approved sixteen-role contract holds for a reader who changes nothing; once the
 * system scale alone exceeds the cap, even the default steps are lowered to hold the product at
 * 2.5×.
 */
internal fun buildHermesTypeScale(
    base: HermesDesignTokens,
    settings: TextSettings,
    systemFontScale: Float,
): HermesTypeScale {
    if (settings.isDefault && systemFontScale <= MAX_EFFECTIVE_TEXT_SCALE) {
        return HermesTypeScale(base.typography, base.codeStyle)
    }
    val textStep = cappedTextStep(systemFontScale, settings.textScale.factor)
    val codeStep = cappedTextStep(systemFontScale, settings.codeScale.factor)
    val prose = proseFamily(settings.textFont)
    val mono = monoFamily(settings.codeFont)
    val proseLine = settings.spacing.lineHeightScale
    val roles = base.typography
    return HermesTypeScale(
        typography =
            Typography(
                displayLarge = scaleRole(roles.displayLarge, textStep, prose, 1f),
                displayMedium = scaleRole(roles.displayMedium, textStep, prose, 1f),
                displaySmall = scaleRole(roles.displaySmall, textStep, prose, 1f),
                headlineLarge = scaleRole(roles.headlineLarge, textStep, prose, 1f),
                headlineMedium = scaleRole(roles.headlineMedium, textStep, prose, 1f),
                headlineSmall = scaleRole(roles.headlineSmall, textStep, prose, 1f),
                titleLarge = scaleRole(roles.titleLarge, textStep, prose, proseLine),
                titleMedium = scaleRole(roles.titleMedium, textStep, prose, proseLine),
                titleSmall = scaleRole(roles.titleSmall, textStep, prose, proseLine),
                bodyLarge = scaleRole(roles.bodyLarge, textStep, prose, proseLine),
                bodyMedium = scaleRole(roles.bodyMedium, textStep, prose, proseLine),
                bodySmall = scaleRole(roles.bodySmall, textStep, prose, proseLine),
                labelLarge = scaleRole(roles.labelLarge, textStep, mono, 1f),
                labelMedium = scaleRole(roles.labelMedium, textStep, mono, 1f),
                labelSmall = scaleRole(roles.labelSmall, textStep, mono, 1f),
            ),
        codeStyle = scaleRole(base.codeStyle, codeStep, mono, 1f),
    )
}

private fun proseFamily(font: TextFont): FontFamily =
    when (font) {
        TextFont.PlexSans -> IbmPlexSans
        TextFont.PlexMono -> IbmPlexMono
        TextFont.SystemSans -> FontFamily.SansSerif
    }

private fun monoFamily(font: CodeFont): FontFamily =
    when (font) {
        CodeFont.PlexMono -> IbmPlexMono
        CodeFont.SystemMono -> FontFamily.Monospace
    }

private fun scaleRole(
    style: TextStyle,
    step: Float,
    family: FontFamily,
    lineHeightScale: Float,
): TextStyle =
    style.copy(
        fontFamily = family,
        fontSize = (style.fontSize.value * step).sp,
        lineHeight = (style.lineHeight.value * step * lineHeightScale).sp,
    )
