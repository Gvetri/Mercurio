package org.mercurio.client.feature.entry.domain

/**
 * The outcome of closing one unknown Run with its exact admission identity.
 *
 * `POST /v1/runs/{run_id}/resolve-unknown` settles the lost owner epoch and never sends the text
 * again: `unknown` is not terminal, so only this call (or a later Gateway write) settles the Run.
 */
sealed interface RunResolutionOutcome {
    /**
     * The Gateway recovered the finished answer: [status] is the Run's terminal status and the
     * answer appears as the terminal result.
     */
    data class Recovered(
        val runId: RunId,
        val status: String,
    ) : RunResolutionOutcome

    /** The Gateway closed the Run with no answer; the client hands the turn to the failure surface. */
    data class Closed(
        val runId: RunId,
    ) : RunResolutionOutcome

    /** The Gateway refused the close or the check could not reach a verdict: the client never claims a close. */
    data object Refused : RunResolutionOutcome

    /** The port or the Gateway offers no resolution surface: the uncertainty notice stays. */
    data object Unsupported : RunResolutionOutcome
}
