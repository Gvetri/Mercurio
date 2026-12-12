package org.mercurio.client.fixture.contract

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.modelCatalogSurface
import org.mercurio.client.feature.entry.domain.satisfies
import org.mercurio.client.fixture.PinnedFixtureDescriptor
import java.io.File

class ContractFixtureParserTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val descriptor: PinnedFixtureDescriptor
        get() = PinnedFixtureDescriptor.load(repositoryRoot.resolve("fixtures/mercurio/pinned-fixture.properties"))
    private val contractsRoot: File
        get() = repositoryRoot.resolve("fixtures/mercurio/contracts")

    @Test
    fun catalog_matches_all_checked_in_contract_fixture_files() {
        val actualFiles =
            contractsRoot.walkTopDown()
                .filter { it.isFile && it.extension in setOf("json", "sse") }
                .map { it.relativeTo(contractsRoot).invariantSeparatorsPath }
                .toSet()

        assertEquals(ContractFixtureCatalog.definitions.map { it.path }.toSet(), actualFiles)
    }

    @Test
    fun every_checked_in_fixture_declares_one_matching_provenance_field() {
        val otherField = if (descriptor.provenanceField == "hermes_revision") "image_digest" else "hermes_revision"

        ContractFixtureCatalog.definitions.forEach { definition ->
            val content = contractsRoot.resolve(definition.path).readText()
            val provenanceCount = ContractFixtureParser.countJsonMember(content, descriptor.provenanceField)
            val otherCount = ContractFixtureParser.countJsonMember(content, otherField)
            assertEquals("Unexpected provenance count in ${definition.path}", 1, provenanceCount)
            assertEquals("Unexpected alternate provenance in ${definition.path}", 0, otherCount)
            assertTrue(content.contains(descriptor.provenanceValue))
        }
    }

    @Test
    fun capability_fixtures_cover_required_missing_and_unknown_additive_endpoints() {
        val request = parseJson("capabilities/request.json")
        val successful = parseJson("capabilities/success.json")
        val missing = parseJson("capabilities/missing-required.json")
        val additive = parseJson("capabilities/unknown-additive.json")

        assertRequest(request, "GET", "/v1/capabilities")
        val successEndpoints = successful.requiredObject("response.body.endpoints")
        SupportedGatewayCapabilities.required.forEach { endpoint ->
            assertTrue("Missing required endpoint '$endpoint'", successEndpoints.containsKey(endpoint))
        }
        assertEquals("GET", successEndpoints.getValue("sessions").jsonObject.getValue("method").jsonPrimitive.content)
        assertEquals(
            "PATCH",
            successEndpoints.getValue("session_update").jsonObject.getValue("method").jsonPrimitive.content,
        )
        assertEquals("POST", successEndpoints.getValue("runs").jsonObject.getValue("method").jsonPrimitive.content)
        assertEquals("GET", successEndpoints.getValue("run_events").jsonObject.getValue("method").jsonPrimitive.content)

        val missingEndpoints = missing.requiredObject("response.body.endpoints")
        assertFalse(missingEndpoints.containsKey("run_events"))

        val additiveEndpoints = additive.requiredObject("response.body.endpoints")
        SupportedGatewayCapabilities.required.forEach { endpoint ->
            assertTrue(
                "Additive fixture dropped required endpoint '$endpoint'",
                additiveEndpoints.containsKey(endpoint),
            )
        }
        assertTrue(additiveEndpoints.containsKey("gateway_future_endpoint"))
        assertEquals("additive-value", additive.requiredString("future_additive_field"))
    }

    @Test
    fun the_captured_live_capabilities_advertise_the_deployed_catalog_surface_and_no_run_models_row() {
        val captured = parseJson("capabilities/captured-live.json")
        val endpoints = captured.requiredObject("response.body.endpoints")
        val advertised =
            endpoints.mapValues { (_, value) ->
                GatewayEndpoint(
                    method = value.jsonObject.getValue("method").jsonPrimitive.content,
                    path = value.jsonObject.getValue("path").jsonPrimitive.content,
                )
            }

        SupportedGatewayCapabilities.required.forEach { endpoint ->
            assertTrue("Captured payload dropped required endpoint '$endpoint'", endpoints.containsKey(endpoint))
        }
        assertFalse("The captured payload advertises the pinned forward row", endpoints.containsKey("run_models"))
        assertEquals(GatewayEndpoint("GET", "/api/model/options"), advertised["model_options"])
        assertTrue(GatewayCapabilities(advertised).satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertSame(ModelCatalogSurface.MODEL_OPTIONS, GatewayCapabilities(advertised).modelCatalogSurface())
    }

    @Test
    fun the_deployed_model_options_fixture_carries_a_provider_grouped_inventory() {
        val successful = parseJson("models/options-success.json")

        assertEquals(200, successful.requiredInt("response.status"))
        val providers = successful.requiredArray("response.body.providers")
        assertTrue(providers.isNotEmpty())
        assertEquals("step-5-preview", successful.requiredString("response.body.model"))
        val authenticated =
            providers.map { it.jsonObject }.filter { provider ->
                provider.getValue("authenticated").jsonPrimitive.content.toBooleanStrict()
            }
        assertTrue(authenticated.isNotEmpty())
        assertTrue(
            authenticated.any { provider ->
                provider.getValue("models").jsonArray.isNotEmpty() &&
                    provider.getValue("slug").jsonPrimitive.content.isNotBlank()
            },
        )
    }

    @Test
    fun connection_fixtures_cover_authenticated_and_rejected_outcomes() {
        val authenticated = parseJson("connection/authenticated.json")
        val rejected = parseJson("connection/authentication-failed.json")

        assertEquals(200, authenticated.requiredInt("response.status"))
        assertTrue(authenticated.requiredBoolean("response.body.authenticated"))
        assertEquals(401, rejected.requiredInt("response.status"))
        assertFalse(rejected.requiredBoolean("response.body.authenticated"))
        assertEquals("authentication_failed", rejected.requiredString("response.body.error.code"))
    }

    @Test
    fun model_catalog_fixtures_cover_request_success_and_additive_tolerance() {
        val request = parseJson("models/request.json")
        val successful = parseJson("models/success.json")
        val additive = parseJson("models/unknown-additive.json")

        assertRequest(request, "GET", "/api/models")
        assertEquals(200, successful.requiredInt("response.status"))
        assertEquals("hermes.api_server.run_models", successful.requiredString("response.body.object"))
        assertEquals("deepseek-v4-flash", successful.requiredNullableString("response.body.default_model"))
        assertModelCatalogEntries(successful)
        assertFalse(
            successful.root.getValue("response").jsonObject
                .getValue("body").jsonObject.containsKey("run_models"),
        )

        assertEquals(200, additive.requiredInt("response.status"))
        assertEquals("hermes.api_server.run_models", additive.requiredString("response.body.object"))
        assertTrue(additive.requiredArray("response.body.models").isNotEmpty())
        assertEquals("additive-value", additive.requiredString("future_additive_field"))
        val additiveBody = additive.requiredObject("response.body")
        assertTrue(additiveBody.containsKey("future_body_field"))
        assertTrue(additiveBody.getValue("models").jsonArray[0].jsonObject.containsKey("future_entry_field"))
    }

    private fun assertModelCatalogEntries(successful: ContractJsonFixture) {
        val models = successful.requiredArray("response.body.models")
        assertEquals(2, models.size)
        val withEffort = models[0].jsonObject
        assertEquals("deepseek-v4-flash", withEffort.getValue("id").jsonPrimitive.content)
        assertEquals("DeepSeek V4 Flash", withEffort.getValue("display_name").jsonPrimitive.content)
        assertEquals("opencode-go", withEffort.getValue("provider").jsonPrimitive.content)
        val effort = withEffort.getValue("effort").jsonObject
        assertEquals(
            listOf("low", "medium", "high"),
            effort.getValue("supported").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("medium", effort.getValue("default").jsonPrimitive.content)

        val withoutEffort = models[1].jsonObject
        assertFalse(withoutEffort.containsKey("effort"))
        assertEquals("hermes-agent", withoutEffort.getValue("id").jsonPrimitive.content)
        assertTrue(withoutEffort.containsKey("provider"))
        assertTrue(withoutEffort.getValue("provider") is JsonNull)
    }

    @Test
    fun model_catalog_missing_required_field_has_a_safe_failure_category() {
        val fixture = parseJson("models/missing-required.json")

        assertFailure(ContractFixtureFailureCategory.MISSING_REQUIRED_FIELD) {
            fixture.requiredArray("response.body.models")
        }
    }

    @Test
    fun model_catalog_missing_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("models/success.json").readText()
                .replace("\"hermes_revision\": \"$PROVENANCE\",\n", "")

        assertFailure(ContractFixtureFailureCategory.MISSING_PROVENANCE) {
            ContractFixtureParser.parseJson("missing-model-catalog-provenance.json", content, descriptor)
        }
    }

    @Test
    fun model_catalog_duplicate_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("models/success.json").readText().replace(
                "\"hermes_revision\": \"$PROVENANCE\",",
                "\"hermes_revision\": \"$PROVENANCE\",\n  \"hermes_revision\": \"$PROVENANCE\",",
            )

        assertFailure(ContractFixtureFailureCategory.DUPLICATE_PROVENANCE) {
            ContractFixtureParser.parseJson("duplicate-model-catalog-provenance.json", content, descriptor)
        }
    }

    @Test
    fun session_fixtures_cover_pagination_and_all_supported_mutations() {
        val listRequest = parseJson("sessions/list-request.json")
        val firstPage = parseJson("sessions/list-response-page-1.json")
        val secondPage = parseJson("sessions/list-response-page-2.json")
        val createRequest = parseJson("sessions/create-request.json")
        val createResponse = parseJson("sessions/create-response.json")
        val openRequest = parseJson("sessions/open-request.json")
        val openResponse = parseJson("sessions/open-response.json")
        val historyRequest = parseJson("sessions/history-request.json")
        val historyResponse = parseJson("sessions/history-response.json")
        val populatedHistoryResponse = parseJson("sessions/history-response-populated.json")
        val renameRequest = parseJson("sessions/rename-request.json")
        val renameResponse = parseJson("sessions/rename-response.json")
        val deleteRequest = parseJson("sessions/delete-request.json")
        val deleteResponse = parseJson("sessions/delete-response.json")
        val pinRequest = parseJson("sessions/pin-request.json")
        val pinResponse = parseJson("sessions/pin-response.json")
        val unpinRequest = parseJson("sessions/unpin-request.json")
        val unpinResponse = parseJson("sessions/unpin-response.json")

        assertSessionListFixtures(listRequest, firstPage, secondPage)
        assertSessionCreateFixtures(createRequest, createResponse)
        assertSessionOpenAndHistoryFixtures(
            openRequest,
            openResponse,
            historyRequest,
            historyResponse,
            populatedHistoryResponse,
        )
        assertSessionRenameFixtures(renameRequest, renameResponse)
        assertSessionDeleteFixtures(deleteRequest, deleteResponse)
        assertSessionPinFixtures(pinRequest, pinResponse, unpinRequest, unpinResponse)
    }

    private fun assertSessionListFixtures(
        listRequest: ContractJsonFixture,
        firstPage: ContractJsonFixture,
        secondPage: ContractJsonFixture,
    ) {
        assertRequest(listRequest, "GET", "/api/sessions")
        assertEquals(20, listRequest.requiredInt("request.query.limit"))
        assertEquals(0, listRequest.requiredInt("request.query.offset"))
        assertFalse(listRequest.root.getValue("request").jsonObject.getValue("query").jsonObject.containsKey("cursor"))
        assertFalse(listRequest.root.getValue("request").jsonObject.getValue("query").jsonObject.containsKey("search"))

        assertEquals(200, firstPage.requiredInt("response.status"))
        assertEquals("list", firstPage.requiredString("response.body.object"))
        assertEquals(1, firstPage.requiredArray("response.body.data").size)
        assertEquals(20, firstPage.requiredInt("response.body.limit"))
        assertEquals(0, firstPage.requiredInt("response.body.offset"))
        assertTrue(firstPage.requiredBoolean("response.body.has_more"))
        assertEquals(200, secondPage.requiredInt("response.status"))
        assertEquals(0, secondPage.requiredArray("response.body.data").size)
        assertEquals(20, secondPage.requiredInt("response.body.offset"))
        assertFalse(secondPage.requiredBoolean("response.body.has_more"))
    }

    private fun assertSessionCreateFixtures(
        createRequest: ContractJsonFixture,
        createResponse: ContractJsonFixture,
    ) {
        assertRequest(createRequest, "POST", "/api/sessions")
        assertEquals(null, createRequest.requiredNullableString("request.body.title"))
        assertEquals(201, createResponse.requiredInt("response.status"))
        assertEquals("hermes.session", createResponse.requiredString("response.body.object"))
        assertEquals(CREATED_SESSION_ID, createResponse.requiredString("response.body.session.id"))
    }

    private fun assertSessionOpenAndHistoryFixtures(
        openRequest: ContractJsonFixture,
        openResponse: ContractJsonFixture,
        historyRequest: ContractJsonFixture,
        historyResponse: ContractJsonFixture,
        populatedHistoryResponse: ContractJsonFixture,
    ) {
        assertRequest(openRequest, "GET", "/api/sessions/$SESSION_ID")
        assertEquals(200, openResponse.requiredInt("response.status"))
        assertEquals(SESSION_ID, openResponse.requiredString("response.body.session.id"))
        assertRequest(historyRequest, "GET", "/api/sessions/$SESSION_ID/messages")
        assertEquals(200, historyResponse.requiredInt("response.status"))
        assertEquals("list", historyResponse.requiredString("response.body.object"))
        assertEquals(SESSION_ID, historyResponse.requiredString("response.body.session_id"))
        assertEquals(0, historyResponse.requiredArray("response.body.data").size)
        assertEquals(0, historyResponse.requiredInt("response.body.pagination.returned"))
        val populatedMessages =
            populatedHistoryResponse.root["response"]!!.jsonObject["body"]!!.jsonObject["data"]!!.jsonArray
        assertEquals(2, populatedMessages.size)
        val firstMessage = populatedMessages[0].jsonObject
        assertEquals("1", firstMessage["id"]!!.jsonPrimitive.content)
        assertFalse(firstMessage["id"]!!.jsonPrimitive.isString)
        assertEquals("user", firstMessage["role"]!!.jsonPrimitive.content)
        assertEquals("Run this", firstMessage["content"]!!.jsonPrimitive.content)
        assertEquals("1788897540.0", firstMessage["timestamp"]!!.jsonPrimitive.content)
        assertFalse(firstMessage["timestamp"]!!.jsonPrimitive.isString)
        assertFalse(firstMessage.containsKey("run_id"))
        assertFalse(firstMessage.containsKey("run_status"))
        assertFalse(firstMessage.containsKey("run_result"))
        assertEquals("assistant", populatedMessages[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Authoritative result", populatedMessages[1].jsonObject["content"]!!.jsonPrimitive.content)
    }

    private fun assertSessionRenameFixtures(
        renameRequest: ContractJsonFixture,
        renameResponse: ContractJsonFixture,
    ) {
        assertRequest(renameRequest, "PATCH", "/api/sessions/$SESSION_ID")
        assertEquals("Renamed session", renameRequest.requiredString("request.body.title"))
        assertEquals(200, renameResponse.requiredInt("response.status"))
        assertEquals(SESSION_ID, renameResponse.requiredString("response.body.session.id"))
    }

    private fun assertSessionDeleteFixtures(
        deleteRequest: ContractJsonFixture,
        deleteResponse: ContractJsonFixture,
    ) {
        assertRequest(deleteRequest, "DELETE", "/api/sessions/$SESSION_ID")
        assertEquals(200, deleteResponse.requiredInt("response.status"))
        assertEquals("hermes.session.deleted", deleteResponse.requiredString("response.body.object"))
        assertEquals(SESSION_ID, deleteResponse.requiredString("response.body.id"))
        assertTrue(deleteResponse.requiredBoolean("response.body.deleted"))
    }

    private fun assertSessionPinFixtures(
        pinRequest: ContractJsonFixture,
        pinResponse: ContractJsonFixture,
        unpinRequest: ContractJsonFixture,
        unpinResponse: ContractJsonFixture,
    ) {
        assertRequest(pinRequest, "PATCH", "/api/sessions/$SESSION_ID")
        assertTrue(pinRequest.requiredBoolean("request.body.pinned"))
        assertEquals(200, pinResponse.requiredInt("response.status"))
        assertTrue(pinResponse.requiredBoolean("response.body.session.pinned"))

        assertRequest(unpinRequest, "PATCH", "/api/sessions/$SESSION_ID")
        assertFalse(unpinRequest.requiredBoolean("request.body.pinned"))
        assertEquals(200, unpinResponse.requiredInt("response.status"))
        assertFalse(unpinResponse.requiredBoolean("response.body.session.pinned"))
    }

    @Test
    fun run_fixtures_cover_creation_and_status_with_immutable_ids() {
        val createRequest = parseJson("runs/create-request.json")
        val createResponse = parseJson("runs/create-response.json")
        val statusRequest = parseJson("runs/status-request.json")
        val statusResponse = parseJson("runs/status-response.json")

        assertRequest(createRequest, "POST", "/v1/runs")
        assertEquals("", createRequest.requiredString("request.body.input"))
        assertEquals(SESSION_ID, createRequest.requiredString("request.body.session_id"))
        assertEquals(202, createResponse.requiredInt("response.status"))
        assertEquals(RUN_ID, createResponse.requiredString("response.body.run_id"))
        assertEquals("started", createResponse.requiredString("response.body.status"))
        assertFalse(
            createResponse.root.getValue("response").jsonObject
                .getValue("body").jsonObject.containsKey("session_id"),
        )
        assertRequest(statusRequest, "GET", "/v1/runs/$RUN_ID")
        assertEquals(200, statusResponse.requiredInt("response.status"))
        assertEquals("hermes.run", statusResponse.requiredString("response.body.object"))
        assertEquals(RUN_ID, statusResponse.requiredString("response.body.run_id"))
        assertEquals(SESSION_ID, statusResponse.requiredString("response.body.session_id"))
        assertEquals("completed", statusResponse.requiredString("response.body.status"))
    }

    @Test
    fun reliable_send_and_unknown_resolution_fixtures_pin_the_exact_wire_contract() {
        val first = parseJson("runs/create-response.json")
        val replay = parseJson("runs/create-response-replayed.json")
        val conflict = parseJson("runs/create-response-conflict.json")
        val status = parseJson("runs/status-with-ids-response.json")
        val unknownStatus = parseJson("runs/status-unknown-response.json")
        val resolutionRequest = parseJson("runs/resolve-unknown-request.json")
        val recovered = parseJson("runs/resolve-unknown-recovered-response.json")
        val closed = parseJson("runs/resolve-unknown-closed-response.json")
        val refusal = parseJson("runs/resolve-unknown-refusal-response.json")

        assertRequest(replay, "POST", "/v1/runs")
        val idempotencyKey = replay.requiredString("request.headers.Idempotency-Key")
        assertTrue("The pinned key must hold 1 to 255 characters", idempotencyKey.length in 1..255)
        assertTrue("The pinned key must be visible ASCII", idempotencyKey.all { it.code in 33..126 })
        assertEquals(202, replay.requiredInt("response.status"))
        assertEquals(first.requiredString("response.body.run_id"), replay.requiredString("response.body.run_id"))
        assertTrue(replay.requiredBoolean("response.body.replayed"))
        assertEquals("true", replay.requiredString("response.headers.Idempotency-Replayed"))
        assertEquals(
            setOf("run_id", "status", "replayed"),
            replay.requiredObject("response.body").keys,
        )

        assertEquals(409, conflict.requiredInt("response.status"))
        assertEquals("idempotency_key_conflict", conflict.requiredString("response.body.error.code"))

        assertEquals(200, status.requiredInt("response.status"))
        val admissionId = status.requiredString("response.body.admission_id")
        assertEquals(admissionId, unknownStatus.requiredString("response.body.admission_id"))
        assertEquals(3, status.requiredInt("response.body.execution_generation"))
        assertEquals(7, unknownStatus.requiredInt("response.body.execution_generation"))

        assertRequest(resolutionRequest, "POST", "/v1/runs/$RUN_ID/resolve-unknown")
        assertEquals(
            setOf("admission_id", "execution_generation"),
            resolutionRequest.requiredObject("request.body").keys,
        )
        assertEquals(admissionId, resolutionRequest.requiredString("request.body.admission_id"))
        assertEquals(7, resolutionRequest.requiredInt("request.body.execution_generation"))

        assertResolutionReceipt(recovered, admissionId, "completed")
        assertResolutionReceipt(closed, admissionId, "interrupted")
        assertEquals(409, refusal.requiredInt("response.status"))
        assertEquals("stale_generation", refusal.requiredString("response.body.error.code"))
    }

    private fun assertResolutionReceipt(
        fixture: ContractJsonFixture,
        admissionId: String,
        outcome: String,
    ) {
        assertEquals(200, fixture.requiredInt("response.status"))
        assertEquals(RUN_ID, fixture.requiredString("response.body.run_id"))
        assertEquals(admissionId, fixture.requiredString("response.body.admission_id"))
        assertEquals("terminal", fixture.requiredString("response.body.status"))
        assertEquals(outcome, fixture.requiredString("response.body.outcome"))
        assertEquals(7, fixture.requiredInt("response.body.execution_generation"))
    }

    @Test
    fun sse_fixture_preserves_supported_events_and_allows_unknown_event_types() {
        val fixture = parseSse("runs/observation.sse")

        assertEquals(
            listOf("fixture.metadata", "tool.started", "message.delta", "run.completed"),
            fixture.events.map { it.eventType },
        )
        assertEquals(RUN_ID, fixture.events[1].requiredString("run_id"))
        assertEquals("terminal", fixture.events[1].requiredString("tool"))
        assertEquals("Hello", fixture.events[2].requiredString("delta"))
        assertEquals(RUN_ID, fixture.events[3].requiredString("run_id"))
        assertEquals(descriptor.provenanceValue, fixture.provenanceValue)
    }

    @Test
    fun malformed_json_is_reported_as_invalid_json() {
        assertFailure(ContractFixtureFailureCategory.INVALID_JSON) {
            parseJson("malformed/invalid-json.json")
        }
    }

    @Test
    fun missing_required_json_field_has_a_safe_failure_category() {
        val fixture = parseJson("malformed/missing-required-field.json")

        assertFailure(ContractFixtureFailureCategory.MISSING_REQUIRED_FIELD) {
            fixture.requiredArray("response.body.data")
        }
    }

    @Test
    fun invalid_required_json_field_type_has_a_safe_failure_category() {
        val fixture = parseJson("malformed/invalid-required-field-type.json")

        assertFailure(ContractFixtureFailureCategory.INVALID_REQUIRED_FIELD_TYPE) {
            fixture.requiredArray("response.body.data")
        }
    }

    @Test
    fun invalid_sse_framing_has_a_safe_failure_category() {
        assertFailure(ContractFixtureFailureCategory.INVALID_SSE_FRAMING) {
            parseSse("malformed/invalid-sse-framing.sse")
        }
    }

    @Test
    fun missing_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("capabilities/success.json").readText()
                .replace("\"hermes_revision\": \"$PROVENANCE\",\n", "")

        assertFailure(ContractFixtureFailureCategory.MISSING_PROVENANCE) {
            ContractFixtureParser.parseJson("missing-provenance.json", content, descriptor)
        }
    }

    @Test
    fun duplicate_provenance_is_rejected() {
        val content =
            """
            {
              "hermes_revision": "$PROVENANCE",
              "hermes_revision": "$PROVENANCE",
              "response": {"status": 200, "body": {"endpoints": {}}}
            }
            """.trimIndent()

        assertFailure(ContractFixtureFailureCategory.DUPLICATE_PROVENANCE) {
            ContractFixtureParser.parseJson("duplicate-provenance.json", content, descriptor)
        }
    }

    @Test
    fun escaped_provenance_name_is_decoded_for_json() {
        val escapedField = "hermes" + "\\" + "u005frevision"
        val content =
            contractsRoot.resolve("capabilities/success.json").readText()
                .replace("hermes_revision", escapedField)

        val fixture = ContractFixtureParser.parseJson("escaped-provenance.json", content, descriptor)

        assertEquals(PROVENANCE, fixture.provenanceValue)
    }

    @Test
    fun escaped_duplicate_provenance_name_is_rejected_for_json() {
        val escapedField = "hermes" + "\\" + "u005frevision"
        val content =
            """
            {
              "hermes_revision": "$PROVENANCE",
              "$escapedField": "$PROVENANCE",
              "response": {"status": 200, "body": {"endpoints": {}}}
            }
            """.trimIndent()

        assertFailure(ContractFixtureFailureCategory.DUPLICATE_PROVENANCE) {
            ContractFixtureParser.parseJson("escaped-duplicate-provenance.json", content, descriptor)
        }
    }

    @Test
    fun escaped_provenance_name_is_decoded_for_sse() {
        val escapedField = "hermes" + "\\" + "u005frevision"
        val content =
            contractsRoot.resolve("runs/observation.sse").readText()
                .replace("hermes_revision", escapedField)

        val fixture = ContractFixtureParser.parseSse("escaped-provenance.sse", content, descriptor)

        assertEquals(PROVENANCE, fixture.provenanceValue)
    }

    @Test
    fun escaped_duplicate_provenance_name_is_rejected_for_sse() {
        val escapedField = "hermes" + "\\" + "u005frevision"
        val original = "\"hermes_revision\":\"$PROVENANCE\""
        val duplicate = "$original,\"$escapedField\":\"$PROVENANCE\""
        val content = contractsRoot.resolve("runs/observation.sse").readText().replace(original, duplicate)

        assertFailure(ContractFixtureFailureCategory.DUPLICATE_PROVENANCE) {
            ContractFixtureParser.parseSse("escaped-duplicate-provenance.sse", content, descriptor)
        }
    }

    @Test
    fun mismatched_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("capabilities/success.json").readText()
                .replace(PROVENANCE, "0".repeat(40))

        assertFailure(ContractFixtureFailureCategory.INVALID_PROVENANCE) {
            ContractFixtureParser.parseJson("mismatched-provenance.json", content, descriptor)
        }
    }

    @Test
    fun alternate_provenance_field_is_rejected() {
        val content =
            contractsRoot.resolve("capabilities/success.json").readText().replace(
                "\"hermes_revision\": \"$PROVENANCE\",\n",
                "\"image_digest\": \"sha256:${"0".repeat(64)}\",\n",
            )

        assertFailure(ContractFixtureFailureCategory.INVALID_PROVENANCE) {
            ContractFixtureParser.parseJson("alternate-provenance.json", content, descriptor)
        }
    }

    @Test
    fun missing_sse_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("runs/observation.sse").readText()
                .replace("\"hermes_revision\":\"$PROVENANCE\",", "")

        assertFailure(ContractFixtureFailureCategory.MISSING_PROVENANCE) {
            ContractFixtureParser.parseSse("missing-sse-provenance.sse", content, descriptor)
        }
    }

    @Test
    fun duplicate_sse_provenance_is_rejected() {
        val content =
            contractsRoot.resolve("runs/observation.sse").readText()
                .replace(
                    "\"hermes_revision\":\"$PROVENANCE\"",
                    "\"hermes_revision\":\"$PROVENANCE\",\"hermes_revision\":\"$PROVENANCE\"",
                )

        assertFailure(ContractFixtureFailureCategory.DUPLICATE_PROVENANCE) {
            ContractFixtureParser.parseSse("duplicate-sse-provenance.sse", content, descriptor)
        }
    }

    @Test
    fun streaming_fixture_covers_incremental_deltas_and_a_terminal_event() {
        val fixture = parseSse("runs/observation-streaming.sse")

        assertEquals(
            listOf(
                "fixture.metadata",
                "message.delta",
                "message.delta",
                "run.completed",
            ),
            fixture.events.map { it.eventType },
        )
        assertEquals(
            listOf("Hello", " world"),
            fixture.events.filter { it.eventType == "message.delta" }.map { it.requiredString("delta") },
        )
        assertEquals(descriptor.provenanceValue, fixture.provenanceValue)
    }

    @Test
    fun interrupted_fixture_has_no_false_terminal_event() {
        val fixture = parseSse("runs/observation-interrupted.sse")

        assertEquals("message.delta", fixture.events.last().eventType)
        assertTrue(
            fixture.events.none {
                it.eventType == "run.completed" || it.eventType == "run.failed" || it.eventType == "run.cancelled"
            },
        )
    }

    private fun parseJson(path: String): ContractJsonFixture =
        ContractFixtureParser.parseJson(path, contractsRoot.resolve(path).readText(), descriptor)

    private fun parseSse(path: String): ContractSseFixture =
        ContractFixtureParser.parseSse(path, contractsRoot.resolve(path).readText(), descriptor)

    private fun assertRequest(
        fixture: ContractJsonFixture,
        method: String,
        path: String,
    ) {
        assertEquals(method, fixture.requiredString("request.method"))
        assertEquals(path, fixture.requiredString("request.path"))
    }

    private fun assertFailure(
        category: ContractFixtureFailureCategory,
        block: () -> Unit,
    ) {
        try {
            block()
            fail("Expected $category")
        } catch (error: ContractFixtureException) {
            assertEquals(category, error.category)
            assertNotNull(error.message)
        }
    }

    private companion object {
        const val PROVENANCE = "d9833c5615b80e199a174cd67d90ab430695a972"
        const val SESSION_ID = "7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70"
        const val CREATED_SESSION_ID = "b8f0b3e4-9d5b-4d31-8eb2-71c7fc5f4b26"
        const val RUN_ID = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"
    }
}
