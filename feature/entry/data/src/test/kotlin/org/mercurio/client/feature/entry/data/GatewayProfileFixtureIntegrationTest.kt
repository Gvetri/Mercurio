package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.fixture.PinnedFixtureDescriptor
import org.mercurio.client.fixture.journey.JourneyGatewayProcess
import org.mercurio.client.fixture.journey.JourneyProfile
import org.mercurio.client.fixture.journey.JourneyScenario

class GatewayProfileFixtureIntegrationTest {
    private val repositoryRoot = laneRepositoryRoot()
    private val descriptor = PinnedFixtureDescriptor.load(repositoryRoot.resolve(PINNED_DESCRIPTOR_PATH))

    @Test
    fun default_profile_verifies_on_the_bare_route_with_the_default_key() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val repository = repository()
            val connection = savedConnection(apiOrigin, "default", DEFAULT_TOKEN)
            repository.save(connection)

            val capabilities = verifier(repository, httpClient).execute(connection)

            assertTrue(capabilities.supports("sessions"))
            val active = requireNotNull(repository.activeConnection())
            assertEquals(connection.id, active.id)
            assertEquals("default", active.profileName)
            assertEquals(DEFAULT_TOKEN, active.credential)
            assertEquals(VERIFIED_AT, active.lastVerifiedAtMillis)
            assertEquals(listOf("GET" to "/v1/capabilities"), telemetryRequests(endpoint, httpClient))
        }

    @Test
    fun named_profile_verifies_on_its_prefixed_route_with_its_own_key() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val repository = repository()
            val connection = savedConnection(apiOrigin, "beta", BETA_TOKEN)
            repository.save(connection)

            verifier(repository, httpClient).execute(connection)

            val active = requireNotNull(repository.activeConnection())
            assertEquals(connection.id, active.id)
            assertEquals("beta", active.profileName)
            assertEquals(BETA_TOKEN, active.credential)
            assertEquals(VERIFIED_AT, active.lastVerifiedAtMillis)
            assertEquals(listOf("GET" to "/p/beta/v1/capabilities"), telemetryRequests(endpoint, httpClient))
        }

    @Test
    fun a_default_key_against_a_named_profile_is_rejected_and_the_saved_record_is_kept() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val repository = repository()
            val connection = savedConnection(apiOrigin, "beta", DEFAULT_TOKEN)
            repository.save(connection)

            val error = captureFailure { verifier(repository, httpClient).execute(connection) }

            assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
            assertEquals(connection, repository.activeConnection())
            assertEquals(listOf("GET" to "/p/beta/v1/capabilities"), telemetryRequests(endpoint, httpClient))
        }

    @Test
    fun a_named_profile_key_against_the_default_profile_is_rejected_and_the_saved_record_is_kept() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val repository = repository()
            val connection = savedConnection(apiOrigin, "default", BETA_TOKEN)
            repository.save(connection)

            val error = captureFailure { verifier(repository, httpClient).execute(connection) }

            assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
            assertEquals(connection, repository.activeConnection())
            assertEquals(listOf("GET" to "/v1/capabilities"), telemetryRequests(endpoint, httpClient))
        }

    @Test
    fun an_unknown_or_unserved_profile_is_profile_not_served_and_keeps_the_saved_record() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val names = listOf("unknown", "background-sync")
            names.forEach { name ->
                val repository = repository()
                val connection = savedConnection(apiOrigin, name, BACKGROUND_TOKEN)
                repository.save(connection)

                val error = captureFailure { verifier(repository, httpClient).execute(connection) }

                assertEquals("name=$name", GatewayErrorCategory.PROFILE_NOT_SERVED, error.category)
                assertEquals("This profile is not served on this gateway.", error.message)
                assertFalse(error.message == GatewayErrorCategory.AUTHENTICATION_FAILED.safeMessage)
                assertEquals(connection, repository.activeConnection())
            }
            assertEquals(
                listOf(
                    "GET" to "/p/unknown/v1/capabilities",
                    "GET" to "/p/background-sync/v1/capabilities",
                ),
                telemetryRequests(endpoint, httpClient),
            )
        }

    @Test
    fun invalid_profile_names_are_rejected_before_any_network_request() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val invalidNames =
                listOf(
                    "../admin",
                    "bad/name",
                    "Bad Name",
                    "bad%name",
                    "bad?name",
                    "bad#name",
                    "BAD",
                    "-leading",
                    "_leading",
                    "a".repeat(65),
                )
            invalidNames.forEach { name ->
                val repository = repository()
                val connection = savedConnection(apiOrigin, name, BETA_TOKEN)
                repository.save(connection)

                val error = captureFailure { verifier(repository, httpClient).execute(connection) }

                assertEquals("name=$name", GatewayErrorCategory.INVALID_PROFILE_NAME, error.category)
                assertEquals(connection, repository.activeConnection())
            }
            assertEquals(emptyList<Pair<String, String>>(), telemetryRequests(endpoint, httpClient))
        }

    @Test
    fun runtime_clients_use_the_profile_prefix_and_keep_the_default_route_bare() =
        withProfileGateway { endpoint, httpClient ->
            val apiOrigin = normalizeGatewayEndpoint(endpoint)
            val defaultClient =
                DefaultGatewayClient(
                    endpoint = apiOrigin,
                    bearerToken = DEFAULT_TOKEN,
                    transport = OkHttpGatewayTransport(httpClient),
                )
            val profileClient =
                DefaultGatewayClient(
                    endpoint = apiOrigin,
                    bearerToken = BETA_TOKEN,
                    transport = OkHttpGatewayTransport(httpClient),
                    profileName = "beta",
                )

            assertTrue(defaultClient.discoverCapabilities().supports("sessions"))
            assertTrue(profileClient.discoverCapabilities().supports("sessions"))
            assertEquals(
                listOf(
                    "GET" to "/v1/capabilities",
                    "GET" to "/p/beta/v1/capabilities",
                ),
                telemetryRequests(endpoint, httpClient),
            )
        }

    private fun <T> withProfileGateway(block: (endpoint: String, httpClient: OkHttpClient) -> T): T {
        val scenario =
            JourneyScenario(
                name = "profile-verification",
                hermesRevision = descriptor.provenanceValue,
                port = freeLoopbackPort(),
                tls = true,
                capabilities = PublicBetaGatewayCapabilityManifest.current.requiredEndpoints.keys.toList() + "health",
                requireBearerCredential = DEFAULT_TOKEN,
                profiles =
                    listOf(
                        JourneyProfile(
                            name = "beta",
                            bearerCredential = BETA_TOKEN,
                        ),
                        JourneyProfile(
                            name = "background-sync",
                            served = false,
                            bearerCredential = BACKGROUND_TOKEN,
                        ),
                    ),
            )
        val httpClient = journeyTrustedClient(repositoryRoot.resolve(JOURNEY_CA_PEM_PATH))
        val process =
            JourneyGatewayProcess.start(
                scenario,
                repositoryRoot.resolve(JOURNEY_KEYSTORE_PATH),
                JOURNEY_KEYSTORE_PASSWORD,
            )
        try {
            return block(process.endpoint.toString(), httpClient)
        } finally {
            process.stop()
        }
    }

    private fun repository(): StoredGatewayConnectionRepository {
        val credentialStore = InMemoryGatewayCredentialStore()
        return StoredGatewayConnectionRepository(
            storage = InMemorySavedConnectionStorage(),
            credentialStore = credentialStore,
            legacyRepository =
                DefaultGatewayConnectionRepository(
                    InMemoryGatewayConnectionDataSource(),
                    credentialStore,
                ),
            normalizeEndpoint = ::normalizeGatewayEndpoint,
            clock = { INITIAL_SAVED_AT },
        )
    }

    private fun verifier(
        repository: StoredGatewayConnectionRepository,
        httpClient: OkHttpClient,
    ): VerifySavedGatewayConnection =
        VerifySavedGatewayConnection(
            repository = repository,
            clock = { VERIFIED_AT },
            discoverCapabilities = { endpoint, credential ->
                DefaultGatewayClient(
                    endpoint = endpoint,
                    bearerToken = credential,
                    transport = OkHttpGatewayTransport(httpClient),
                ).discoverCapabilities()
            },
        )

    private fun savedConnection(
        apiOrigin: String,
        profileName: String,
        credential: String,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection(apiOrigin, profileName),
            machineLabel = SavedGatewayConnection.machineLabelFor(apiOrigin),
            instance = InstanceIdentity(origin = apiOrigin),
            apiOrigin = apiOrigin,
            profileName = profileName,
            credential = credential,
            lastVerifiedAtMillis = INITIAL_SAVED_AT,
        )

    private fun telemetryRequests(
        endpoint: String,
        httpClient: OkHttpClient,
    ): List<Pair<String, String>> {
        val request =
            Request
                .Builder()
                .url("$endpoint/__fixture/telemetry")
                .header("X-Journey-Probe", "profile-verification-test")
                .build()
        val body =
            httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Telemetry returned HTTP ${response.code}." }
                response.body.string()
            }
        return Json
            .parseToJsonElement(body)
            .jsonObject
            .getValue("requests")
            .jsonArray
            .map { element ->
                val fields = element.jsonObject
                fields.getValue("method").jsonPrimitive.content to fields.getValue("path").jsonPrimitive.content
            }
    }

    private fun captureFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
    }

    private companion object {
        const val DEFAULT_TOKEN = "synthetic-default-token"
        const val BETA_TOKEN = "synthetic-beta-token"
        const val BACKGROUND_TOKEN = "synthetic-background-token"
        const val INITIAL_SAVED_AT = 1_000L
        const val VERIFIED_AT = 9_000L
    }
}
