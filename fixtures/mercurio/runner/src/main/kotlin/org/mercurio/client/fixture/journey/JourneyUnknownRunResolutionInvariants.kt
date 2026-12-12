package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object JourneyUnknownRunResolutionInvariants {
    internal fun verifyUnknownRunResolution(telemetry: JsonObject) {
        requireConnectionAttempted(telemetry)
        val resolutions = telemetry.getValue("resolution_requests").jsonPrimitive.int
        check(resolutions == 1) { "The client sent $resolutions resolve-unknown requests; expected exactly 1." }
        val body =
            telemetry.getValue("resolution_bodies")
                .jsonArray
                .singleOrNull()
                ?.jsonPrimitive
                ?.content
                ?: error("The journey telemetry carries no resolve-unknown body.")
        val sent = Json.parseToJsonElement(body).jsonObject
        check(sent.keys == setOf("admission_id", "execution_generation")) {
            "The resolve-unknown body carried ${sent.keys}; expected exactly the two identity keys."
        }
        check(sent.getValue("admission_id").jsonPrimitive.content == ADMISSION_ID) {
            "The resolve-unknown body carried the wrong admission identity."
        }
        check(sent.getValue("execution_generation").jsonPrimitive.int == EXECUTION_GENERATION) {
            "The resolve-unknown body carried the wrong execution generation."
        }
        check(runStatusRequests(telemetry) >= 2) {
            "The client did not reconcile the unknown Run and re-reconcile after the recovered receipt."
        }
        check(runCreatesFor(telemetry, JourneyInvariants.ACTIVE_SESSION_ID) == 1) {
            "The client submitted the unknown-resolution Run more than once."
        }
    }

    private const val ADMISSION_ID = "admission-journey-1"
    private const val EXECUTION_GENERATION = 3
}
