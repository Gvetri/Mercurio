package org.mercurio.client.feature.entry.domain

/** The two prompt kinds a waiting Run can publish in `pending_controls[]`. */
enum class PendingControlKind(
    val wireName: String,
) {
    APPROVAL("approval"),
    CLARIFY("clarify"),
}

/**
 * One prompt a waiting Run publishes in `GET /v1/runs/{run_id}` `pending_controls[]`.
 *
 * The client keeps the Gateway's own words: [command], [description], [question], and
 * [choices] are advertised values, never client copy. An approval carries a command and a
 * description; a clarification carries a question, its options, and whether more than one
 * option may be chosen.
 */
data class PendingControl(
    val kind: PendingControlKind,
    val promptId: String,
    val executionGeneration: Long,
    val choices: List<String>,
    val command: String? = null,
    val description: String? = null,
    val question: String? = null,
    val multiSelect: Boolean = false,
    val timeoutSeconds: Int? = null,
)
