package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object JourneyTextSettingsInvariants {
    /** The flow reads the long transcript when it opens the Session; a later open may be served from cache. */
    internal const val MIN_TEXT_TRANSCRIPT_READS = 1

    internal fun verifyTextSettings(telemetry: JsonObject) {
        requireConnectionAttempted(telemetry)
        val requests =
            telemetry.getValue("requests").jsonArray.map { request ->
                val fields = request.jsonObject
                fields.getValue("method").jsonPrimitive.content to fields.getValue("path").jsonPrimitive.content
            }
        val writes = requests.filter { (method, _) -> method != "GET" }
        check(writes.isEmpty()) {
            "The text settings journey mutated Gateway state: $writes"
        }
        check(requests.any { (method, path) -> method == "GET" && path == "/api/sessions" }) {
            "The text settings journey never loaded the Session list."
        }
        val transcriptReads =
            requests.count { (method, path) ->
                method == "GET" && path == "/api/sessions/$TEXT_SESSION_ID/messages"
            }
        check(transcriptReads >= MIN_TEXT_TRANSCRIPT_READS) {
            "The text settings journey never read the long transcript behind the fold."
        }
        val runCreates = telemetry["run_creates"]?.jsonObject.orEmpty()
        check(runCreates.values.all { it.jsonPrimitive.int == 0 }) {
            "The text settings journey recorded a Run creation: $runCreates"
        }
    }

    const val TEXT_SESSION_ID = "session-text"
}
