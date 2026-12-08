package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunEventStateTransition
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.isTerminal

internal fun EntryStateHolder.isCurrentObservationJob(
    sessionId: SessionId,
    runId: RunId,
    observationJob: Job,
): Boolean {
    val jobActive = observationJob.isActive
    val sessionIsOpen = mutableUiState.value.sessionList?.openedSession?.session?.id == sessionId
    return jobActive &&
        sessionIsOpen &&
        runObservationJobs[sessionId] === observationJob &&
        runObservationRunIds[sessionId] == runId
}

internal fun EntryStateHolder.registerActiveObservation(
    sessionId: SessionId,
    run: Run,
    observationJob: Job,
    activeObservation: RunEventObservation,
): Boolean =
    run {
        if (isCurrentObservationJob(sessionId, run.id, observationJob)) {
            runObservations[sessionId] = activeObservation
            true
        } else {
            false
        }
    }

internal suspend fun EntryStateHolder.drainObservedEvents(
    sessionId: SessionId,
    run: Run,
    observationJob: Job,
    activeObservation: RunEventObservation,
) {
    var reachedTerminalState = false
    var event = activeObservation.next()
    while (event != null) {
        currentCoroutineContext().ensureActive()
        applyRunEvent(sessionId, event, observationJob)
        reachedTerminalState = observationReachedTerminalState(sessionId, run.id)
        event = if (reachedTerminalState) null else activeObservation.next()
    }
    if (!reachedTerminalState) {
        markRunObservationUncertain(sessionId, run.id, observationJob)
    }
}

private fun EntryStateHolder.observationReachedTerminalState(
    sessionId: SessionId,
    runId: RunId,
): Boolean =
    run {
        observationStateFor(sessionId, runId)
            ?.let { state -> state.state.isTerminal() || !state.run.isActive() } == true
    }

internal fun EntryStateHolder.closeObservation(
    sessionId: SessionId,
    observation: RunEventObservation?,
    lateObservation: RunEventObservation?,
) {
    if (observation == null) {
        lateObservation?.close()
    } else {
        observation.close()
    }
    if (runObservations[sessionId] === observation) {
        runObservations.remove(sessionId)
    }
}

internal suspend fun EntryStateHolder.reconcileObservationOutcome(
    sessionId: SessionId,
    run: Run,
    observationJob: Job,
    shouldReconcile: Boolean,
) {
    val reconciliationRequest =
        if (shouldReconcile) {
            currentObservationReconciliationRequest(sessionId, run.id, observationJob)
        } else {
            null
        }
    if (reconciliationRequest != null) {
        currentCoroutineContext().ensureActive()
        val gateway = reconciliationGateway(reconciliationRequest)
        if (gateway != null) {
            reconcileRun(
                sessionId = sessionId,
                runId = run.id,
                requestConnectionGeneration = reconciliationRequest.connectionGeneration,
                requestSessionGeneration = reconciliationRequest.sessionGeneration,
                sessionGateway = gateway,
            )
        }
    }
}

internal fun EntryStateHolder.reconciliationGateway(request: ReconciliationRequest): SessionGatewayPort? =
    run {
        sessionGateway?.takeIf {
            connectionGeneration == request.connectionGeneration &&
                sessionRequestGeneration == request.sessionGeneration
        }
    }

internal fun EntryStateHolder.currentObservationReconciliationRequest(
    sessionId: SessionId,
    runId: RunId,
    observationJob: Job,
): ReconciliationRequest? =
    run {
        val observationIsCurrent = isCurrentObservationJob(sessionId, runId, observationJob)
        if (observationIsCurrent && observationStateFor(sessionId, runId) != null) {
            ReconciliationRequest(connectionGeneration, sessionRequestGeneration)
        } else {
            null
        }
    }

internal fun EntryStateHolder.shouldReconcileCurrentSession(
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
    sessionId: SessionId,
): Boolean =
    run {
        connectionGeneration == requestConnectionGeneration &&
            sessionRequestGeneration == requestSessionGeneration &&
            mutableUiState.value.sessionList?.openedSession?.session?.id == sessionId
    }

internal suspend fun EntryStateHolder.applyRunEvent(
    sessionId: SessionId,
    event: RunEvent,
    observationJob: Job,
) {
    applyStateChange {
        if (runObservationJobs[sessionId] !== observationJob ||
            runObservationRunIds[sessionId] != event.runId
        ) {
            return@applyStateChange
        }
        val previous = observationStateFor(sessionId, event.runId) ?: return@applyStateChange
        val next = RunEventStateTransition.apply(previous, event)
        rememberObservationState(next)
        if (next.state != previous.state) {
            postTerminalRunStatusNotificationOnce(next.run, next.state)
        }
        applyRunEventState(sessionId, event, next)

        Unit
    }
    if (event.type == RunEventType.APPROVAL_REQUEST || event.type == RunEventType.CLARIFY_REQUEST) {
        val requestConnectionGeneration = connectionGeneration
        val requestSessionGeneration = sessionRequestGeneration
        scope.launch {
            refreshRunControlState(
                sessionId,
                event.runId,
                requestConnectionGeneration,
                requestSessionGeneration,
            )
        }
    }
}

internal fun EntryStateHolder.applyRunEventState(
    sessionId: SessionId,
    event: RunEvent,
    next: RunObservationState,
) {
    steerDeliveryOnEvent(sessionId, event)
    val submissionAwaitingConfirmation = recordRunEventSubmissionState(sessionId, event, next)
    recordRunEventRunState(sessionId, event, next)
    updateRunEventSessionUi(sessionId, next, submissionAwaitingConfirmation)
}
