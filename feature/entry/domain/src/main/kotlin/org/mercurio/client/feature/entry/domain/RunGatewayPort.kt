package org.mercurio.client.feature.entry.domain

interface RunGatewayPort {
    suspend fun createRun(
        sessionId: SessionId,
        input: String,
    ): Run

    /**
     * Run creation carrying the optional catalog selections of [RunCreateRequest].
     *
     * Ports that do not implement the additive model/effort/idempotency contract fail closed
     * when a selection or an identity is present instead of silently dropping it.
     */
    suspend fun createRun(request: RunCreateRequest): Run {
        require(request.model == null && request.effort == null && request.idempotencyKey == null) {
            "This run gateway port does not support model, effort, or idempotency-key selection."
        }
        return createRun(request.sessionId, request.input)
    }

    suspend fun getRunStatus(runId: RunId): Run

    suspend fun observeRun(runId: RunId): RunEventObservation

    /**
     * Sends `POST /v1/runs/{run_id}/stop` with no body when the Gateway advertises the
     * `run_stop` row. A port without the surface returns [RunStopOutcome.Unsupported], and
     * the caller keeps the local-only Stop behaviour.
     */
    suspend fun stopRun(runId: RunId): RunStopOutcome = RunStopOutcome.Unsupported

    /**
     * Sends `POST /v1/runs/{run_id}/steer` with `{note}` while the Run is `running`.
     *
     * A `200` means the note is queued, not consumed. A port without the surface returns
     * [RunSteerOutcome.Unsupported], and the caller replays the note as the next user turn.
     */
    suspend fun steerRun(
        runId: RunId,
        note: String,
    ): RunSteerOutcome = RunSteerOutcome.Unsupported

    /**
     * Sends `POST /v1/runs/{run_id}/resolve-unknown` with exactly
     * `{admission_id, execution_generation}` to settle one unknown Run. A port without the
     * surface returns [RunResolutionOutcome.Unsupported], and the caller keeps the uncertainty
     * notice.
     */
    suspend fun resolveUnknownRun(
        runId: RunId,
        admissionId: String,
        executionGeneration: Long,
    ): RunResolutionOutcome = RunResolutionOutcome.Unsupported

    /**
     * Answer one approval prompt. The request body is exactly
     * `{request_id, execution_generation, choice}`.
     */
    suspend fun answerApproval(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        choice: String,
    ): ApprovalAnswerOutcome = ApprovalAnswerOutcome.Unsupported

    /**
     * Answer one clarification prompt. The request body is exactly
     * `{request_id, execution_generation, answer}`, and only a Gateway that advertises the
     * `run_clarify` row is called.
     */
    suspend fun answerClarification(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        answer: String,
    ): ClarificationAnswerOutcome = ClarificationAnswerOutcome.Unsupported
}
