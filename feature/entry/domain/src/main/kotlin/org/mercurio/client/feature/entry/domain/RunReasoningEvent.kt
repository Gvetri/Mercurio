package org.mercurio.client.feature.entry.domain

/**
 * The typed payload of a `reasoning.available` event: the bounded reasoning preview the Gateway
 * sends. A record whose `text` is missing, not a string, or blank is not built at all, and the
 * event keeps its run-alive meaning.
 */
data class RunReasoningEvent(
    val text: String,
)
