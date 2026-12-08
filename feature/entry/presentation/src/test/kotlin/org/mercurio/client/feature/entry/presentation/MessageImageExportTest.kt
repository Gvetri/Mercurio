package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageImageExportTest {
    @Test
    fun the_file_name_reads_the_destination_and_the_media_type() {
        assertEquals(
            "mercurio-chart.png",
            imageExportFileName("https://cdn.example.com/chart.png", "image/png"),
        )
    }

    @Test
    fun a_query_and_a_fragment_never_reach_the_file_name() {
        assertEquals(
            "mercurio-chart.jpg",
            imageExportFileName("https://cdn.example.com/chart.jpg?token=secret#top", "image/jpeg"),
        )
    }

    @Test
    fun unsafe_characters_are_dropped_from_the_stem() {
        assertEquals(
            "mercurio-ab_c.webp",
            imageExportFileName("https://cdn.example.com/a%b_c.webp", "image/webp"),
        )
    }

    @Test
    fun a_destination_without_a_name_falls_back_to_a_generic_stem() {
        assertEquals("mercurio-image.img", imageExportFileName("https://example.com/", "application/octet-stream"))
    }

    @Test
    fun a_long_destination_stem_is_bounded() {
        val destination = "https://example.com/${"a".repeat(200)}.png"

        assertEquals("mercurio-${"a".repeat(40)}.png", imageExportFileName(destination, "image/png"))
    }
}
