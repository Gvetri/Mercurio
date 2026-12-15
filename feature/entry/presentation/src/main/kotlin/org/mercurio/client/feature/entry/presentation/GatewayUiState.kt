package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode

data class SavedGatewayUiState(
    val id: ConnectionId,
    val profileName: String,
    val machineLabel: String,
    val apiOrigin: String,
    val isActive: Boolean,
    val lastVerifiedAtMillis: Long? = null,
)

data class GatewayDetailUiState(
    val connectionId: ConnectionId,
    val profileName: String,
    val apiOrigin: String,
    val machineLabel: String,
    val credential: String = "",
    val lastVerifiedLabel: String? = null,
    val isActive: Boolean = false,
    val isEditing: Boolean = false,
    val isVerifying: Boolean = false,
    val isSaving: Boolean = false,
    val errorCategory: EntryErrorCategory? = null,
    val isRemoveConfirmationOpen: Boolean = false,
    val isUnreachable: Boolean = false,
    val dashboardAuth: DashboardAuthUiState = DashboardAuthUiState.Hidden,
    val dashboardGatewayMode: DashboardGatewayMode = DashboardGatewayMode.UNKNOWN,
    val dashboardGatewayRunning: Boolean = true,
)
