package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.StopRunResult
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.toRunPresentationState

internal const val STOPPING_RUN_STATUS = "stopping"

internal const val STOP_TERMINAL_POLL_DELAY_MILLIS = 15_000L

/**
 * Stops the opened Run through the Gateway when the optional `run_stop` row is advertised.
 *
 * Without the row the control keeps its local-only behaviour: it closes the observation stream
 * and reconciles the reported outcome. With the row the Run line shows the stopping state until
 * a terminal event arrives; after [STOP_TERMINAL_POLL_DELAY_MILLIS] the Run resource is read once
 * so a lost terminal event still settles the screen.
 */
internal fun EntryStateHolder.stopRun() {
    val opened = mutableUiState.value.sessionList?.openedSession ?: return
    val run = opened.latestRun?.takeIf(Run::isActive)
    when {
        run == null -> Unit
        !runControl.stop -> stopRunObservation()
        opened.isStopping -> Unit
        else -> {
            val requestConnectionGeneration = connectionGeneration
            val requestSessionGeneration = sessionRequestGeneration
            submitStateChange { applyStopRequested(run.sessionId) }
            scope.launch {
                sendStopRequest(run, requestConnectionGeneration, requestSessionGeneration)
            }
        }
    }
}

private fun EntryStateHolder.applyStopRequested(sessionId: SessionId) {
    val (current, opened) = openedSessionFor(sessionId) ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            latestRunState = RunPresentationState.COMPLETING,
                            isStopping = true,
                        ),
                ),
        )
}

private suspend fun EntryStateHolder.sendStopRequest(
    run: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    val gateway = runGateway
    if (gateway == null) {
        applyStateChange { applyStopReleased(run.sessionId) }
        return
    }
    val result =
        try {
            gateway.stopRun(run.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    when (result) {
        is StopRunResult.Accepted ->
            acceptStop(run, result.status, requestConnectionGeneration, requestSessionGeneration)
        StopRunResult.AlreadySettled ->
            reconcileStoppedRun(run, requestConnectionGeneration, requestSessionGeneration)
        StopRunResult.Unsupported, null ->
            releaseStop(run, requestConnectionGeneration, requestSessionGeneration)
    }
}

private suspend fun EntryStateHolder.acceptStop(
    run: Run,
    status: String,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    applyStateChange {
        if (stopRequestIsCurrent(run.sessionId, run.id, requestConnectionGeneration, requestSessionGeneration)) {
            applyStopAccepted(run.sessionId, run.copy(status = status))
        }
    }
    scheduleStopTerminalPoll(
        sessionId = run.sessionId,
        runId = run.id,
        requestConnectionGeneration = requestConnectionGeneration,
        requestSessionGeneration = requestSessionGeneration,
    )
}

private suspend fun EntryStateHolder.releaseStop(
    run: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    applyStateChange {
        if (stopRequestIsCurrent(run.sessionId, run.id, requestConnectionGeneration, requestSessionGeneration)) {
            applyStopReleased(run.sessionId)
        }
    }
}

private fun EntryStateHolder.applyStopAccepted(
    sessionId: SessionId,
    stoppedRun: Run,
) {
    mergeStoredRun(sessionId, stoppedRun)
    val (current, opened) = openedSessionFor(sessionId) ?: return
    if (opened.latestRun?.id != stoppedRun.id) return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            latestRun = stoppedRun,
                            latestRunState = RunPresentationState.COMPLETING,
                            isStopping = true,
                        ),
                ),
        )
}

private fun EntryStateHolder.applyStopReleased(sessionId: SessionId) {
    val (current, opened) = openedSessionFor(sessionId) ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            isStopping = false,
                            latestRunState = opened.latestRun?.toRunPresentationState(),
                        ),
                ),
        )
}

private suspend fun EntryStateHolder.reconcileStoppedRun(
    run: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    val sessionGateway = sessionGateway ?: return
    applyStateChange {
        if (stopRequestIsCurrent(run.sessionId, run.id, requestConnectionGeneration, requestSessionGeneration)) {
            val (current, opened) = openedSessionFor(run.sessionId) ?: return@applyStateChange
            mutableUiState.value =
                mutableUiState.value.copy(
                    sessionList =
                        current.copy(
                            openedSession = opened.copy(isStopping = false),
                        ),
                )
        }
    }
    reconcileRun(
        sessionId = run.sessionId,
        runId = run.id,
        requestConnectionGeneration = requestConnectionGeneration,
        requestSessionGeneration = requestSessionGeneration,
        sessionGateway = sessionGateway,
    )
}
