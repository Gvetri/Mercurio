package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object JourneyMessageFoldInvariants {
    internal const val MIN_FOLD_TRANSCRIPT_READS = 1

    internal fun verifyMessageFold(telemetry: JsonObject) {
        requireConnectionAttempted(telemetry)
        val requests =
            telemetry.getValue("requests").jsonArray.map { request ->
                val fields = request.jsonObject
                fields.getValue("method").jsonPrimitive.content to fields.getValue("path").jsonPrimitive.content
            }
        val writes = requests.filter { (method, _) -> method != "GET" }
        check(writes.isEmpty()) {
            "The message fold journey mutated Gateway state: $writes"
        }
        check(requests.any { (method, path) -> method == "GET" && path == "/api/sessions" }) {
            "The message fold journey never loaded the Session list."
        }
        val transcriptReads =
            requests.count { (method, path) ->
                method == "GET" && path == "/api/sessions/$FOLD_SESSION_ID/messages"
            }
        check(transcriptReads >= MIN_FOLD_TRANSCRIPT_READS) {
            "The message fold journey never read the long transcript of the fold Session."
        }
        val runCreates = telemetry["run_creates"]?.jsonObject.orEmpty()
        check(runCreates.values.all { it.jsonPrimitive.int == 0 }) {
            "The message fold journey recorded a Run creation: $runCreates"
        }
    }

    const val FOLD_SESSION_ID = "session-fold"
}
