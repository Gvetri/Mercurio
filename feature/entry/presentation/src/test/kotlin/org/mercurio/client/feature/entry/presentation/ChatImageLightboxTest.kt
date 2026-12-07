package org.mercurio.client.feature.entry.presentation

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
class ChatImageLightboxTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun the_close_control_closes_the_viewer() {
        var closed = 0
        show(onClose = { closed++ })

        composeTestRule.onNodeWithContentDescription("Close image").performClick()

        assertEquals(1, closed)
    }

    @Test
    fun a_save_states_that_it_is_saving_and_then_where_it_landed() {
        show(save = { MessageImageSaveResult.Saved("Pictures/Mercurio") })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Save image").performClick()

        composeTestRule.onNodeWithText("Saved to Pictures/Mercurio").assertIsDisplayed()
    }

    @Test
    fun a_denied_save_states_the_reason_and_offers_the_settings_path() {
        var openedSettings = 0
        show(save = { MessageImageSaveResult.PermissionDenied }, onOpenSettings = { openedSettings++ })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Save image").performClick()

        composeTestRule.onNodeWithText("Allow storage access to save this image.").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ open settings ]").performClick()
        assertEquals(1, openedSettings)
    }

    @Test
    fun a_failed_save_states_its_own_failure() {
        show(save = { MessageImageSaveResult.Failed })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Save image").performClick()

        composeTestRule.onNodeWithText("The image could not be saved.").assertIsDisplayed()
    }

    @Test
    fun a_failed_share_is_reported_instead_of_vanishing() {
        show(share = { MessageImageShareResult.Failed })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Share").performClick()

        composeTestRule.onNodeWithText("The image could not be shared.").assertIsDisplayed()
    }

    @Test
    fun a_share_requests_the_loaded_image_and_reports_no_banner() {
        var shared: MessageImageExport? = null
        show(share = { export ->
            shared = export
            MessageImageShareResult.Shared
        })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Share").performClick()

        composeTestRule.onAllNodesWithText("The image could not be shared.").assertCountEquals(0)
        assertEquals("mercurio-chart.png", shared?.fileName)
        assertEquals("image/png", shared?.mediaType)
        assertEquals(listOf<Byte>(1, 2, 3), shared?.bytes?.toList())
    }

    private fun show(
        save: suspend (
            MessageImageExport,
        ) -> MessageImageSaveResult = { MessageImageSaveResult.Saved("Pictures/Mercurio") },
        share: suspend (MessageImageExport) -> MessageImageShareResult = { MessageImageShareResult.Shared },
        onOpenSettings: () -> Unit = {},
        onClose: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            HermesTheme {
                MessageImageExportProvider(save = save, share = share, openSettings = onOpenSettings) {
                    ChatImageLightbox(request = request(), onClose = onClose)
                }
            }
        }
    }

    private fun request(): OpenMessageImage =
        OpenMessageImage(
            destination = DESTINATION,
            alt = ALT,
            image = ImageBitmap(IMAGE_SIZE, IMAGE_SIZE),
            bytes = byteArrayOf(1, 2, 3),
            mediaType = "image/png",
        )

    private companion object {
        const val DESTINATION = "https://cdn.example.com/chart.png"

        const val ALT = "Latency by minute"

        const val IMAGE_SIZE = 96
    }
}
