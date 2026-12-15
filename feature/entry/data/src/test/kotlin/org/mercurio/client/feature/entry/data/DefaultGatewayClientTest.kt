package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.ReconcileRun
import org.mercurio.client.feature.entry.domain.GatewayContractPort
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.RunCreateRequest
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunReconciliationDecision
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.modelCatalogSurface
import org.mercurio.client.feature.entry.domain.satisfies
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.cert.CertPathValidatorException
import java.util.ArrayDeque
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

private const val RETRY_RUN_ID = "4c1d8e62-9a3f-4b7b-b5d2-8f6a7c1e9d04"

class DefaultGatewayClientTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val contractsRoot = repositoryRoot.resolve("fixtures/mercurio/contracts")

    @Test
    fun adapter_executes_every_supported_operation_against_the_client_owned_fixtures() =
        runBlocking {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            response("capabilities/success.json"),
                            response("sessions/list-response-page-1.json"),
                            response("sessions/create-response.json"),
                            response("sessions/open-response.json"),
                            response("sessions/history-response-populated.json"),
                            response("sessions/rename-response.json"),
                            response("sessions/delete-response.json"),
                            response("sessions/pin-response.json"),
                            response("sessions/unpin-response.json"),
                            response("runs/create-response.json"),
                            response("runs/status-response.json"),
                        ),
                    eventStream = GatewayEventStream(statusCode = 200, lines = sseLines("runs/observation.sse")),
                )
            val client = DefaultGatewayClient("https://gateway.example", "test-token", transport)
            val sessionId = SessionId(SESSION_ID)

            assertEveryOperationAgainstFixtures(transport, client, sessionId)
            assertRecordedRequests(transport)
        }

    private suspend fun assertEveryOperationAgainstFixtures(
        transport: RecordingTransport,
        client: GatewayContractPort,
        sessionId: SessionId,
    ) {
        val capabilities = client.discoverCapabilities()
        assertEquals(10, capabilities.endpoints.size)
        assertTrue(capabilities.supports("run_events"))
        val page = client.listSessions()
        assertEquals(1, page.sessions.size)
        assertEquals(20, page.nextOffset)
        assertEquals(CREATED_SESSION_ID, client.createSession(null).id.value)
        assertEquals(sessionId, client.openSession(sessionId).id)
        val history = client.loadSessionHistory(sessionId)
        assertEquals(sessionId, history.sessionId)
        assertEquals(listOf("1", "2"), history.messages.map { it.id })
        assertEquals("user", history.messages.first().role)
        assertEquals("Run this", history.messages.first().content)
        assertEquals("Authoritative result", history.messages.last().content)
        assertNull(history.messages.first().runId)
        assertEquals("1788897600.0", history.messages.last().timestamp)
        assertEquals("Renamed session", client.renameSession(sessionId, "Renamed session").title)
        client.deleteSession(sessionId)
        assertTrue(client.pinSession(sessionId).pinned)
        assertFalse(client.unpinSession(sessionId).pinned)
        val run = client.createRun(sessionId, "")
        assertEquals(RUN_ID, run.id.value)
        assertEquals("started", run.status)
        assertEquals(sessionId, run.sessionId)
        assertEquals("completed", client.getRunStatus(RunId(RUN_ID)).status)
        assertEquals(
            listOf(RunEventType.TOOL_STARTED, RunEventType.MESSAGE_DELTA, RunEventType.COMPLETED),
            client.observeRun(RunId(RUN_ID)).collectEvents().map { it.type },
        )
        assertTrue(transport.eventStreamClosed)
    }

    private fun assertRecordedRequests(transport: RecordingTransport) {
        val expectedFixtures =
            listOf(
                "capabilities/request.json",
                "sessions/list-request.json",
                "sessions/create-request.json",
                "sessions/open-request.json",
                "sessions/history-request.json",
                "sessions/rename-request.json",
                "sessions/delete-request.json",
                "sessions/pin-request.json",
                "sessions/unpin-request.json",
                "runs/create-request.json",
                "runs/status-request.json",
            )
        assertEquals(expectedFixtures.size + 1, transport.requests.size)
        expectedFixtures.forEachIndexed { index, fixturePath ->
            assertFixtureRequest(transport.requests[index], fixturePath)
        }
        assertFixtureRequest(
            transport.requests.last(),
            "runs/status-request.json",
            expectedPath = "/v1/runs/$RUN_ID/events",
        )
        assertEquals("text/event-stream", transport.requests.last().headers["Accept"])
    }

    @Test
    fun retry_run_creation_uses_the_same_create_contract_and_returns_a_distinct_authoritative_identity() =
        runBlocking {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            response("runs/create-response.json"),
                            response("runs/create-response-retry.json"),
                        ),
                )
            val client = DefaultGatewayClient("https://gateway.example", "test-token", transport)
            val sessionId = SessionId(SESSION_ID)

            val original = client.createRun(sessionId, "")
            val retried = client.createRun(sessionId, "")

            assertEquals(RUN_ID, original.id.value)
            assertEquals(RETRY_RUN_ID, retried.id.value)
            assertNotEquals(original.id, retried.id)
            assertEquals(sessionId, original.sessionId)
            assertEquals(sessionId, retried.sessionId)
            assertEquals(2, transport.requests.size)
            transport.requests.forEach { request -> assertFixtureRequest(request, "runs/create-request.json") }
        }

    @Test
    fun run_reconciliation_uses_the_authoritative_status_then_history_contract_sequence() =
        runBlocking {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            response("runs/status-response.json"),
                            response("sessions/history-response-populated.json"),
                        ),
                )
            val client = DefaultGatewayClient("https://gateway.example", "test-token", transport)

            val result = ReconcileRun(client, client).execute(RunId(RUN_ID), SessionId(SESSION_ID))

            assertEquals("completed", result.run.status)
            assertEquals("Authoritative result", result.history.messages.last().content)
            assertEquals(RunReconciliationDecision.CONFIRMED, result.decision)
            assertEquals(
                listOf(
                    "/v1/runs/$RUN_ID",
                    "/api/sessions/$SESSION_ID/messages",
                ),
                transport.requests.map { URI(it.url).path },
            )
            assertFixtureRequest(transport.requests[0], "runs/status-request.json")
            assertFixtureRequest(transport.requests[1], "sessions/history-request.json")
        }

    @Test
    fun configured_profile_endpoint_is_used_without_discovery_or_route_extensions() =
        runBlocking {
            val transport = RecordingTransport(responses = listOf(response("capabilities/success.json")))
            val client = DefaultGatewayClient("https://gateway.example/profile-a/", "test-token", transport)

            client.discoverCapabilities()

            assertEquals("https://gateway.example/profile-a/v1/capabilities", transport.requests.single().url)
        }

    @Test
    fun named_profile_targets_the_profile_route() =
        runBlocking {
            val transport = RecordingTransport(responses = listOf(response("capabilities/success.json")))
            val client =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport = transport,
                    profileName = "records-dev",
                )

            client.discoverCapabilities()

            assertEquals(
                "https://gateway.example/p/records-dev/v1/capabilities",
                transport.requests.single().url,
            )
        }

    @Test
    fun named_profile_prefixes_every_api_request_with_the_profile_credential() =
        runBlocking {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            response("capabilities/success.json"),
                            response("sessions/list-response-page-1.json"),
                            response("sessions/create-response.json"),
                            response("sessions/open-response.json"),
                            response("sessions/history-response-populated.json"),
                            response("sessions/rename-response.json"),
                            response("sessions/delete-response.json"),
                            response("sessions/pin-response.json"),
                            response("sessions/unpin-response.json"),
                            response("runs/create-response.json"),
                            response("runs/status-response.json"),
                        ),
                    eventStream = GatewayEventStream(statusCode = 200, lines = sseLines("runs/observation.sse")),
                )
            val client =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "profile-token",
                    transport = transport,
                    profileName = "records-dev",
                )
            val sessionId = SessionId(SESSION_ID)

            client.discoverCapabilities()
            client.listSessions()
            client.createSession(null)
            client.openSession(sessionId)
            client.loadSessionHistory(sessionId)
            client.renameSession(sessionId, "Renamed session")
            client.deleteSession(sessionId)
            client.pinSession(sessionId)
            client.unpinSession(sessionId)
            client.createRun(sessionId, "")
            client.getRunStatus(RunId(RUN_ID))
            client.observeRun(RunId(RUN_ID)).collectEvents()

            val expectedPaths =
                listOf(
                    "/p/records-dev/v1/capabilities",
                    "/p/records-dev/api/sessions",
                    "/p/records-dev/api/sessions",
                    "/p/records-dev/api/sessions/$SESSION_ID",
                    "/p/records-dev/api/sessions/$SESSION_ID/messages",
                    "/p/records-dev/api/sessions/$SESSION_ID",
                    "/p/records-dev/api/sessions/$SESSION_ID",
                    "/p/records-dev/api/sessions/$SESSION_ID",
                    "/p/records-dev/api/sessions/$SESSION_ID",
                    "/p/records-dev/v1/runs",
                    "/p/records-dev/v1/runs/$RUN_ID",
                    "/p/records-dev/v1/runs/$RUN_ID/events",
                )
            assertEquals(expectedPaths, transport.requests.map { request -> URI(request.url).path })
            assertTrue(transport.requests.all { request -> request.headers["Authorization"] == "Bearer profile-token" })
        }

    @Test
    fun capability_status_401_and_404_map_to_distinct_profiles_and_kept_session_errors() =
        runBlocking {
            val unauthorized =
                captureFailure {
                    DefaultGatewayClient(
                        endpoint = "https://gateway.example",
                        bearerToken = "test-token",
                        transport = RecordingTransport(responses = listOf(GatewayHttpResponse(401, "{}"))),
                    ).discoverCapabilities()
                }
            val missingProfile =
                captureFailure {
                    DefaultGatewayClient(
                        endpoint = "https://gateway.example",
                        bearerToken = "test-token",
                        transport = RecordingTransport(responses = listOf(GatewayHttpResponse(404, "{}"))),
                        profileName = "unknown",
                    ).discoverCapabilities()
                }
            val missingSession =
                captureFailure {
                    DefaultGatewayClient(
                        endpoint = "https://gateway.example",
                        bearerToken = "test-token",
                        transport = RecordingTransport(responses = listOf(GatewayHttpResponse(404, "{}"))),
                        profileName = "records-dev",
                    ).openSession(SessionId(SESSION_ID))
                }

            assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, unauthorized.category)
            assertEquals(GatewayErrorCategory.PROFILE_NOT_SERVED, missingProfile.category)
            assertNotEquals(unauthorized.message, missingProfile.message)
            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, missingSession.category)
        }

    @Test
    fun invalid_profile_names_are_rejected_before_any_transport_request() {
        val transport = RecordingTransport()
        listOf("../admin", "bad/name", "Bad Name", "bad%name", "-leading", "_leading", "a".repeat(65)).forEach { name ->
            assertFailure(GatewayErrorCategory.INVALID_PROFILE_NAME) {
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport = transport,
                    profileName = name,
                )
            }
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun session_list_forwards_and_encodes_the_server_limit_and_offset_parameters() =
        runBlocking {
            val transport = RecordingTransport(responses = listOf(response("sessions/list-response-page-1.json")))
            val client = DefaultGatewayClient("https://gateway.example", "test-token", transport)

            client.listSessions(
                SessionListRequest(
                    limit = 7,
                    offset = 42,
                ),
            )

            assertEquals(
                "limit=7&offset=42",
                URI(transport.requests.single().url).rawQuery,
            )
        }

    @Test
    fun capabilities_allow_unknown_additive_endpoints_but_reject_missing_required_endpoints() =
        runBlocking {
            val additiveClient =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport = RecordingTransport(responses = listOf(response("capabilities/unknown-additive.json"))),
                )

            val capabilities = additiveClient.discoverCapabilities()

            assertTrue(capabilities.supports("gateway_future_endpoint"))
            assertEquals(11, capabilities.endpoints.size)

            val missingClient =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport = RecordingTransport(responses = listOf(response("capabilities/missing-required.json"))),
                )

            assertFailure(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE) {
                missingClient.discoverCapabilities()
            }
        }

    @Test
    fun capabilities_with_a_mismatched_required_path_are_rejected() =
        runBlocking {
            val fixture =
                Json.parseToJsonElement(contractsRoot.resolve("capabilities/success.json").readText()).jsonObject
            val mismatchedBody =
                fixture
                    .getValue("response")
                    .jsonObject
                    .getValue("body")
                    .toString()
                    .replace(
                        "\"/api/sessions/{session_id}/messages\"",
                        "\"/api/sessions/{session_id}/history\"",
                    )
            val client =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport =
                        RecordingTransport(
                            responses = listOf(GatewayHttpResponse(statusCode = 200, body = mismatchedBody)),
                        ),
                )

            assertFailure(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE) {
                client.discoverCapabilities()
            }
        }

    @Test
    fun run_creation_pins_both_the_unset_and_the_selected_model_and_effort_request_shapes() =
        runBlocking {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            response("runs/create-response.json"),
                            response("runs/create-response.json"),
                        ),
                )
            val client = DefaultGatewayClient("https://gateway.example", "test-token", transport)
            val sessionId = SessionId(SESSION_ID)

            val selected =
                client.createRun(
                    RunCreateRequest(
                        sessionId = sessionId,
                        input = "",
                        model = "deepseek-v4-flash",
                        effort = "medium",
                    ),
                )
            val unset = client.createRun(RunCreateRequest(sessionId = sessionId, input = ""))

            assertEquals(RUN_ID, selected.id.value)
            assertEquals(sessionId, unset.sessionId)
            assertEquals(2, transport.requests.size)
            assertFixtureRequest(transport.requests[0], "runs/create-request-model-effort.json")
            assertFixtureRequest(transport.requests[1], "runs/create-request.json")
        }

    @Test
    fun an_advertised_run_models_row_detects_the_pinned_catalog_without_changing_verification() =
        runBlocking {
            val success =
                clientForBody(capabilitiesBodyWithRunModels("capabilities/success.json")).discoverCapabilities()
            assertEquals(11, success.endpoints.size)
            assertEquals(ModelCatalogSurface.RUN_MODELS, success.modelCatalogSurface())

            val additive =
                clientForBody(capabilitiesBodyWithRunModels("capabilities/unknown-additive.json"))
                    .discoverCapabilities()
            assertEquals(12, additive.endpoints.size)
            assertEquals(ModelCatalogSurface.RUN_MODELS, additive.modelCatalogSurface())

            val noRow = clientForResponse("capabilities/success.json").discoverCapabilities()
            assertNull(noRow.modelCatalogSurface())
        }

    @Test
    fun the_captured_live_capabilities_detect_the_deployed_surface_and_advertise_no_run_models_row() =
        runBlocking {
            val capabilities = clientForResponse("capabilities/captured-live.json").discoverCapabilities()

            assertNull(capabilities.endpoints["run_models"])
            assertEquals(
                GatewayEndpoint("GET", "/api/model/options"),
                capabilities.endpoints["model_options"],
            )
            assertEquals(ModelCatalogSurface.MODEL_OPTIONS, capabilities.modelCatalogSurface())
            assertTrue(capabilities.satisfies(PublicBetaGatewayCapabilityManifest.current))
        }

    @Test
    fun a_mismatched_run_models_row_is_not_detected_and_cannot_rescue_missing_required_endpoints() =
        runBlocking {
            val wrongMethod =
                clientForBody(capabilitiesBodyWithRunModels("capabilities/success.json", method = "POST"))
                    .discoverCapabilities()
            assertNull(wrongMethod.modelCatalogSurface())

            val wrongPath =
                clientForBody(capabilitiesBodyWithRunModels("capabilities/success.json", path = "/api/model"))
                    .discoverCapabilities()
            assertNull(wrongPath.modelCatalogSurface())

            val advertisedButIncomplete =
                clientForBody(capabilitiesBodyWithRunModels("capabilities/missing-required.json"))
            assertFailure(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE) {
                advertisedButIncomplete.discoverCapabilities()
            }
        }

    @Test
    fun authentication_failure_is_safe_and_does_not_expose_the_bearer_token() =
        runBlocking {
            val client =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "secret-token",
                    transport =
                        RecordingTransport(
                            responses = listOf(response("connection/authentication-failed.json")),
                        ),
                )

            val error = captureFailure { client.discoverCapabilities() }

            assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
            assertFalse(error.message.orEmpty().contains("secret-token"))
            assertFalse(error.message.orEmpty().contains("authentication_failed"))
        }

    @Test
    fun invalid_address_and_secure_connection_failures_have_stable_categories() =
        runBlocking {
            assertFailure(GatewayErrorCategory.INVALID_ADDRESS) {
                DefaultGatewayClient("http://gateway.example", "test-token", RecordingTransport())
            }

            listOf(
                SSLHandshakeException("certificate detail"),
                SSLPeerUnverifiedException("hostname mismatch"),
                CertPathValidatorException("unknown certificate authority"),
            ).forEach { failure ->
                val secureClient =
                    DefaultGatewayClient(
                        endpoint = "https://gateway.example",
                        bearerToken = "test-token",
                        transport = RecordingTransport(failure = failure),
                    )

                val error = captureFailure { secureClient.discoverCapabilities() }

                assertEquals(GatewayErrorCategory.SECURE_CONNECTION_FAILED, error.category)
                assertFalse(error.message.orEmpty().contains(failure.message.orEmpty()))
            }
        }

    @Test
    fun gateway_transport_failures_are_safe_and_stable() =
        runBlocking {
            val client =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "secret-token",
                    transport = RecordingTransport(failure = IOException("Authorization: Bearer ***")),
                )

            val error = captureFailure { client.discoverCapabilities() }

            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, error.category)
            assertFalse(error.message.orEmpty().contains("secret-token"))
            assertFalse(error.message.orEmpty().contains("Authorization"))
        }

    @Test
    fun malformed_json_fields_and_sse_framing_fail_with_invalid_response() =
        runBlocking {
            val invalidJsonClient = clientForResponse("malformed/invalid-json.json")
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) { invalidJsonClient.discoverCapabilities() }

            val missingFieldClient = clientForResponse("malformed/missing-required-field.json")
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) { missingFieldClient.listSessions() }

            val invalidTypeClient = clientForResponse("malformed/invalid-required-field-type.json")
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) { invalidTypeClient.listSessions() }

            val invalidSseClient =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport =
                        RecordingTransport(
                            eventStream =
                                GatewayEventStream(
                                    statusCode = 200,
                                    lines = sseLines("malformed/invalid-sse-framing.sse"),
                                ),
                        ),
                )

            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                invalidSseClient.observeRun(RunId(RUN_ID)).collectEvents()
            }
        }

    @Test
    fun resource_identity_mismatches_are_rejected_as_invalid_responses() =
        runBlocking {
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/mismatched-session-response.json").openSession(SessionId(SESSION_ID))
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/mismatched-session-response.json")
                    .renameSession(SessionId(SESSION_ID), "Renamed")
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse(
                    "malformed/mismatched-history-response.json",
                ).loadSessionHistory(SessionId(SESSION_ID))
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/mismatched-pin-response.json").pinSession(SessionId(SESSION_ID))
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/mismatched-pin-response.json").unpinSession(SessionId(SESSION_ID))
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/incomplete-run-admission-response.json")
                    .createRun(SessionId(SESSION_ID), "input")
            }
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                clientForResponse("malformed/mismatched-run-status-response.json").getRunStatus(RunId(RUN_ID))
            }

            val mismatchedEventClient =
                DefaultGatewayClient(
                    endpoint = "https://gateway.example",
                    bearerToken = "test-token",
                    transport =
                        RecordingTransport(
                            eventStream =
                                GatewayEventStream(
                                    statusCode = 200,
                                    lines = sseLines("malformed/mismatched-run-event.sse"),
                                ),
                        ),
                )
            assertFailure(GatewayErrorCategory.INVALID_RESPONSE) {
                mismatchedEventClient.observeRun(RunId(RUN_ID)).collectEvents()
            }
        }

    @Test
    fun run_observation_opens_lazily_and_explicit_close_releases_partial_stream() =
        runBlocking {
            val transport =
                RecordingTransport(
                    eventStream = GatewayEventStream(statusCode = 200, lines = sseLines("runs/observation.sse")),
                )
            val observation =
                DefaultGatewayClient("https://gateway.example", "test-token", transport)
                    .observeRun(RunId(RUN_ID))

            assertTrue(transport.requests.isEmpty())
            val event = observation.next()
            assertTrue(transport.requests.isNotEmpty())
            assertNotNull(event)
            assertFalse(transport.eventStreamClosed)

            observation.close()

            assertTrue(transport.eventStreamClosed)
        }

    private fun clientForResponse(path: String): GatewayContractPort =
        DefaultGatewayClient(
            endpoint = "https://gateway.example",
            bearerToken = "test-token",
            transport = RecordingTransport(responses = listOf(response(path))),
        )

    private fun clientForBody(body: String): GatewayContractPort =
        DefaultGatewayClient(
            endpoint = "https://gateway.example",
            bearerToken = "test-token",
            transport = RecordingTransport(responses = listOf(GatewayHttpResponse(statusCode = 200, body = body))),
        )

    private fun capabilitiesBodyWithRunModels(
        fixturePath: String,
        method: String = "GET",
        path: String = "/api/models",
    ): String {
        val root = Json.parseToJsonElement(contractsRoot.resolve(fixturePath).readText()).jsonObject
        val body = root.getValue("response").jsonObject.getValue("body").jsonObject
        val row =
            JsonObject(
                mapOf(
                    "method" to JsonPrimitive(method),
                    "path" to JsonPrimitive(path),
                ),
            )
        val endpoints = body.getValue("endpoints").jsonObject
        val endpointsWithRow = JsonObject(endpoints + ("run_models" to row))
        return JsonObject(body + ("endpoints" to endpointsWithRow)).toString()
    }

    private fun response(path: String): GatewayHttpResponse {
        val content = contractsRoot.resolve(path).readText()
        val root =
            try {
                Json.parseToJsonElement(content).jsonObject
            } catch (_: Exception) {
                return GatewayHttpResponse(statusCode = 200, body = content)
            }
        val response = root.getValue("response").jsonObject
        return GatewayHttpResponse(
            statusCode = response.getValue("status").jsonPrimitive.content.toInt(),
            body = response.getValue("body").toString(),
        )
    }

    private fun sseLines(path: String): Sequence<String> = contractsRoot.resolve(path).readLines().asSequence()

    private fun assertFixtureRequest(
        request: GatewayHttpRequest,
        fixturePath: String,
        expectedPath: String? = null,
    ) {
        val root = Json.parseToJsonElement(contractsRoot.resolve(fixturePath).readText()).jsonObject
        val expected = root.getValue("request").jsonObject
        assertEquals(expected.getValue("method").jsonPrimitive.content, request.method)
        assertEquals(expectedPath ?: expected.getValue("path").jsonPrimitive.content, URI(request.url).path)
        assertEquals("Bearer test-token", request.headers["Authorization"])

        val expectedQuery = expected["query"]?.jsonObject
        val rawQuery = URI(request.url).rawQuery
        if (expectedQuery == null) {
            assertNull(rawQuery)
        } else {
            val serialized =
                expectedQuery.entries.joinToString("&") { (key, value) ->
                    "$key=${value.jsonPrimitive.content}"
                }
            assertEquals(serialized, rawQuery)
        }

        val expectedBody = expected["body"]?.jsonObject
        if (expectedBody == null) {
            assertNull(request.body)
            assertNull(request.headers["Content-Type"])
        } else {
            assertEquals("application/json", request.headers["Content-Type"])
            assertEquals(expectedBody, Json.parseToJsonElement(requireNotNull(request.body)).jsonObject)
        }
    }

    private fun captureFailure(block: suspend () -> Unit): GatewayException =
        runBlocking {
            try {
                block()
            } catch (error: GatewayException) {
                return@runBlocking error
            }
            throw AssertionError("Expected GatewayException")
        }

    private fun assertFailure(
        category: GatewayErrorCategory,
        block: suspend () -> Unit,
    ) {
        assertEquals(category, captureFailure(block).category)
    }

    private class RecordingTransport(
        responses: List<GatewayHttpResponse> = emptyList(),
        private val eventStream: GatewayEventStream? = null,
        private val failure: Exception? = null,
    ) : GatewayTransport {
        private val queuedResponses = ArrayDeque(responses)
        var eventStreamClosed = false
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            failure?.let { throw it }
            return queuedResponses.removeFirst()
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream {
            requests += request
            failure?.let { throw it }
            val stream = requireNotNull(eventStream)
            return GatewayEventStream(stream.statusCode, stream.lines) {
                eventStreamClosed = true
                stream.close()
            }
        }
    }

    private companion object {
        const val SESSION_ID = "7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70"
        const val CREATED_SESSION_ID = "b8f0b3e4-9d5b-4d31-8eb2-71c7fc5f4b26"
        const val RUN_ID = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"
    }
}
