package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonObject

internal object JourneyTranscriptToolRowInvariants {
    internal const val TOOL_ROWS_SESSION_ID = "session-tools"

    internal fun verifyTranscriptToolRows(telemetry: JsonObject) {
        requireConnectionAttempted(telemetry)
        check(runCreatesFor(telemetry, TOOL_ROWS_SESSION_ID) == 1) {
            "The transcript tool rows journey did not submit exactly one Run."
        }
        check(recordedRequestPaths(telemetry).any { path -> path == "/api/sessions/$TOOL_ROWS_SESSION_ID/messages" }) {
            "The transcript tool rows journey never read the Session transcript."
        }
    }
}
