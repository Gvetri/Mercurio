package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.concurrent.ConcurrentHashMap

/**
 * Begins the initial session-list load for the IO-reached recovery flow.
 *
 * `runVerification` calls this from the holder's IO scope, so the visible begin state routes
 * through the state-change consumer instead of writing on the producing coroutine; the load's
 * asynchronous result is applied on the consumer via `updateCurrentSessionRequest`.
 */
internal fun EntryStateHolder.loadInitialSessions(gateway: SessionGatewayPort) {
    val sessionList = mutableUiState.value.sessionList ?: return
    val requestGeneration = beginSessionRequest()
    val expectedConnectionGeneration = connectionGeneration
    val request = SessionRequestContext(requestGeneration, sessionList.searchQuery, offset = null)
    submitStateChange {
        if (
            connectionGeneration != expectedConnectionGeneration ||
            sessionRequestGeneration != requestGeneration
        ) {
            return@submitStateChange
        }
        val current = mutableUiState.value.sessionList ?: return@submitStateChange
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        sessions = emptyList(),
                        isLoading = true,
                        isRefreshing = false,
                        isSearching = false,
                        isLoadingMore = false,
                        isStale = false,
                        isCached = false,
                        isUnavailable = false,
                        errorCategory = null,
                        nextOffset = null,
                        sessionMutations = restoreUnresolvedSessionMutations(emptyMap()),
                    ),
            )
    }
    createSessionJob {
        loadFirstPage(gateway, request, preserveSessions = false)
    }.start()
}

internal suspend fun EntryStateHolder.flushPendingRecoveryEntries(connectionId: ConnectionId) {
    val entries =
        pendingDisconnectedRecoveryEntries.remove(connectionId).orEmpty().toList()
    entries.forEach { entry ->
        if (persistOrQueueRecoveryEntry(connectionId, entry)) {
            reconcilePersistedRecoveryEntryIfConnected(connectionId, entry)
        }
    }
}

internal suspend fun EntryStateHolder.persistOrQueueRecoveryEntry(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
): Boolean {
    val persistence =
        persistRunRecoveryEntry to runRecoveryRegistry
    if (persistence.first == null && persistence.second == null) return true
    return try {
        persistence.first?.invoke(connectionId, entry)
            ?: persistence.second?.save(entry)
            ?: error("No connection-scoped recovery writer is configured.")

        true
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        pendingDisconnectedRecoveryEntries
            .computeIfAbsent(connectionId) { ConcurrentHashMap.newKeySet() }
            .add(entry)

        false
    }
}

internal suspend fun EntryStateHolder.removeRecoveryEntry(
    connectionId: ConnectionId?,
    entry: RunRecoveryEntry,
): Boolean =
    try {
        if (connectionId != null) {
            removeRunRecoveryEntry?.invoke(connectionId, entry) ?: runRecoveryRegistry?.remove(entry)
        } else {
            runRecoveryRegistry?.remove(entry)
        }

        forgetPendingRecoveryEntry(connectionId, entry)

        true
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        false
    }

internal fun EntryStateHolder.beginRecoveryLoad(expectedConnectionGeneration: Long): Boolean =
    run {
        if (connectionGeneration != expectedConnectionGeneration) {
            false
        } else {
            recoveryLoadPending = true
            recoveryLoadFailed = false
            submitStateChange {
                if (connectionGeneration != expectedConnectionGeneration || !recoveryLoadPending) {
                    return@submitStateChange
                }
                val current = mutableUiState.value.sessionList
                val opened = current?.openedSession
                if (current != null && opened != null) {
                    mutableUiState.value =
                        mutableUiState.value.copy(
                            sessionList =
                                current.copy(
                                    openedSession =
                                        opened.copy(
                                            isRefreshing = true,
                                            isReconciliationInProgress = true,
                                            hasUnresolvedSubmission = true,
                                        ),
                                ),
                        )
                }
            }
            true
        }
    }

internal suspend fun EntryStateHolder.finishRecoveryLoad(
    expectedConnectionGeneration: Long,
    entries: List<RunRecoveryEntry>,
    failed: Boolean,
) {
    applyStateChange {
        if (connectionGeneration != expectedConnectionGeneration) return@applyStateChange
        recoveryLoadPending = false
        recoveryLoadFailed = failed
        val recoveredSessionIds = entries.mapTo(mutableSetOf()) { it.sessionId }
        val current = mutableUiState.value.sessionList
        if (failed) {
            current?.sessions?.forEach { item -> recoveryUnavailableSessions += item.id }
            current?.openedSession?.session?.id?.let(recoveryUnavailableSessions::add)
        }
        val opened = current?.openedSession
        if (current != null && opened != null) {
            mutableUiState.value =
                mutableUiState.value.copy(
                    sessionList =
                        current.copy(
                            openedSession = recoveredOpenedSession(opened, recoveredSessionIds, failed),
                        ),
                )
        }
    }
}

private fun EntryStateHolder.recoveredOpenedSession(
    opened: OpenSessionUiState,
    recoveredSessionIds: Set<SessionId>,
    failed: Boolean,
): OpenSessionUiState {
    val sessionId = opened.session.id
    val recoveryInProgress =
        !failed &&
            (
                sessionId in recoveredSessionIds ||
                    sessionId in connectionRecoverySessionCounts ||
                    recoverySessionCounts.containsKey(sessionId) ||
                    sessionId in reconcilingSessions
            )
    return opened.copy(
        isRefreshing = recoveryInProgress,
        isReconciliationInProgress = recoveryInProgress,
        hasUnresolvedSubmission = failed || hasUnresolvedSubmission(sessionId),
        sendErrorCategory = if (failed) MessageSendErrorCategory.UNCERTAIN else sendErrorCategoryFor(sessionId),
    )
}

internal fun EntryStateHolder.markRecoveryFailure(
    sessionId: SessionId,
    expectedConnectionGeneration: Long,
) {
    recoveryUnavailableSessions += sessionId

    submitStateChange {
        if (connectionGeneration != expectedConnectionGeneration) return@submitStateChange
        val current = mutableUiState.value.sessionList
        val opened = current?.openedSession?.takeIf { it.session.id == sessionId }
        if (current != null && opened != null) {
            mutableUiState.value =
                mutableUiState.value.copy(
                    sessionList =
                        current.copy(
                            openedSession =
                                opened.copy(
                                    isRefreshing = false,
                                    isReconciliationInProgress = false,
                                    hasUnresolvedSubmission = true,
                                    sendErrorCategory = MessageSendErrorCategory.UNCERTAIN,
                                ),
                        ),
                )
        }
    }
}

internal fun EntryStateHolder.hasPendingRecoveryWork(sessionId: SessionId): Boolean =
    sessionId in connectionRecoverySessionCounts ||
        recoverySessionCounts.containsKey(sessionId) ||
        sessionId in reconcilingSessions ||
        recoveryLoadPending

internal fun EntryStateHolder.openedSessionFor(sessionId: SessionId): Pair<SessionListUiState, OpenSessionUiState>? =
    mutableUiState.value.sessionList?.let { current ->
        current.openedSession?.takeIf { it.session.id == sessionId }?.let { opened -> current to opened }
    }

internal fun EntryStateHolder.clearRecoveryUiIfIdle(sessionId: SessionId) {
    if (hasPendingRecoveryWork(sessionId)) return
    submitStateChange {
        if (hasPendingRecoveryWork(sessionId)) return@submitStateChange
        val (current, opened) = openedSessionFor(sessionId) ?: return@submitStateChange
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.copy(
                                isRefreshing = false,
                                isReconciliationInProgress = false,
                                hasUnresolvedSubmission = hasUnresolvedSubmission(sessionId),
                                sendErrorCategory = sendErrorCategoryFor(sessionId),
                            ),
                    ),
            )
    }
}
