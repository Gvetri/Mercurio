package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun a_tool_completed_record_with_the_boolean_error_flag_reads_the_failure_without_a_message() {
        val event =
            parse(
                """{"event":"tool.completed","run_id":"run-1","tool":"terminal","duration":0,""" +
                    """"error":true,"tool_call_id":"toolu_1","preview":""}""",
            )

        val tool = requireNotNull(requireNotNull(event).tool)
        assertTrue(tool.isError)
        assertNull(tool.error)
        assertEquals("", tool.preview)
    }

    @Test
    fun a_tool_completed_record_with_a_false_or_absent_error_flag_reads_no_error() {
        listOf("""false""", """null""").forEach { flag ->
            val event =
                parse("""{"event":"tool.completed","run_id":"run-1","tool":"terminal","error":$flag}""")

            val tool = requireNotNull(requireNotNull(event).tool)
            assertFalse("an error flag of $flag must read as no error", tool.isError)
            assertNull(tool.error)
        }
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

    @Test
    fun a_subagent_start_record_parses_its_label_and_preview() {
        val event =
            parse(
                """{"event":"subagent.start","run_id":"run-1","goal":"Scan the parser tree.",""" +
                    """"text":"Scan the parser tree for the tool_call_id default.","model":"researcher",""" +
                    """"subagent_id":"sub-1","task_count":2,"task_index":0}""",
            )

        assertEquals(RunEventType.SUBAGENT_STARTED, requireNotNull(event).type)
        assertEquals("", event.status)
        val subagent = requireNotNull(event.subagent)
        assertEquals("researcher", subagent.label)
        assertEquals("Scan the parser tree for the tool_call_id default.", subagent.preview)
        assertEquals("sub-1", subagent.subagentId)
        assertNull(subagent.durationSeconds)
        assertNull(event.tool)
        assertNull(event.reasoning)
    }

    @Test
    fun a_subagent_record_reads_the_preview_key_the_run_stream_writes() {
        val event =
            parse(
                """{"event":"subagent.start","run_id":"run-1","preview":"Report the single word READY.",""" +
                    """"model":"hermes-agent","subagent_id":"sub-1"}""",
            )

        assertEquals(
            "Report the single word READY.",
            requireNotNull(requireNotNull(event).subagent).preview,
        )
    }

    @Test
    fun a_subagent_record_prefers_the_run_stream_preview_key_over_the_relay_text_key() {
        val event =
            parse(
                """{"event":"subagent.complete","run_id":"run-1","preview":"READY","text":"the relay spelling",""" +
                    """"model":"hermes-agent","subagent_id":"sub-1","duration_seconds":2.5}""",
            )

        assertEquals("READY", requireNotNull(requireNotNull(event).subagent).preview)
    }

    @Test
    fun a_subagent_record_with_a_blank_preview_key_falls_back_to_the_relay_text_key() {
        val event =
            parse(
                """{"event":"subagent.start","run_id":"run-1","preview":"","text":"the relay spelling"}""",
            )

        assertEquals("the relay spelling", requireNotNull(requireNotNull(event).subagent).preview)
    }

    @Test
    fun a_subagent_completion_keeps_the_child_status_off_the_run_status() {
        val event =
            parse(
                """{"event":"subagent.complete","run_id":"run-1","preview":"READY","model":"hermes-agent",""" +
                    """"subagent_id":"sub-1","duration_seconds":2.5,"status":"completed"}""",
            )

        assertEquals(RunEventType.SUBAGENT_COMPLETED, requireNotNull(event).type)
        assertEquals("", event.status)
        val subagent = requireNotNull(event.subagent)
        assertEquals(2.5, requireNotNull(subagent.durationSeconds), 0.0)
    }

    @Test
    fun a_subagent_record_without_a_label_parses_without_one() {
        val event =
            parse(
                """{"event":"subagent.start","run_id":"run-1","goal":"Scan the parser tree.",""" +
                    """"text":"Scan the parser tree for the tool_call_id default."}""",
            )

        val subagent = requireNotNull(requireNotNull(event).subagent)
        assertNull(subagent.label)
        assertNull(subagent.subagentId)
        assertEquals("Scan the parser tree for the tool_call_id default.", subagent.preview)
    }

    @Test
    fun a_subagent_complete_record_parses_its_duration() {
        val event =
            parse(
                """{"event":"subagent.complete","run_id":"run-1","text":"4 read sites, no default found",""" +
                    """"model":"researcher","subagent_id":"sub-1","duration_seconds":3.4,"status":"completed"}""",
            )

        assertEquals(RunEventType.SUBAGENT_COMPLETED, requireNotNull(event).type)
        val subagent = requireNotNull(event.subagent)
        assertEquals("4 read sites, no default found", subagent.preview)
        assertEquals(3.4, requireNotNull(subagent.durationSeconds), 0.0)
    }

    @Test
    fun a_subagent_duration_that_is_not_a_finite_number_reads_as_absent() {
        listOf("\"soon\"", "1e400", "-1").forEach { duration ->
            val event =
                parse("""{"event":"subagent.complete","run_id":"run-1","duration_seconds":$duration}""")

            assertNull(
                "duration $duration must read as absent",
                requireNotNull(requireNotNull(event).subagent).durationSeconds,
            )
        }
    }

    @Test
    fun a_subagent_record_with_no_payload_field_still_carries_its_payload() {
        listOf("subagent.start", "subagent.complete").forEach { name ->
            val event = parse("""{"event":"$name","run_id":"run-1"}""")

            val subagent = requireNotNull(requireNotNull(event).subagent) { "$name must open a row" }
            assertNull(subagent.label)
            assertNull(subagent.preview)
            assertNull(subagent.durationSeconds)
        }
    }

    @Test
    fun a_non_subagent_record_carries_no_subagent_payload() {
        val event =
            parse(
                """{"event":"message.delta","run_id":"run-1","delta":"hello","text":"preview",""" +
                    """"model":"researcher","subagent_id":"sub-1"}""",
            )

        assertNull(requireNotNull(event).subagent)
    }

    private fun parse(data: String): RunEvent? =
        GatewayJsonParser.parseRunEvent("run observation", GatewaySseFrame(data))
}
