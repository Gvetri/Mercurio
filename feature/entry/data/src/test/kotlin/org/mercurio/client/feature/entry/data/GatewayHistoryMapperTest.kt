package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayHistoryToolCall
import java.io.File

class GatewayHistoryMapperTest {
    @Test
    fun history_fixture_maps_ordered_message_fields_and_omits_unavailable_run_metadata() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {
                  "object": "list",
                  "session_id": "session-1",
                  "data": [
                    {
                      "id": "message-1",
                      "session_id": "session-1",
                      "role": "user",
                      "content": "Run this",
                      "timestamp": "2026-09-08T20:00:00Z"
                    }
                  ],
                  "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
                }
                """.trimIndent(),
            )

        val history = GatewayJsonParser.parseHistory("session history", root)
        val message = history.messages.single()

        assertEquals("session-1", history.sessionId.value)
        assertEquals("message-1", message.id)
        assertEquals("user", message.role)
        assertEquals("Run this", message.content)
        assertEquals("2026-09-08T20:00:00Z", message.timestamp)
        assertNull(message.runId)
        assertNull(message.runStatus)
        assertNull(message.runResult)
    }

    @Test
    fun populated_contract_fixture_maps_chat_content_without_inventing_run_metadata() {
        val repositoryRoot = File(requireNotNull(System.getProperty("fixture.repositoryRoot")))
        val envelope =
            GatewayJsonParser.parseObject(
                "populated Session history fixture",
                repositoryRoot.resolve("fixtures/mercurio/contracts/sessions/history-response-populated.json")
                    .readText(),
            )
        val body = envelope["response"]!!.jsonObject["body"]!!.jsonObject
        val history = GatewayJsonParser.parseHistory("populated Session history fixture", body)

        assertEquals(listOf("1", "2"), history.messages.map { it.id })
        assertEquals(listOf("user", "assistant"), history.messages.map { it.role })
        assertEquals(listOf("Run this", "Authoritative result"), history.messages.map { it.content })
        assertEquals(
            listOf("1788897540.0", "1788897600.0"),
            history.messages.map { it.timestamp },
        )
        assertEquals(listOf(null, null), history.messages.map { it.runId })
        assertEquals(listOf(null, null), history.messages.map { it.runStatus })
        assertEquals(listOf(null, null), history.messages.map { it.runResult })
    }

    @Test
    fun absent_optional_fields_remain_unavailable() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {"object":"list","session_id":"session-1","data":[{"id":"message-1","role":"user","content":"Hello"}],"pagination":{"limit":500,"offset":0,"order":"latest","returned":1}}
                """.trimIndent(),
            )

        val message = GatewayJsonParser.parseHistory("session history", root).messages.single()

        assertNull(message.runId)
        assertNull(message.runStatus)
        assertNull(message.runResult)
        assertNull(message.timestamp)
    }

    @Test
    fun a_history_message_projects_the_structured_tool_and_reasoning_fields_of_the_capture() {
        val root = GatewayJsonParser.parseObject("session history", structuredHistoryJson())

        val message = GatewayJsonParser.parseHistory("session history", root).messages.single()

        assertEquals("read_file", message.toolCalls.first().name)
        assertEquals("call-1", message.toolCalls.first().id)
        assertEquals(
            listOf(GatewayHistoryToolCall("call-1", "read_file"), GatewayHistoryToolCall("call-2", "delegate_task")),
            message.toolCalls,
        )
        assertEquals("Checked the parser.", message.reasoning)
        assertEquals("Checked the parser.", message.reasoningContent)
        assertNull(message.displayKind)
    }

    @Test
    fun a_tool_role_message_projects_the_tool_identity_the_hidden_message_carries() {
        val root = GatewayJsonParser.parseObject("session history", toolRoleHistoryJson())

        val message = GatewayJsonParser.parseHistory("session history", root).messages.single()

        assertEquals("terminal", message.toolName)
        assertEquals("call-1", message.toolCallId)
        assertEquals("exit code 0", message.content)
        assertTrue(message.toolCalls.isEmpty())
    }

    @Test
    fun a_tool_call_without_a_function_name_is_skipped_and_keeps_the_rest_of_the_history() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                toolCallsHistoryJson(
                    """
                    {"type":"function","function":{"arguments":"{}"}},
                    {"id":"call-2","function":{"name":"write_file","arguments":"{}"}},
                    {"id":"call-3","function":"not an object"}
                    """.trimIndent(),
                ),
            )

        val message = GatewayJsonParser.parseHistory("session history", root).messages.single()

        assertEquals(listOf(GatewayHistoryToolCall("call-2", "write_file")), message.toolCalls)
    }

    @Test
    fun an_unusable_tool_calls_value_keeps_the_message_and_its_reasoning() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {
                  "object": "list",
                  "session_id": "session-1",
                  "data": [
                    {
                      "id":"message-1",
                      "role":"assistant",
                      "content":"Done",
                      "tool_calls":"unusable",
                      "reasoning":"Checked the parser."
                    }
                  ],
                  "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
                }
                """.trimIndent(),
            )

        val message = GatewayJsonParser.parseHistory("session history", root).messages.single()

        assertTrue(message.toolCalls.isEmpty())
        assertEquals("Done", message.content)
        assertEquals("Checked the parser.", message.reasoning)
    }

    @Test
    fun a_reasoning_value_that_is_not_a_string_fails_the_history_read() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {
                  "object": "list",
                  "session_id": "session-1",
                  "data": [{"id":"message-1","role":"assistant","content":"Done","reasoning":[1,2]}],
                  "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
                }
                """.trimIndent(),
            )

        val error = runCatching { GatewayJsonParser.parseHistory("session history", root) }.exceptionOrNull()

        assertEquals(GatewayErrorCategory.INVALID_RESPONSE, (error as? GatewayException)?.category)
    }

    private fun structuredHistoryJson(): String =
        """
        {
          "object": "list",
          "session_id": "session-1",
          "data": [
            {
              "id": 7,
              "session_id": "session-1",
              "role": "assistant",
              "content": "Done",
              "timestamp": 1788897600.0,
              "tool_name": null,
              "tool_call_id": null,
              "tool_calls": [
                {"id":"call-1","call_id":"call-1","response_item_id":"item-1","type":"function","function":{"name":"read_file","arguments":"{\"path\":\"README.md\"}"}},
                {"id":"call-2","call_id":"call-2","response_item_id":"item-2","type":"function","function":{"name":"delegate_task","arguments":"{}"}}
              ],
              "reasoning": "Checked the parser.",
              "reasoning_content": "Checked the parser.",
              "display_kind": null
            }
          ],
          "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
        }
        """.trimIndent()

    private fun toolRoleHistoryJson(): String =
        """
        {
          "object": "list",
          "session_id": "session-1",
          "data": [
            {
              "id": "message-2",
              "session_id": "session-1",
              "role": "tool",
              "content": "exit code 0",
              "tool_name": "terminal",
              "tool_call_id": "call-1",
              "tool_calls": null
            }
          ],
          "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
        }
        """.trimIndent()

    private fun toolCallsHistoryJson(toolCalls: String): String =
        """
        {
          "object": "list",
          "session_id": "session-1",
          "data": [
            {"id":"message-1","role":"assistant","content":"Done","tool_calls":[$toolCalls]}
          ],
          "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 1}
        }
        """.trimIndent()

    @Test
    fun duplicate_message_ids_are_rejected_as_an_invalid_gateway_response() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {
                  "object": "list",
                  "session_id": "session-1",
                  "data": [
                    {"id":"message-1","role":"user","content":"First"},
                    {"id":"message-1","role":"assistant","content":"Second"}
                  ],
                  "pagination": {"limit": 500, "offset": 0, "order": "latest", "returned": 2}
                }
                """.trimIndent(),
            )

        val error = runCatching { GatewayJsonParser.parseHistory("session history", root) }.exceptionOrNull()

        assertEquals(GatewayErrorCategory.INVALID_RESPONSE, (error as? GatewayException)?.category)
    }

    @Test
    fun missing_message_id_is_rejected_as_an_invalid_gateway_response() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {"object":"list","session_id":"session-1","data":[{"role":"assistant","content":"Hello"}],"pagination":{"limit":500,"offset":0,"order":"latest","returned":1}}
                """.trimIndent(),
            )

        val error =
            requireNotNull(
                runCatching { GatewayJsonParser.parseHistory("session history", root) }
                    .exceptionOrNull() as? GatewayException,
            )
        assertEquals(GatewayErrorCategory.INVALID_RESPONSE, error.category)
    }

    @Test
    fun missing_pagination_is_rejected_as_an_invalid_gateway_response() {
        val root =
            GatewayJsonParser.parseObject(
                "session history",
                """
                {"object":"list","session_id":"session-1","data":[]}
                """.trimIndent(),
            )

        val error =
            requireNotNull(
                runCatching { GatewayJsonParser.parseHistory("session history", root) }
                    .exceptionOrNull() as? GatewayException,
            )
        assertEquals(GatewayErrorCategory.INVALID_RESPONSE, error.category)
    }
}
