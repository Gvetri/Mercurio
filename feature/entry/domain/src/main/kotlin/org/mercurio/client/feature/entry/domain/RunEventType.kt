package org.mercurio.client.feature.entry.domain

enum class RunEventType {
    STARTED,
    RUNNING,
    COMPLETING,
    MESSAGE_DELTA,
    TEXT_DELTA,
    APPROVAL_REQUEST,
    APPROVAL_RESPONDED,
    COMPLETED,
    SUCCEEDED,
    FAILED,
    INTERRUPTED,
    CANCELLED,
}
