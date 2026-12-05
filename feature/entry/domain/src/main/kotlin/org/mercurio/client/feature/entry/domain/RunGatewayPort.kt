package org.mercurio.client.feature.entry.domain

interface RunGatewayPort {
    suspend fun createRun(
        sessionId: SessionId,
        input: String,
    ): Run

    /**
     * Run creation carrying the optional catalog selections of [RunCreateRequest].
     *
     * Ports that do not implement the additive model/effort contract fail closed
     * when a selection is present instead of silently dropping it.
     */
    suspend fun createRun(request: RunCreateRequest): Run {
        require(request.model == null && request.effort == null) {
            "This run gateway port does not support model or effort selection."
        }
        return createRun(request.sessionId, request.input)
    }

    suspend fun getRunStatus(runId: RunId): Run

    suspend fun observeRun(runId: RunId): RunEventObservation

    /**
     * Sends the Gateway stop request. A port that does not implement the optional `run_stop`
     * row reports [StopRunResult.Unsupported] so the caller keeps its local-only stop.
     */
    suspend fun stopRun(runId: RunId): StopRunResult = StopRunResult.Unsupported

    /**
     * Answers one approval prompt by its advertised choice. A port that does not implement the
     * optional `run_approval` row reports [ApprovalAnswerResult.Unsupported].
     */
    suspend fun answerApproval(
        runId: RunId,
        requestId: String,
        executionGeneration: Int,
        choice: String,
    ): ApprovalAnswerResult = ApprovalAnswerResult.Unsupported

    /**
     * Answers one clarification prompt. The Gateway does not advertise this row today; the call
     * stays gated on [RUN_CLARIFY_ENDPOINT].
     */
    suspend fun answerClarification(
        runId: RunId,
        requestId: String,
        executionGeneration: Int,
        answer: String,
    ): ApprovalAnswerResult = ApprovalAnswerResult.Unsupported
}
