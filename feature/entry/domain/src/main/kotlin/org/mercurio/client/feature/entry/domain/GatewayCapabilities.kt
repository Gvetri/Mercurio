package org.mercurio.client.feature.entry.domain

/**
 * Fail-closed check of a discovered `endpoints` table against the pinned manifest.
 *
 * A required endpoint must be present with the exact pinned method and path: the
 * client's requests are hardcoded to those paths, so a name-only or method-only
 * match could accept a Gateway whose routes the client cannot call.
 */
fun GatewayCapabilities.satisfies(manifest: GatewayCapabilityManifest): Boolean =
    manifest.requiredEndpoints.all { (name, required) ->
        endpoints[name].matches(required)
    }

private fun GatewayEndpoint?.matches(required: GatewayEndpoint): Boolean =
    this != null &&
        method.equals(required.method, ignoreCase = true) &&
        path == required.path

data class GatewayCapabilities(
    val endpoints: Map<String, GatewayEndpoint>,
    val features: Map<String, Boolean> = emptyMap(),
) {
    fun supports(endpoint: String): Boolean = endpoint in endpoints

    fun supportsFeature(name: String): Boolean = features[name] == true
}

/**
 * The advertised catalog surface: the first surface, in preference order, whose row the
 * discovered table advertises with the exact method and path. A null result means the Gateway
 * offers no model catalog, never that the connection fails.
 */
fun GatewayCapabilities.modelCatalogSurface(): ModelCatalogSurface? =
    PublicBetaGatewayCapabilityManifest.modelCatalogSurfaces.firstOrNull { surface ->
        endpoints[surface.endpoint].matches(GatewayEndpoint(surface.method, surface.path))
    }

/**
 * The run-control surfaces the Gateway advertises. Each row is additive-optional: a missing
 * row never fails connection verification, it disables only the control that needs it.
 */
fun GatewayCapabilities.runControl(): RunControlAvailability =
    RunControlAvailability(
        stop = advertises(RunControlSurface.RUN_STOP),
        approval = advertises(RunControlSurface.RUN_APPROVAL),
        clarify = advertises(RunControlSurface.RUN_CLARIFY),
        steer = advertises(RunControlSurface.RUN_STEER),
        unknownResolution = advertises(RunControlSurface.RUN_UNKNOWN_RESOLUTION),
    )

private fun GatewayCapabilities.advertises(surface: RunControlSurface): Boolean =
    endpoints[surface.endpoint].matches(GatewayEndpoint(surface.method, surface.path))

/**
 * Whether the Gateway advertises the `runs_idempotency` feature row: the run-create request may
 * then carry the saved submission identity as its `Idempotency-Key`. The row is additive-optional:
 * an absent row, a row that reports no support, or a row of an unexpected shape keeps the key off
 * the wire and never changes the connection result.
 */
fun GatewayCapabilities.runsIdempotencyEnabled(): Boolean = supportsFeature(RUNS_IDEMPOTENCY_FEATURE)

const val RUNS_IDEMPOTENCY_FEATURE = "runs_idempotency"

/**
 * Whether the Gateway advertises the `tool_progress_events` feature row: its `tool.started` and
 * `tool.completed` records then carry the typed payload a tool row draws. The row is
 * additive-optional: an absent row, a row that reports no support, or a row of an unexpected
 * shape draws no row and never changes the connection result.
 */
fun GatewayCapabilities.toolProgressEventsEnabled(): Boolean = supportsFeature(TOOL_PROGRESS_EVENTS_FEATURE)

const val TOOL_PROGRESS_EVENTS_FEATURE = "tool_progress_events"

/**
 * Whether the Gateway advertises the `reasoning_streaming` feature row: its `reasoning.available`
 * records then carry the bounded preview the reasoning block draws. The row is additive-optional:
 * an absent row, a row that reports no support, or a row of an unexpected shape draws no block and
 * never changes the connection result.
 */
fun GatewayCapabilities.reasoningStreamingEnabled(): Boolean = supportsFeature(REASONING_STREAMING_FEATURE)

const val REASONING_STREAMING_FEATURE = "reasoning_streaming"
