package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewScannerTest {
    private val scanner = LinkPreviewMetadataScanner()

    @Test
    fun open_graph_metadata_is_read_with_its_thumbnail() {
        val metadata =
            scanner.scan(
                """
                <html><head>
                <meta property="og:title" content="Release notes">
                <meta property="og:description" content="What changed in 9.9.0">
                <meta property="og:image" content="https://cdn.example.com/cover.png">
                </head></html>
                """.trimIndent(),
            )

        assertEquals("Release notes", metadata.title)
        assertEquals("What changed in 9.9.0", metadata.description)
        assertEquals("https://cdn.example.com/cover.png", metadata.thumbnail)
    }

    @Test
    fun the_document_title_is_used_when_no_open_graph_title_exists() {
        val metadata = scanner.scan("<html><head><title>Plain title</title></head></html>")

        assertEquals("Plain title", metadata.title)
    }

    @Test
    fun the_open_graph_title_wins_over_the_document_title() {
        val metadata =
            scanner.scan(
                """
                <head><title>Plain title</title>
                <meta property="og:title" content="Share title"></head>
                """.trimIndent(),
            )

        assertEquals("Share title", metadata.title)
    }

    @Test
    fun a_page_without_a_title_reports_no_title() {
        val metadata = scanner.scan("""<meta property="og:description" content="Only a description">""")

        assertNull(metadata.title)
        assertEquals("Only a description", metadata.description)
    }

    @Test
    fun character_references_are_decoded() {
        val metadata =
            scanner.scan(
                """<meta property="og:title" content="A &amp; B &#8211; C &#x27;quoted&#x27;">""",
            )

        assertEquals("A & B \u2013 C 'quoted'", metadata.title)
    }

    @Test
    fun a_relative_thumbnail_is_dropped() {
        val metadata = scanner.scan("""<meta property="og:image" content="/cover.png">""")

        assertNull(metadata.thumbnail)
    }

    @Test
    fun a_non_https_thumbnail_is_dropped() {
        val metadata = scanner.scan("""<meta property="og:image" content="http://cdn.example.com/cover.png">""")

        assertNull(metadata.thumbnail)
    }

    @Test
    fun markup_inside_a_script_is_not_metadata() {
        val metadata =
            scanner.scan(
                """
                <script>var injected = '<meta property="og:title" content="Injected">';</script>
                <meta property="og:title" content="Real">
                """.trimIndent(),
            )

        assertEquals("Real", metadata.title)
    }

    @Test
    fun markup_inside_a_style_element_is_not_metadata() {
        val metadata =
            scanner.scan(
                """
                <style>.x::after { content: '<meta property="og:title" content="Injected">' }</style>
                <title>Real</title>
                """.trimIndent(),
            )

        assertEquals("Real", metadata.title)
    }

    @Test
    fun whitespace_in_a_value_is_collapsed() {
        val metadata =
            scanner.scan(
                """
                <meta property="og:title"
                      content="  A title
                      across lines  ">
                """.trimIndent(),
            )

        assertEquals("A title across lines", metadata.title)
    }

    @Test
    fun a_value_is_bounded() {
        val metadata = scanner.scan("""<meta property="og:description" content="${"long ".repeat(400)}">""")

        assertTrue(metadata.description.orEmpty().length <= 512)
    }

    @Test
    fun scan_stops_at_the_declared_window() {
        val padding = "<!-- ${"x".repeat(MAX_SCAN_WINDOW)} -->"
        val metadata = scanner.scan("$padding<title>Beyond the window</title>")

        assertNull(metadata.title)
    }

    private companion object {
        const val MAX_SCAN_WINDOW = 256 * 1024
    }
}
