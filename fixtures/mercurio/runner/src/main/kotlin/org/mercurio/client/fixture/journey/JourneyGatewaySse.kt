package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import org.mercurio.client.fixture.GatewayHttpSupport
import java.util.concurrent.atomic.AtomicInteger

internal object JourneyGatewaySse {
    internal fun streamRunEvents(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
    ) {
        val script =
            behavior.scenario.runs.firstOrNull { it.runId == runId } ?: run {
                respond(exchange, HTTP_NOT_FOUND, """{"error":"run-not-found"}""")
                return
            }
        behavior.sseOpened.computeIfAbsent(runId) { AtomicInteger() }.incrementAndGet()
        exchange.responseHeaders.add("Content-Type", "text/event-stream")
        exchange.responseHeaders.add("Cache-Control", "no-cache")
        exchange.sendResponseHeaders(HTTP_OK, 0)
        try {
            writeObservationEvents(exchange, behavior, script, runId)
        } catch (_: Exception) {
            if (script.finalizeOnDisconnect) {
                behavior.observationDelivered[runId] = true
            }
        } finally {
            behavior.sseClosed.computeIfAbsent(runId) { AtomicInteger() }.incrementAndGet()
            exchange.close()
        }
    }

    private fun writeObservationEvents(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        script: JourneyRunScript,
        runId: String,
    ) {
        val events = script.observation
        if (script.liveFraming) {
            exchange.responseBody.write(streamOpenComment)
            exchange.responseBody.flush()
        }
        events.withIndex().forEach { indexed ->
            if (writeObservationEvent(exchange, behavior, script, runId, indexed)) return
        }
        finishObservation(exchange, behavior, script, runId, events)
    }

    private fun writeObservationEvent(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        script: JourneyRunScript,
        runId: String,
        indexed: IndexedValue<JourneyRunEvent>,
    ): Boolean {
        val index = indexed.index
        val event = indexed.value
        if (!script.holdOpen && script.finalStatus != null && index == script.observation.lastIndex) {
            behavior.observationDelivered[runId] = true
        }
        script.idleGapMillis?.let { gapMillis ->
            Thread.sleep(gapMillis.toLong())
            exchange.responseBody.write(keepAliveComment)
            exchange.responseBody.flush()
        }
        exchange.responseBody.write(JourneyGatewayJson.renderEvent(script, event, index))
        exchange.responseBody.flush()
        val interruptAfter = script.interruptAfterEvents
        if (interruptAfter != null && index + 1 >= interruptAfter) {
            behavior.interruptedRunIds += runId
            exchange.close()
            return true
        }
        return false
    }

    private fun finishObservation(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        script: JourneyRunScript,
        runId: String,
        events: List<JourneyRunEvent>,
    ) {
        if (script.holdOpen) {
            writeKeepAliveEvents(exchange, behavior, runId)
            if (script.finalizeOnDisconnect) {
                behavior.observationDelivered[runId] = true
            }
        } else if (script.finalStatus != null && events.isEmpty()) {
            behavior.observationDelivered[runId] = true
        }
        if (script.liveFraming) {
            exchange.responseBody.write(streamClosedComment)
            exchange.responseBody.flush()
        }
    }

    private fun writeKeepAliveEvents(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
    ) {
        var deliveredSteers = 0
        try {
            while (true) {
                val steers = behavior.steerRequests.get()
                if (steers > deliveredSteers) {
                    deliveredSteers = steers
                    exchange.responseBody.write(steerDeliveryFrames(runId).toByteArray())
                    exchange.responseBody.flush()
                }
                exchange.responseBody.write(keepAliveComment)
                exchange.responseBody.flush()
                Thread.sleep(HOLD_OPEN_KEEPALIVE_MILLIS)
            }
        } catch (_: Exception) {
        }
    }

    /** The queued acknowledgement and the tool boundary that proves the agent read the note. */
    private fun steerDeliveryFrames(runId: String): String {
        val quoted = GatewayHttpSupport.quote(runId)
        return "data: {\"event\":\"run.steered\",\"run_id\":$quoted}\n\n" +
            "data: {\"event\":\"tool.started\",\"run_id\":$quoted,\"tool\":\"terminal\",\"preview\":\"route\"}\n\n"
    }
}

private val keepAliveComment: ByteArray = ": keep-alive\n\n".toByteArray(Charsets.UTF_8)
private val streamOpenComment: ByteArray = ": open\n\n".toByteArray(Charsets.UTF_8)
private val streamClosedComment: ByteArray = ": stream closed\n\n".toByteArray(Charsets.UTF_8)
