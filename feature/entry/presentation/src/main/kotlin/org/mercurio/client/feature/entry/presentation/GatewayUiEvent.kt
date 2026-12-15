package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId

sealed interface GatewayUiEvent : EntryUiEvent {
    sealed interface Navigation : GatewayUiEvent {
        data object OpenGatewaysClicked : Navigation

        data object CloseGatewaysClicked : Navigation

        data class OpenGatewayDetailClicked(
            val connectionId: ConnectionId,
        ) : Navigation

        data object CloseGatewayDetailClicked : Navigation

        data object AddGatewayClicked : Navigation

        data object CloseGatewayAddClicked : Navigation

        data class UseGatewayClicked(
            val connectionId: ConnectionId,
        ) : Navigation
    }

    sealed interface AddForm : GatewayUiEvent {
        data class GatewayProfileChanged(
            val value: String,
        ) : AddForm

        data class GatewayMachineLabelChanged(
            val value: String,
        ) : AddForm
    }

    sealed interface Detail : GatewayUiEvent {
        data object GatewayDetailChangeValuesClicked : Detail

        data object GatewayDetailCancelEditClicked : Detail

        data class GatewayDetailMachineLabelChanged(
            val value: String,
        ) : Detail

        data class GatewayDetailCredentialChanged(
            val value: String,
        ) : Detail

        data object GatewayDetailSaveClicked : Detail

        data object GatewayDetailRemoveClicked : Detail

        data object ConfirmRemoveGatewayClicked : Detail

        data object CancelRemoveGatewayClicked : Detail
    }

    sealed interface Discovery : GatewayUiEvent {
        data object RetryProfileDiscoveryClicked : Discovery

        data class DiscoveredProfileSelected(
            val profileName: String,
        ) : Discovery

        data object ChooseAnotherProfileClicked : Discovery
    }

    sealed interface DashboardAuth : GatewayUiEvent {
        data object SignInClicked : DashboardAuth

        data object CancelSignInClicked : DashboardAuth

        data object SignOutClicked : DashboardAuth

        data object DetailSignInClicked : DashboardAuth

        data object DetailSignOutClicked : DashboardAuth
    }
}
