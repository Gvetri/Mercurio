package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonObject

internal object JourneyTranscriptReasoningBlockInvariants {
    internal const val REASONING_BLOCK_SESSION_ID = "session-reasoning"
    internal const val REASONING_BLOCK_RUN_ID = "reasoning-run"

    internal fun verifyTranscriptReasoningBlock(telemetry: JsonObject) {
        requireConnectionAttempted(telemetry)
        check(runCreatesFor(telemetry, REASONING_BLOCK_SESSION_ID) == 1) {
            "The transcript reasoning block journey did not submit exactly one Run."
        }
        val stream = sseFor(telemetry, REASONING_BLOCK_RUN_ID)
        check(stream.opened == 1) {
            "The transcript reasoning block journey observed the Run ${stream.opened} times; expected exactly 1."
        }
        check(
            recordedRequestPaths(telemetry).any { path ->
                path == "/api/sessions/$REASONING_BLOCK_SESSION_ID/messages"
            },
        ) {
            "The transcript reasoning block journey never read the Session transcript."
        }
    }
}
