package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewPortTest {
    @Test
    fun metadata_compares_by_value_and_copies_with_a_replaced_field() {
        val metadata = LinkPreviewMetadata(title = "Release notes", description = "What changed", thumbnail = null)

        assertEquals(metadata, LinkPreviewMetadata("Release notes", "What changed", null))
        assertEquals(metadata.hashCode(), LinkPreviewMetadata("Release notes", "What changed", null).hashCode())
        assertNotEquals(metadata, metadata.copy(title = "Other"))
        assertEquals("Other", metadata.copy(title = "Other").title)
        assertEquals("What changed", metadata.copy(title = "Other").description)
        assertTrue(metadata.toString().contains("Release notes"))
    }

    @Test
    fun metadata_accepts_a_page_that_declares_no_title() {
        val metadata = LinkPreviewMetadata(title = null, description = null, thumbnail = null)

        assertEquals(null, metadata.title)
        assertEquals("LinkPreviewMetadata(title=null, description=null, thumbnail=null)", metadata.toString())
    }

    @Test
    fun a_fetched_outcome_carries_the_page_metadata() {
        val metadata = LinkPreviewMetadata("Release notes", null, "https://cdn.example.com/cover.png")

        val outcome = LinkPreviewFetch.Fetched(metadata)

        assertEquals(metadata, outcome.metadata)
        assertEquals(outcome, LinkPreviewFetch.Fetched(metadata))
        assertNotEquals(outcome, LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK))
    }

    @Test
    fun a_refused_outcome_carries_its_reason() {
        val outcome = LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_ADDRESS)

        assertEquals(LinkPreviewRefusal.UNSAFE_ADDRESS, outcome.reason)
        assertEquals(outcome, LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_ADDRESS))
        assertNotEquals(outcome, LinkPreviewFetch.Refused(LinkPreviewRefusal.TIMEOUT))
    }

    @Test
    fun the_refusal_set_names_every_way_a_preview_is_not_read() {
        assertEquals(
            setOf(
                "UNSAFE_DESTINATION",
                "UNSAFE_ADDRESS",
                "EMPTY_RESPONSE",
                "UNSUPPORTED_CONTENT_TYPE",
                "TOO_LARGE",
                "NETWORK",
                "TIMEOUT",
            ),
            LinkPreviewRefusal.entries.map { it.name }.toSet(),
        )
    }
}
