package org.mercurio.client.feature.entry.domain

/**
 * The connectability a profile's dashboard metadata reports. It is display data only: the
 * verification request against the profile's own API endpoint remains the ground truth.
 */
enum class DashboardProfileAvailability {
    RUNNING,
    NOT_RUNNING,
    NO_API_ENDPOINT,
}
