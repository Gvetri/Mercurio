package org.mercurio.client.fixture.journey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JourneyReasoningBlockScenarioTest {
    @Test
    fun the_scenario_renders_both_previews_into_its_run_event_frames() {
        val scenario =
            JourneyScenarioParser.parse(
                File(scenariosDir, "transcript-reasoning-block.json"),
                pinnedDescriptor.provenance.value,
            )
        val script = scenario.runs.single()
        val frames =
            script.observation.mapIndexed { index, event ->
                JourneyGatewayJson.renderEvent(script, event, index).toString(Charsets.UTF_8)
            }

        assertEquals(2, frames.count { frame -> "\"event\":\"reasoning.available\"" in frame })
        assertTrue(
            "the first preview must reach the stream payload",
            frames.first().contains("\"text\":\"Checking the transcript baseline before the change.\""),
        )
        assertTrue(
            "the repeated preview must reach the stream payload",
            frames[1].contains("\"text\":\" The manifest pins every PNG.\""),
        )
        assertEquals(4, script.observation.size)
    }
}
