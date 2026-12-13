package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType

class GatewayRunEventPayloadTest {
    @Test
    fun a_tool_started_record_with_its_call_id_parses_into_its_payload() {
        val event =
            parse(
                """{"event":"tool.started","run_id":"run-1","tool":"grep",""" +
                    """"preview":"rg -n tool_call_id","tool_call_id":"call-1"}""",
            )

        assertEquals(RunEventType.TOOL_STARTED, requireNotNull(event).type)
        val tool = requireNotNull(event.tool)
        assertEquals("grep", tool.tool)
        assertEquals("rg -n tool_call_id", tool.preview)
        assertEquals("call-1", tool.toolCallId)
        assertNull(tool.durationSeconds)
        assertNull(tool.error)
    }

    @Test
    fun a_tool_started_record_without_a_call_id_parses_without_one() {
        val event =
            parse(
                """{"event":"tool.started","run_id":"run-1","tool":"shell","preview":"ls"}""",
            )

        val tool = requireNotNull(requireNotNull(event).tool)
        assertEquals("shell", tool.tool)
        assertEquals("ls", tool.preview)
        assertNull(tool.toolCallId)
    }

    @Test
    fun a_tool_completed_record_parses_its_duration_error_and_preview() {
        val event =
            parse(
                """{"event":"tool.completed","run_id":"run-1","tool":"web_fetch","duration":0.9,""" +
                    """"error":"Fetch failed: the host answered 502.",""" +
                    """"preview":"Fetch failed: the host answered 502.","tool_call_id":"call-2"}""",
            )

        assertEquals(RunEventType.TOOL_COMPLETED, requireNotNull(event).type)
        assertEquals("running", event.status)
        val tool = requireNotNull(event.tool)
        assertEquals("web_fetch", tool.tool)
        assertEquals(0.9, requireNotNull(tool.durationSeconds), 0.0)
        assertEquals("Fetch failed: the host answered 502.", tool.error)
        assertEquals("Fetch failed: the host answered 502.", tool.preview)
        assertEquals("call-2", tool.toolCallId)
    }

    @Test
    fun a_tool_completed_record_with_only_a_duration_reads_every_optional_field_as_absent() {
        val event = parse("""{"event":"tool.completed","run_id":"run-1","tool":"grep","duration":"0.4"}""")

        val tool = requireNotNull(requireNotNull(event).tool)
        assertEquals(0.4, requireNotNull(tool.durationSeconds), 0.0)
        assertNull(tool.preview)
        assertNull(tool.error)
        assertNull(tool.toolCallId)
    }

    @Test
    fun a_tool_record_without_a_tool_name_keeps_the_run_alive_and_carries_no_payload() {
        listOf("tool.started", "tool.completed").forEach { name ->
            val event = parse("""{"event":"$name","run_id":"run-1","preview":"nameless"}""")

            assertNotNull(event)
            assertNull("$name must carry no payload", requireNotNull(event).tool)
            assertEquals("running", requireNotNull(event).status)
        }
    }

    @Test
    fun a_non_tool_record_carries_no_payload() {
        val event =
            parse(
                """{"event":"message.delta","run_id":"run-1","delta":"hello","tool":"grep","tool_call_id":"x"}""",
            )

        assertNull(requireNotNull(event).tool)
    }

    @Test
    fun a_duration_that_is_not_a_finite_number_reads_as_absent() {
        listOf("\"soon\"", "1e400", "-1").forEach { duration ->
            val event = parse("""{"event":"tool.completed","run_id":"run-1","tool":"grep","duration":$duration}""")

            assertNull(
                "duration $duration must read as absent",
                requireNotNull(requireNotNull(event).tool).durationSeconds,
            )
        }
    }

    @Test
    fun a_reasoning_record_parses_its_text_into_its_payload() {
        val event = parse("""{"event":"reasoning.available","run_id":"run-1","text":"thinking it through"}""")

        assertEquals(RunEventType.REASONING_AVAILABLE, requireNotNull(event).type)
        assertEquals("thinking it through", requireNotNull(event.reasoning).text)
        assertNull(event.tool)
        assertEquals("running", event.status)
    }

    @Test
    fun a_reasoning_record_without_a_usable_text_keeps_the_run_alive_and_carries_no_payload() {
        val records =
            listOf(
                """{"event":"reasoning.available","run_id":"run-1"}""",
                """{"event":"reasoning.available","run_id":"run-1","text":42}""",
                """{"event":"reasoning.available","run_id":"run-1","text":""}""",
                """{"event":"reasoning.available","run_id":"run-1","text":"   "}""",
            )
        records.forEach { record ->
            val event = parse(record)

            assertNotNull(event)
            assertNull("a reasoning record $record must carry no payload", requireNotNull(event).reasoning)
            assertEquals("running", requireNotNull(event).status)
        }
    }

    @Test
    fun a_non_reasoning_record_carries_no_reasoning_payload() {
        val event =
            parse(
                """{"event":"message.delta","run_id":"run-1","delta":"hello","text":"thinking"}""",
            )

        assertNull(requireNotNull(event).reasoning)
    }

    private fun parse(data: String): RunEvent? =
        GatewayJsonParser.parseRunEvent("run observation", GatewaySseFrame(data))
}
