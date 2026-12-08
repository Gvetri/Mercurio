package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.RoborazziRule
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The lightbox rendering contract: the fitted viewport, a pinch above the fit scale, the actions
 * menu behind the overflow control, and the save banner's three outcomes, each captured in an
 * intentional light and dark theme on a fixed phone viewport.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectedLightboxVisualRegressionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val roborazziRule = RoborazziRule()

    @Test
    fun lightbox_fit_light() {
        capture(darkTheme = false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_fit_dark() {
        capture(darkTheme = true)
    }

    @Test
    fun lightbox_zoomed_light() {
        capture(darkTheme = false, step = LightboxStep.Zoom)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_zoomed_dark() {
        capture(darkTheme = true, step = LightboxStep.Zoom)
    }

    @Test
    fun lightbox_actions_menu_light() {
        capture(darkTheme = false, step = LightboxStep.Menu)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_actions_menu_dark() {
        capture(darkTheme = true, step = LightboxStep.Menu)
    }

    @Test
    fun lightbox_saving_light() {
        capture(darkTheme = false, step = LightboxStep.Save { kotlinx.coroutines.awaitCancellation() })
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_saving_dark() {
        capture(darkTheme = true, step = LightboxStep.Save { kotlinx.coroutines.awaitCancellation() })
    }

    @Test
    fun lightbox_saved_light() {
        capture(darkTheme = false, step = LightboxStep.Save { MessageImageSaveResult.Saved("Pictures/Mercurio") })
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_saved_dark() {
        capture(darkTheme = true, step = LightboxStep.Save { MessageImageSaveResult.Saved("Pictures/Mercurio") })
    }

    @Test
    fun lightbox_save_denied_light() {
        capture(darkTheme = false, step = LightboxStep.Save { MessageImageSaveResult.PermissionDenied })
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_save_denied_dark() {
        capture(darkTheme = true, step = LightboxStep.Save { MessageImageSaveResult.PermissionDenied })
    }

    @Test
    fun lightbox_loading_light() {
        capture(darkTheme = false, state = MessageImageState.Loading)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_loading_dark() {
        capture(darkTheme = true, state = MessageImageState.Loading)
    }

    @Test
    fun lightbox_failed_light() {
        capture(darkTheme = false, state = MessageImageState.Failed(MessageImageFailure.LOAD))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_failed_dark() {
        capture(darkTheme = true, state = MessageImageState.Failed(MessageImageFailure.LOAD))
    }

    @Test
    fun lightbox_font_scale_light() {
        capture(darkTheme = false, fontScale = 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night")
    fun lightbox_font_scale_dark() {
        capture(darkTheme = true, fontScale = 2f)
    }

    private fun capture(
        darkTheme: Boolean,
        step: LightboxStep = LightboxStep.None,
        state: MessageImageState = loadedState(),
        fontScale: Float = 1f,
    ) {
        val lightboxRequest = request(state)
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                HermesTheme(darkTheme = darkTheme) {
                    MessageImageExportProvider(
                        save = { step.saveResult() },
                        share = { MessageImageShareResult.Shared },
                        openSettings = {},
                    ) {
                        ChatImageLightbox(request = lightboxRequest, onClose = {})
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        if (step == LightboxStep.Zoom) {
            composeTestRule.onNodeWithContentDescription(ALT).performTouchInput {
                pinch(
                    start0 = center - Offset(PINCH_START, 0f),
                    end0 = center - Offset(PINCH_END, 0f),
                    start1 = center + Offset(PINCH_START, 0f),
                    end1 = center + Offset(PINCH_END, 0f),
                )
            }
            composeTestRule.waitForIdle()
        }
        if (step == LightboxStep.Menu) {
            composeTestRule.onNodeWithContentDescription("Image actions").performClick()
            composeTestRule.waitForIdle()
        }
        if (step is LightboxStep.Save) {
            composeTestRule.onNodeWithContentDescription("Image actions").performClick()
            composeTestRule.onNodeWithText("Save image").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onRoot().captureRoboImage()
    }

    private fun request(state: MessageImageState): OpenMessageImage =
        OpenMessageImage(
            destination = "https://example.com/chart.png",
            alt = ALT,
            state = mutableStateOf(state),
            retry = {},
        )

    private fun loadedState(): MessageImageState.Loaded =
        MessageImageState.Loaded(
            image = chartBitmap(),
            bytes = byteArrayOf(1, 2, 3),
            mediaType = "image/png",
        )

    private fun chartBitmap(): ImageBitmap {
        val bitmap =
            android.graphics.Bitmap.createBitmap(
                CHART_WIDTH,
                CHART_HEIGHT,
                android.graphics.Bitmap.Config.ARGB_8888,
            )
        bitmap.eraseColor(CHART_COLOR)
        return bitmap.asImageBitmap()
    }

    private sealed interface LightboxStep {
        data object None : LightboxStep

        data object Zoom : LightboxStep

        data object Menu : LightboxStep

        data class Save(
            val result: suspend () -> MessageImageSaveResult?,
        ) : LightboxStep
    }

    private suspend fun LightboxStep.saveResult(): MessageImageSaveResult =
        (this as? LightboxStep.Save)?.result?.invoke() ?: MessageImageSaveResult.Saved("Pictures/Mercurio")

    private companion object {
        const val ALT = "Latency by minute for run 4b2a."

        const val CHART_WIDTH = 480

        const val CHART_HEIGHT = 270

        const val CHART_COLOR = 0xFF78909C.toInt()

        const val PINCH_START = 30f

        const val PINCH_END = 150f
    }
}
