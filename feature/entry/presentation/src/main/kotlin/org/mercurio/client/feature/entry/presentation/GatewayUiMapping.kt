package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.DashboardSignInResult
import org.mercurio.client.feature.entry.application.LoadDashboardProfilesResult
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LAST_VERIFIED_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun formatLastVerifiedTime(millis: Long?): String? =
    millis?.let { value ->
        Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).toLocalTime().format(LAST_VERIFIED_TIME_FORMAT)
    }

internal fun SavedGatewayConnection.toSavedGatewayUiState(activeConnectionId: ConnectionId?): SavedGatewayUiState =
    SavedGatewayUiState(
        id = id,
        profileName = profileName,
        machineLabel = machineLabel,
        apiOrigin = apiOrigin,
        isActive = id == activeConnectionId,
        lastVerifiedAtMillis = lastVerifiedAtMillis,
    )

internal fun SavedGatewayConnection.toGatewayDetailUiState(
    activeConnectionId: ConnectionId?,
    unreachable: Boolean,
): GatewayDetailUiState =
    GatewayDetailUiState(
        connectionId = id,
        profileName = profileName,
        apiOrigin = apiOrigin,
        machineLabel = machineLabel,
        credential = credential.orEmpty(),
        lastVerifiedLabel = formatLastVerifiedTime(lastVerifiedAtMillis),
        isActive = id == activeConnectionId,
        isUnreachable = unreachable,
    )

internal fun GatewayDetailUiState.afterUpdate(connection: SavedGatewayConnection): GatewayDetailUiState =
    copy(
        machineLabel = connection.machineLabel,
        credential = connection.credential.orEmpty(),
        lastVerifiedLabel = formatLastVerifiedTime(connection.lastVerifiedAtMillis),
        isEditing = false,
        isVerifying = false,
        isSaving = false,
        errorCategory = null,
        isUnreachable = false,
    )

internal fun DashboardSignInResult.toDashboardAuthUiState(): DashboardAuthUiState =
    when (this) {
        is DashboardSignInResult.SignedIn -> DashboardAuthUiState.SignedIn(profiles)
        DashboardSignInResult.Cancelled -> DashboardAuthUiState.SignedOut
        DashboardSignInResult.Failed -> DashboardAuthUiState.Failed
    }

internal fun LoadDashboardProfilesResult?.toDashboardAuthUiState(
    lastReadProfiles: List<DashboardProfile> = emptyList(),
): DashboardAuthUiState =
    when (this) {
        is LoadDashboardProfilesResult.Loaded -> DashboardAuthUiState.SignedIn(profiles)
        LoadDashboardProfilesResult.Expired -> DashboardAuthUiState.Expired(lastReadProfiles)
        LoadDashboardProfilesResult.Unavailable -> DashboardAuthUiState.SignedIn(emptyList())
        LoadDashboardProfilesResult.NotSignedIn, null -> DashboardAuthUiState.SignedOut
    }
