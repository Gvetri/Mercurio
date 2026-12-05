package org.mercurio.client.feature.entry.domain

/**
 * One prompt the Gateway parks a Run on until the client answers it.
 *
 * The Gateway advertises the choices; this client never invents one. A prompt kind this client
 * does not know is dropped by the status parser, so it cannot be drawn as a different kind.
 */
sealed interface PendingControl {
    val promptId: String
    val executionGeneration: Int
    val choices: List<String>
    val timeoutSeconds: Int?

    data class Approval(
        override val promptId: String,
        override val executionGeneration: Int,
        override val choices: List<String>,
        override val timeoutSeconds: Int?,
        val command: String,
        val description: String?,
    ) : PendingControl

    data class Clarification(
        override val promptId: String,
        override val executionGeneration: Int,
        override val choices: List<String>,
        override val timeoutSeconds: Int?,
        val question: String,
        val multiSelect: Boolean,
    ) : PendingControl
}

object ApprovalChoice {
    const val ONCE = "once"
    const val SESSION = "session"
    const val ALWAYS = "always"
    const val DENY = "deny"

    const val PERMANENT_ALWAYS: String = ALWAYS
}
