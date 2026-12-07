package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.LinkPreviewMetadata
import org.mercurio.client.feature.entry.domain.LinkPreviewRefusal

@OptIn(ExperimentalCoroutinesApi::class)
class LinkPreviewServicesTest {
    @Test
    fun one_fetch_serves_every_load_of_the_same_destination() =
        runTest {
            var calls = 0
            val services =
                LinkPreviewServices(
                    fetchPreview = { destination ->
                        calls++
                        fetched(title = "Title of $destination")
                    },
                )

            val first = services.load(URL)
            val second = services.load(URL)

            assertEquals(LinkPreviewState.Loaded(title = "Title of $URL", description = null, thumbnail = null), first)
            assertEquals(first, second)
            assertEquals(1, calls)
        }

    @Test
    fun concurrent_loads_of_one_destination_share_a_single_fetch() =
        runTest {
            var calls = 0
            val services =
                LinkPreviewServices(
                    fetchPreview = {
                        calls++
                        fetched(title = "Release notes")
                    },
                )

            val first = launch { services.load(URL) }
            val second = launch { services.load(URL) }
            first.join()
            second.join()

            assertEquals(1, calls)
        }

    @Test
    fun a_refused_page_has_no_card() =
        runTest {
            val services =
                LinkPreviewServices(
                    fetchPreview = { LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK) },
                )

            assertEquals(LinkPreviewState.Unavailable, services.load(URL))
        }

    @Test
    fun a_page_without_a_title_keeps_its_domain_alone() =
        runTest {
            val services = LinkPreviewServices(fetchPreview = { fetched(title = null) })

            assertEquals(LinkPreviewState.Absent, services.load(URL))
        }

    @Test
    fun a_blank_title_counts_as_absent() =
        runTest {
            val services = LinkPreviewServices(fetchPreview = { fetched(title = "   ") })

            assertEquals(LinkPreviewState.Absent, services.load(URL))
        }

    @Test
    fun a_description_and_thumbnail_are_carried_into_the_loaded_state() =
        runTest {
            val services =
                LinkPreviewServices(
                    fetchPreview = {
                        fetched(title = "Release notes", description = "What changed", thumbnail = THUMBNAIL)
                    },
                )

            assertEquals(
                LinkPreviewState.Loaded(
                    title = "Release notes",
                    description = "What changed",
                    thumbnail = THUMBNAIL,
                ),
                services.load(URL),
            )
        }

    @Test
    fun a_fetch_that_outlasts_the_timeout_has_no_card() =
        runTest {
            val services = LinkPreviewServices(fetchPreview = { awaitCancellation() })

            assertEquals(LinkPreviewState.Unavailable, services.load(URL))
        }

    @Test
    fun the_domain_is_the_host_of_the_destination() {
        assertEquals("example.com", linkPreviewDomain("https://example.com/notes"))
        assertEquals("www.example.com", linkPreviewDomain("https://www.example.com:8443/notes?x=1"))
        assertEquals("example.com", linkPreviewDomain("https://user@example.com/notes#top"))
    }

    @Test
    fun a_cancelled_first_load_is_fetched_again_by_the_next_visit() =
        runTest {
            var calls = 0
            val gate = CompletableDeferred<Unit>()
            val services =
                LinkPreviewServices(
                    fetchPreview = {
                        calls++
                        if (calls == FIRST_CALL) gate.await()
                        fetched(title = "Release notes")
                    },
                )

            val first = launch { services.load(URL) }
            runCurrent()
            first.cancel()
            first.join()

            val state = services.load(URL)

            assertEquals(LinkPreviewState.Loaded(title = "Release notes", description = null, thumbnail = null), state)
            assertEquals(FETCHED_TWICE, calls)
        }

    @Test
    fun a_cancelled_load_releases_a_concurrent_awaiter() =
        runTest {
            var calls = 0
            val gate = CompletableDeferred<Unit>()
            val services =
                LinkPreviewServices(
                    fetchPreview = {
                        calls++
                        gate.await()
                        fetched(title = "Release notes")
                    },
                )

            val owner = launch { services.load(URL) }
            runCurrent()
            val awaiter = launch { released = services.load(URL) }
            runCurrent()

            owner.cancel()
            owner.join()
            awaiter.join()

            assertEquals(LinkPreviewState.Unavailable, released)
            assertEquals(1, calls)
        }

    private var released: LinkPreviewState? = null

    private fun fetched(
        title: String?,
        description: String? = null,
        thumbnail: String? = null,
    ): LinkPreviewFetch = LinkPreviewFetch.Fetched(LinkPreviewMetadata(title, description, thumbnail))

    private companion object {
        const val URL = "https://example.com/notes"

        const val THUMBNAIL = "https://cdn.example.com/cover.png"

        const val FIRST_CALL = 1

        const val FETCHED_TWICE = 2
    }
}
