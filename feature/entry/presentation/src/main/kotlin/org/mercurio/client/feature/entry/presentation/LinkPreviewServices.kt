package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.LinkPreviewMetadata

/**
 * Loads link previews with one fetch per destination for the lifetime of this instance, bounded
 * concurrency, and one timeout.
 *
 * A caller that leaves the composition cancels its own fetch, and the destination is then dropped
 * from the cache: the next visit fetches it again instead of awaiting a result nobody will produce.
 * A concurrent caller waits on the same fetch, and a cancelled fetch releases it as
 * [LinkPreviewState.Unavailable].
 */
internal class LinkPreviewServices(
    private val fetchPreview: suspend (String) -> LinkPreviewFetch,
    private val concurrency: Semaphore = Semaphore(MAX_CONCURRENT_PREVIEW_LOADS),
    private val timeoutMillis: Long = PREVIEW_LOAD_TIMEOUT_MILLIS,
) {
    private val lock = Mutex()

    private val entries = mutableMapOf<String, CompletableDeferred<LinkPreviewState>>()

    suspend fun load(destination: String): LinkPreviewState {
        val (entry, firstCaller) = lock.withLock { entryFor(destination) }
        if (!firstCaller) return entry.await()
        return try {
            retrieve(destination).also(entry::complete)
        } catch (error: CancellationException) {
            withContext(NonCancellable) { discard(destination, entry) }
            throw error
        }
    }

    private fun entryFor(destination: String): Pair<CompletableDeferred<LinkPreviewState>, Boolean> {
        val existing = entries[destination]
        if (existing != null) return existing to false
        return CompletableDeferred<LinkPreviewState>().also { entries[destination] = it } to true
    }

    private suspend fun discard(
        destination: String,
        entry: CompletableDeferred<LinkPreviewState>,
    ) {
        lock.withLock { entries.remove(destination, entry) }
        entry.complete(LinkPreviewState.Unavailable)
    }

    private suspend fun retrieve(destination: String): LinkPreviewState =
        concurrency.withPermit {
            withTimeoutOrNull(timeoutMillis) { fetchPreview(destination).toState() }
                ?: LinkPreviewState.Unavailable
        }
}

private fun LinkPreviewFetch.toState(): LinkPreviewState =
    when (this) {
        is LinkPreviewFetch.Fetched -> metadata.toState()
        is LinkPreviewFetch.Refused -> LinkPreviewState.Unavailable
    }

private fun LinkPreviewMetadata.toState(): LinkPreviewState {
    val heading = title?.trim()?.takeIf { it.isNotEmpty() }
    return heading?.let {
        LinkPreviewState.Loaded(
            title = it,
            description = description?.trim()?.takeIf { text -> text.isNotEmpty() },
            thumbnail = thumbnail,
        )
    } ?: LinkPreviewState.Absent
}

internal const val MAX_CONCURRENT_PREVIEW_LOADS = 3

internal const val PREVIEW_LOAD_TIMEOUT_MILLIS = 5_000L
