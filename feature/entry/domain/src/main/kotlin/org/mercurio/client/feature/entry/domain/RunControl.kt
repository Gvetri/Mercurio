package org.mercurio.client.feature.entry.domain

/**
 * The additive-optional Gateway endpoint rows that gate run control.
 *
 * Each row is matched by the exact method and path the client calls. A missing or mismatched
 * row never fails connection verification: Stop keeps its local-only behaviour and no prompt
 * card appears.
 */
enum class RunControlSurface(
    val endpoint: String,
    val method: String,
    val path: String,
) {
    RUN_STOP("run_stop", "POST", "/v1/runs/{run_id}/stop"),
    RUN_APPROVAL("run_approval", "POST", "/v1/runs/{run_id}/approval"),
    RUN_CLARIFY("run_clarify", "POST", "/v1/runs/{run_id}/clarify"),
}

/** Which run-control surfaces the connected Gateway advertises. */
data class RunControlAvailability(
    val stop: Boolean = false,
    val approval: Boolean = false,
    val clarify: Boolean = false,
) {
    companion object {
        val NONE = RunControlAvailability()
    }
}

/** The outcome of a stop request. */
sealed interface RunStopOutcome {
    /** The Gateway accepted the stop and reports [status] for [runId]. */
    data class Accepted(
        val runId: RunId,
        val status: String,
    ) : RunStopOutcome

    /** `409 run_not_active`: the Run already settled, so the client reconciles. */
    data object AlreadySettled : RunStopOutcome

    /** `404`: the Gateway no longer knows the Run, so the client settles it locally. */
    data object Unknown : RunStopOutcome

    /** The port or the Gateway offers no stop surface. */
    data object Unsupported : RunStopOutcome
}

/** The outcome of one approval answer. */
sealed interface ApprovalAnswerOutcome {
    data object Resolved : ApprovalAnswerOutcome

    /** `409 approval_not_active` or `409 approval_not_pending`: the card is settled. */
    data object Stale : ApprovalAnswerOutcome

    data object Unsupported : ApprovalAnswerOutcome
}

/** The outcome of one clarification answer. */
sealed interface ClarificationAnswerOutcome {
    data object Resolved : ClarificationAnswerOutcome

    data object Stale : ClarificationAnswerOutcome

    data object Unsupported : ClarificationAnswerOutcome
}
