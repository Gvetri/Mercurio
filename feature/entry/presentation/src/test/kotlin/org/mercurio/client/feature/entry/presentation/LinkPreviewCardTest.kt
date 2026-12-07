package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.LinkPreviewMetadata
import org.mercurio.client.feature.entry.domain.LinkPreviewRefusal
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-notnight")
class LinkPreviewCardTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun a_pending_preview_shows_the_fetch_status_line() {
        show(port = { kotlinx.coroutines.awaitCancellation() })

        composeTestRule.onNodeWithText("Fetching preview…").assertIsDisplayed()
    }

    @Test
    fun a_loaded_page_shows_its_title_and_domain() {
        show(port = { fetched(title = "Release notes") })

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Release notes").assertIsDisplayed()
        composeTestRule.onNodeWithText(DOMAIN).assertIsDisplayed()
    }

    @Test
    fun a_page_without_a_title_shows_its_domain_alone() {
        show(port = { fetched(title = null) })

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(DOMAIN).assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Fetching preview…").assertCountEquals(0)
    }

    @Test
    fun a_description_is_shown_when_the_page_declares_one() {
        show(port = { fetched(title = "Release notes", description = "What changed in 9.9.0") })

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("What changed in 9.9.0").assertIsDisplayed()
    }

    @Test
    fun a_refused_page_draws_no_card() {
        show(port = { LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK) })

        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(DOMAIN).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Fetching preview…").assertCountEquals(0)
    }

    @Test
    fun tapping_the_card_opens_its_destination() {
        val opened = mutableListOf<String>()
        show(port = { fetched(title = "Release notes") }, onOpenLink = { opened += it })

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Release notes").performClick()

        assertEquals(listOf(DESTINATION), opened)
    }

    private fun show(
        port: suspend (String) -> LinkPreviewFetch,
        onOpenLink: (String) -> Unit = {},
    ) {
        composeTestRule.setContent {
            HermesTheme {
                CompositionLocalProvider(LocalLinkPreviewServices provides LinkPreviewServices(port)) {
                    LinkPreviewCards(
                        spans = listOf(MarkdownSpan(text = "Release notes", link = DESTINATION)),
                        onOpenLink = onOpenLink,
                    )
                }
            }
        }
    }

    private fun fetched(
        title: String?,
        description: String? = null,
        thumbnail: String? = null,
    ): LinkPreviewFetch = LinkPreviewFetch.Fetched(LinkPreviewMetadata(title, description, thumbnail))

    private companion object {
        const val DESTINATION = "https://example.com/notes"

        const val DOMAIN = "example.com"
    }
}
