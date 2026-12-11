package org.mercurio.client.feature.entry.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
class HermesThemeTokensTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun light_and_dark_token_sets_expose_the_hermes_design_scales() {
        listOf(HermesLightTokens, HermesDarkTokens).forEach { tokens ->
            assertEquals(2.dp, tokens.spacing.xxs)
            assertEquals(4.dp, tokens.spacing.xs)
            assertEquals(8.dp, tokens.spacing.s)
            assertEquals(12.dp, tokens.spacing.m)
            assertEquals(16.dp, tokens.spacing.l)
            assertEquals(24.dp, tokens.spacing.xl)
            assertEquals(32.dp, tokens.spacing.xxl)
            assertEquals(48.dp, tokens.spacing.xxxl)
            assertEquals(0.dp, tokens.elevation.level0)
            assertEquals(3.dp, tokens.elevation.level2)
            assertEquals(12.dp, tokens.elevation.level5)
            assertEquals(3.dp, tokens.elevation.raised)
            assertNotNull(tokens.typography.headlineMedium)
            assertNotNull(tokens.typography.bodyLarge)
            assertNotNull(tokens.shapes.medium)
        }
        assertNotEquals(HermesLightTokens.colorScheme.background, HermesDarkTokens.colorScheme.background)
        assertNotEquals(HermesLightTokens.colorScheme.primary, HermesDarkTokens.colorScheme.primary)
    }

    @Suppress("MagicNumber")
    @Test
    fun the_static_type_scale_matches_the_approved_sixteen_role_contract() {
        val typography = HermesLightTokens.typography
        assertSame(HermesDarkTokens.typography, typography)
        assertRole("displayLarge", typography.displayLarge, RolePin(IbmPlexSans, 40.sp, 48.sp, FontWeight.Medium))
        assertRole("displayMedium", typography.displayMedium, RolePin(IbmPlexSans, 36.sp, 44.sp, FontWeight.Medium))
        assertRole("displaySmall", typography.displaySmall, RolePin(IbmPlexSans, 32.sp, 40.sp, FontWeight.Medium))
        assertRole("headlineLarge", typography.headlineLarge, RolePin(IbmPlexSans, 28.sp, 36.sp, FontWeight.Medium))
        assertRole("headlineMedium", typography.headlineMedium, RolePin(IbmPlexSans, 26.sp, 34.sp, FontWeight.Medium))
        assertRole("headlineSmall", typography.headlineSmall, RolePin(IbmPlexSans, 24.sp, 32.sp, FontWeight.Medium))
        assertRole("titleLarge", typography.titleLarge, RolePin(IbmPlexSans, 22.sp, 28.sp, FontWeight.Medium))
        assertRole("titleMedium", typography.titleMedium, RolePin(IbmPlexSans, 18.sp, 26.sp, FontWeight.Medium))
        assertRole("titleSmall", typography.titleSmall, RolePin(IbmPlexSans, 14.sp, 20.sp, FontWeight.Medium))
        assertRole("bodyLarge", typography.bodyLarge, RolePin(IbmPlexSans, 16.sp, 24.sp, FontWeight.Normal))
        assertRole("bodyMedium", typography.bodyMedium, RolePin(IbmPlexSans, 14.sp, 20.sp, FontWeight.Normal))
        assertRole("bodySmall", typography.bodySmall, RolePin(IbmPlexSans, 12.sp, 16.sp, FontWeight.Normal))
        assertRole("labelLarge", typography.labelLarge, RolePin(IbmPlexMono, 14.sp, 20.sp, FontWeight.Medium))
        assertRole("labelMedium", typography.labelMedium, RolePin(IbmPlexMono, 12.sp, 16.sp, FontWeight.Medium))
        assertRole("labelSmall", typography.labelSmall, RolePin(IbmPlexMono, 11.sp, 16.sp, FontWeight.Medium))
        assertRole("code", MercurioCodeStyle, RolePin(IbmPlexMono, 14.sp, 21.sp, FontWeight.Normal))
    }

    private fun assertRole(
        name: String,
        style: TextStyle,
        pin: RolePin,
    ) {
        assertSame(name, pin.family, style.fontFamily)
        assertEquals(name, pin.size, style.fontSize)
        assertEquals(name, pin.lineHeight, style.lineHeight)
        assertEquals(name, pin.weight, style.fontWeight)
    }

    private data class RolePin(
        val family: FontFamily,
        val size: TextUnit,
        val lineHeight: TextUnit,
        val weight: FontWeight,
    )

    @Suppress("MagicNumber")
    @Test
    fun every_role_grows_with_the_system_font_scale_at_200_percent() {
        val typography = HermesLightTokens.typography
        val styles =
            listOf(
                typography.displayLarge,
                typography.displayMedium,
                typography.displaySmall,
                typography.headlineLarge,
                typography.headlineMedium,
                typography.headlineSmall,
                typography.titleLarge,
                typography.titleMedium,
                typography.titleSmall,
                typography.bodyLarge,
                typography.bodyMedium,
                typography.bodySmall,
                typography.labelLarge,
                typography.labelMedium,
                typography.labelSmall,
                MercurioCodeStyle,
            )
        val base = Density(1f, 1f)
        val scaled = Density(1f, 2f)
        styles.forEach { style ->
            assertTrue(with(base) { style.fontSize.toPx() } < with(scaled) { style.fontSize.toPx() })
            assertTrue(with(base) { style.lineHeight.toPx() } < with(scaled) { style.lineHeight.toPx() })
        }
    }

    @Test
    fun theme_follows_the_system_light_setting_by_default() {
        var background: Color? = null
        var spacingXl = 0.dp
        composeTestRule.setContent {
            HermesTheme {
                background = MaterialTheme.colorScheme.background
                spacingXl = LocalHermesDesignTokens.current.spacing.xl
            }
        }

        assertEquals(Color(0xFFECEEF1), background)
        assertEquals(24.dp, spacingXl)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun theme_follows_the_system_dark_setting_by_default() {
        var background: Color? = null
        composeTestRule.setContent {
            HermesTheme {
                background = MaterialTheme.colorScheme.background
            }
        }

        assertEquals(Color(0xFF2B2D30), background)
    }

    @Test
    fun explicit_theme_selection_overrides_the_system_setting_in_both_directions() {
        var darkBackground: Color? = null
        var lightBackground: Color? = null
        composeTestRule.setContent {
            HermesTheme(darkTheme = true) {
                darkBackground = MaterialTheme.colorScheme.background
            }
            HermesTheme(darkTheme = false) {
                lightBackground = MaterialTheme.colorScheme.background
            }
        }

        assertEquals(Color(0xFF2B2D30), darkBackground)
        assertEquals(Color(0xFFECEEF1), lightBackground)
    }

    @Test
    fun material_theme_and_the_token_local_expose_the_same_hermes_tokens() {
        var materialColorScheme: Color? = null
        var tokenColorScheme: Color? = null
        var materialTypography: String? = null
        var tokenTypography: String? = null
        var materialShapes: String? = null
        var tokenShapes: String? = null
        composeTestRule.setContent {
            HermesTheme {
                materialColorScheme = MaterialTheme.colorScheme.background
                tokenColorScheme = LocalHermesDesignTokens.current.colorScheme.background
                materialTypography = MaterialTheme.typography.headlineMedium.toString()
                tokenTypography = LocalHermesDesignTokens.current.typography.headlineMedium.toString()
                materialShapes = MaterialTheme.shapes.medium.toString()
                tokenShapes = LocalHermesDesignTokens.current.shapes.medium.toString()
            }
        }

        assertEquals(tokenColorScheme, materialColorScheme)
        assertEquals(tokenTypography, materialTypography)
        assertEquals(tokenShapes, materialShapes)
    }
}
