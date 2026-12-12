package org.mercurio.client.feature.entry.domain

/**
 * Run creation request over the pinned `POST /v1/runs` contract.
 *
 * `model` and `effort` are per-Run selections from the model catalog; an unset
 * selection is omitted from the request body and never sent as null.
 *
 * `idempotencyKey` is the submission identity the app already persists before the network
 * call. A set key travels as the `Idempotency-Key` request header and never inside the body;
 * a null key sends no header, which is the pre-idempotency wire shape.
 */
data class RunCreateRequest(
    val sessionId: SessionId,
    val input: String,
    val model: String? = null,
    val effort: String? = null,
    val idempotencyKey: String? = null,
)
