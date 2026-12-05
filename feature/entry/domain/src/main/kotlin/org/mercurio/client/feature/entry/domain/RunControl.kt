package org.mercurio.client.feature.entry.domain

/**
 * The additive-optional Run control rows of a discovered capability table. A missing row keeps
 * the client's local-only behaviour; it never fails connection verification.
 */
data class RunControlCapabilities(
    val stop: Boolean = false,
    val approval: Boolean = false,
    val clarify: Boolean = false,
) {
    companion object {
        val unavailable = RunControlCapabilities()
    }
}

fun GatewayCapabilities.runControlCapabilities(): RunControlCapabilities =
    RunControlCapabilities(
        stop = endpoints[RUN_STOP_ENDPOINT].matches(GatewayEndpoint("POST", RUN_STOP_PATH)),
        approval = endpoints[RUN_APPROVAL_ENDPOINT].matches(GatewayEndpoint("POST", RUN_APPROVAL_PATH)),
        clarify = endpoints[RUN_CLARIFY_ENDPOINT].matches(GatewayEndpoint("POST", RUN_CLARIFY_PATH)),
    )

sealed interface StopRunResult {
    data class Accepted(
        val status: String,
    ) : StopRunResult

    data object AlreadySettled : StopRunResult

    data object Unsupported : StopRunResult
}

sealed interface ApprovalAnswerResult {
    data object Resolved : ApprovalAnswerResult

    data object Stale : ApprovalAnswerResult

    data object Unsupported : ApprovalAnswerResult
}

const val RUN_STOP_ENDPOINT = "run_stop"

const val RUN_APPROVAL_ENDPOINT = "run_approval"

const val RUN_CLARIFY_ENDPOINT = "run_clarify"

const val RUN_STOP_PATH = "/v1/runs/{run_id}/stop"

const val RUN_APPROVAL_PATH = "/v1/runs/{run_id}/approval"

const val RUN_CLARIFY_PATH = "/v1/runs/{run_id}/clarify"
