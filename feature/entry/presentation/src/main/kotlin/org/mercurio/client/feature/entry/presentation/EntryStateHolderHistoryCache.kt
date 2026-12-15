package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.OpenedSession
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId

/** The device-local history-cache seam of the Session state holder. */
internal fun EntryStateHolder.historyCacheKey(
    sessionId: SessionId,
    connectionId: ConnectionId = connectionScopeId(),
): HistoryCacheKey = HistoryCacheKey(connectionId, sessionId)

/** Write-through of an authoritative first Session-list page; replaces the cached list. */
internal suspend fun EntryStateHolder.cacheAuthoritativeSessionList(sessions: List<Session>) {
    runCatchingSuspend { historyCacheStore.writeSessionList(connectionScopeId(), sessions) }
}

/** Write-through of a successful next page, merged into the cached authoritative pages. */
internal suspend fun EntryStateHolder.cacheSessionListPage(sessions: List<Session>) {
    runCatchingSuspend {
        val connectionId = connectionScopeId()
        val merged =
            (historyCacheStore.readSessionList(connectionId) + sessions)
                .associateBy(Session::id)
                .values
                .toList()
        historyCacheStore.writeSessionList(connectionId, merged)
    }
}

/** Replace-on-refresh: binds to a fully successful OpenSession result, never to a partial one. */
internal suspend fun EntryStateHolder.cacheOpenedSessionTranscript(openedSession: OpenedSession) {
    runCatchingSuspend {
        historyCacheStore.write(
            historyCacheKey(openedSession.session.id),
            openedSession.history.messages,
        )
    }
}

/** The cached Session list presented through the existing list fields, newest view first. */
internal fun EntryStateHolder.cachedSessionListItems(): List<SessionItemUiState> =
    runCatching { historyCacheStore.readSessionList(connectionScopeId()) }
        .getOrDefault(emptyList())
        .map(Session::toSessionItemUiState)
        .orderedSessions()

/** The cached transcript of one Session, oldest cached first; empty when nothing is cached. */
internal fun EntryStateHolder.cachedTranscriptUiMessages(sessionId: SessionId): List<SessionMessageUiState> =
    toMessageUiStates(
        SessionHistory(
            sessionId = sessionId,
            messages =
                runCatching { historyCacheStore.read(historyCacheKey(sessionId)) }.getOrDefault(emptyList()),
        ),
    )

/** Reopens a Session from the cached transcript; null when the user never loaded its content. */
internal fun EntryStateHolder.cachedOpenedSession(
    current: SessionListUiState,
    sessionId: SessionId,
): OpenSessionUiState? {
    val sessionItem = current.sessions.firstOrNull { it.id == sessionId }
    val messages = cachedTranscriptUiMessages(sessionId)
    if (sessionItem == null || messages.isEmpty()) {
        return null
    }
    return OpenSessionUiState(
        session = sessionItem,
        messages = messages,
        composerText = restoredSessionDraft(sessionId),
        sendErrorCategory = sendErrorCategoryFor(sessionId),
        hasUnresolvedSubmission = hasUnresolvedSubmission(sessionId),
        isStale = true,
        isCached = true,
    )
}
