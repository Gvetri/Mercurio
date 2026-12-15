package org.mercurio.client.fixture.journey

/**
 * One named profile a journey scenario serves under `/p/<name>/...`. The default profile stays on
 * the bare route and keeps its credential on `require_bearer_credential`.
 */
data class JourneyProfile(
    val name: String,
    val served: Boolean = true,
    val bearerCredential: String? = null,
    val sessions: List<JourneySession> = emptyList(),
    val runs: List<JourneyRunScript> = emptyList(),
) {
    init {
        require(name.matches(PROFILE_NAME_PATTERN)) { "Journey profile names must use lowercase kebab-case." }
        require(name != DEFAULT_PROFILE_NAME) { "The default profile uses the bare route." }
        require(bearerCredential == null || bearerCredential.isNotBlank()) {
            "A journey profile bearer credential must not be blank."
        }
        require(!served || bearerCredential != null) { "A served journey profile needs its own bearer credential." }
    }
}

private const val DEFAULT_PROFILE_NAME = "default"

private val PROFILE_NAME_PATTERN = Regex("[a-z][a-z0-9-]*")

internal fun JourneyScenario.forProfile(profile: JourneyProfile): JourneyScenario =
    copy(
        sessions = profile.sessions,
        runs = profile.runs,
        requireBearerCredential = profile.bearerCredential,
    )
