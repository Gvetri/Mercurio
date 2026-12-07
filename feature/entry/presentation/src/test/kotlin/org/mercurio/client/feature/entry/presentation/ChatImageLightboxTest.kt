package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
    private var retried = 0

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

        composeTestRule.onNodeWithText(
            "Storage permission denied. Allow storage in Settings › Apps › Mercurio › Permissions.",
        ).assertIsDisplayed()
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
    fun an_inherited_loading_state_states_that_the_image_is_loading() {
        show(state = MessageImageState.Loading)

        composeTestRule.onNodeWithText("Loading image…").assertIsDisplayed()
        composeTestRule.onNodeWithText(ALT).assertIsDisplayed()
        composeTestRule.onAllNodesWithContentDescription("Image actions").assertCountEquals(0)
    }

    @Test
    fun closing_while_the_image_still_loads_closes_once() {
        var closed = 0
        show(state = MessageImageState.Loading, onClose = { closed++ })

        composeTestRule.onNodeWithContentDescription("Close image").performClick()

        assertEquals(1, closed)
        composeTestRule.onNodeWithText("Loading image…").assertIsDisplayed()
    }

    @Test
    fun an_inherited_failed_state_offers_retry_inside_the_viewer() {
        show(state = MessageImageState.Failed(MessageImageFailure.LOAD))

        composeTestRule.onNodeWithText("Image could not be loaded.").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ try again ]").performClick()

        assertEquals(1, retried)
    }

    @Test
    fun a_failed_save_offers_the_same_save_again() {
        var saves = 0
        show(save = {
            saves++
            MessageImageSaveResult.Failed
        })

        composeTestRule.onNodeWithContentDescription("Image actions").performClick()
        composeTestRule.onNodeWithText("Save image").performClick()
        composeTestRule.onNodeWithText("The image could not be saved.").assertIsDisplayed()
        composeTestRule.onNodeWithText("[ try again ]").performClick()

        assertEquals(2, saves)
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
        state: MessageImageState = loadedState(),
        save: suspend (
            MessageImageExport,
        ) -> MessageImageSaveResult = { MessageImageSaveResult.Saved("Pictures/Mercurio") },
        share: suspend (MessageImageExport) -> MessageImageShareResult = { MessageImageShareResult.Shared },
        onOpenSettings: () -> Unit = {},
        onClose: () -> Unit = {},
    ) {
        val lightboxRequest = request(state)
        composeTestRule.setContent {
            HermesTheme {
                MessageImageExportProvider(save = save, share = share, openSettings = onOpenSettings) {
                    ChatImageLightbox(request = lightboxRequest, onClose = onClose)
                }
            }
        }
    }

    private fun request(state: MessageImageState = loadedState()): OpenMessageImage =
        OpenMessageImage(
            destination = DESTINATION,
            alt = ALT,
            state = mutableStateOf(state),
            retry = { retried++ },
        )

    private fun loadedState(): MessageImageState.Loaded =
        MessageImageState.Loaded(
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
