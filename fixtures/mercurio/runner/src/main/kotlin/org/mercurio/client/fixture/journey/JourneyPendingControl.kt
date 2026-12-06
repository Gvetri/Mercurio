package org.mercurio.client.fixture.journey

/** One prompt the deterministic Gateway reports in a Run status `pending_controls[]`. */
data class JourneyPendingControl(
    val kind: String,
    val promptId: String,
    val executionGeneration: Int,
    val choices: List<String>,
    val command: String? = null,
    val description: String? = null,
    val question: String? = null,
    val multiSelect: Boolean = false,
    val timeoutSeconds: Int? = null,
) {
    init {
        require(kind == "approval" || kind == "clarify") { "A pending control kind must be approval or clarify." }
        require(promptId.isNotBlank()) { "A pending control requires a prompt id." }
        require(executionGeneration >= 0) { "A pending control requires a non-negative generation." }
    }
}
