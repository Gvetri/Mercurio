package org.mercurio.client.feature.entry.domain

enum class GatewayErrorCategory(
    val safeMessage: String,
) {
    INVALID_ADDRESS("Invalid Gateway address. Enter one HTTPS Gateway endpoint."),
    INVALID_PROFILE_NAME("Invalid profile name. Use lowercase letters, digits, hyphens, or underscores."),
    SECURE_CONNECTION_FAILED("Secure connection failed. Check the Gateway certificate and hostname."),
    AUTHENTICATION_FAILED("Authentication failed. Check the Gateway credential."),
    PROFILE_NOT_SERVED("This profile is not served on this gateway."),
    REQUIRED_FEATURE_UNAVAILABLE("Required feature unavailable. This Gateway does not support the client contract."),
    GATEWAY_REQUEST_FAILED("Gateway request failed. Try again."),
    INVALID_RESPONSE("Gateway returned an invalid response. Try again or contact the Gateway administrator."),
    MODEL_REFUSED("Model refused. The Gateway did not accept the selected model. Choose another model."),
    EFFORT_REFUSED("Effort refused. The Gateway did not accept the selected effort. Choose another effort."),
    IDEMPOTENCY_CONFLICT(
        "Send identity conflict. The Gateway already used this send identity for another request. Try again.",
    ),
}
