package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

internal object JourneyProfileParser {
    internal fun parseProfiles(root: JsonObject): List<JourneyProfile> =
        root["profiles"]?.jsonArray.orEmpty().mapIndexed { index, element ->
            val profile = element.jsonObject
            rejectUnknownKeys(profile, allowedProfileKeys, "profile[$index]")
            JourneyProfile(
                name = JourneyScenarioJson.requiredString(profile, "name"),
                served = JourneyScenarioJson.optionalBoolean(profile, "served", default = true),
                bearerCredential = JourneyScenarioJson.optionalString(profile, "bearer_credential"),
                sessions = JourneyScenarioParser.parseSessions(profile),
                runs = JourneyScenarioJson.parseRuns(profile),
            )
        }
}

private val allowedProfileKeys = setOf("name", "served", "bearer_credential", "sessions", "runs")
