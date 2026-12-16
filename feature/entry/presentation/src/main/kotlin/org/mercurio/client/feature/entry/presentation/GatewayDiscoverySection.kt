package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

@Composable
internal fun GatewayDiscoverySection(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val notServed = state.errorCategory == EntryErrorCategory.PROFILE_NOT_SERVED
    if (state.gatewayDiscovery == GatewayDiscoveryUiState.Idle && !notServed) return
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        DiscoveryContent(state = state, onEvent = onEvent)
        GatewayDashboardAuthSection(state = state.dashboardAuth, onEvent = onEvent, detail = false)
        if (state.freshNoEndpointProfile() != null) {
            DiscoveryNotice(
                messageRes = R.string.gateway_profile_no_endpoint_notice,
                action =
                    DiscoveryNoticeAction(
                        labelRes = R.string.gateway_discovery_choose_another,
                        descriptionRes = R.string.gateway_discovery_choose_another_description,
                        event = GatewayUiEvent.Discovery.ChooseAnotherProfileClicked,
                    ),
                onEvent = onEvent,
            )
        }
        if (notServed) {
            DiscoveryNotice(
                messageRes = R.string.gateway_discovery_profile_not_served,
                messageArg = state.profileName.ifBlank { SavedGatewayConnection.DEFAULT_PROFILE_NAME },
                action =
                    DiscoveryNoticeAction(
                        labelRes = R.string.gateway_discovery_choose_another,
                        descriptionRes = R.string.gateway_discovery_choose_another_description,
                        event = GatewayUiEvent.Discovery.ChooseAnotherProfileClicked,
                    ),
                onEvent = onEvent,
            )
        }
    }
}

@Composable
private fun DiscoveryContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    when (val discovery = state.gatewayDiscovery) {
        GatewayDiscoveryUiState.Idle -> Unit
        GatewayDiscoveryUiState.Loading -> DiscoveryLoadingContent()
        is GatewayDiscoveryUiState.Available ->
            DiscoveryAvailableContent(
                discovery = discovery,
                dashboardProfiles = state.richDashboardProfiles(),
                selectedProfile = state.profileName,
                onEvent = onEvent,
            )
        GatewayDiscoveryUiState.UngatedRefused ->
            DiscoveryNotice(
                messageRes = R.string.gateway_discovery_ungated,
                onEvent = onEvent,
            )
        GatewayDiscoveryUiState.Unavailable ->
            DiscoveryNotice(
                messageRes = R.string.gateway_discovery_unavailable,
                action =
                    DiscoveryNoticeAction(
                        labelRes = R.string.gateway_discovery_retry,
                        descriptionRes = R.string.gateway_discovery_retry_description,
                        event = GatewayUiEvent.Discovery.RetryProfileDiscoveryClicked,
                    ),
                onEvent = onEvent,
            )
    }
}

private fun EntryUiState.richDashboardProfiles(): List<DashboardProfile> =
    when (val auth = dashboardAuth) {
        is DashboardAuthUiState.SignedIn -> auth.profiles
        is DashboardAuthUiState.Expired -> auth.profiles
        DashboardAuthUiState.Hidden,
        DashboardAuthUiState.SignedOut,
        DashboardAuthUiState.WaitingForBrowser,
        DashboardAuthUiState.Failed,
        -> emptyList()
    }

@Composable
private fun DiscoveryLoadingContent() {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.gateway_discovery_loading_title),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = tokens.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.gateway_discovery_loading_progress),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
                color = tokens.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.gateway_discovery_loading_body),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiscoveryAvailableContent(
    discovery: GatewayDiscoveryUiState.Available,
    dashboardProfiles: List<DashboardProfile>,
    selectedProfile: String,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Text(
            text =
                stringResource(
                    R.string.gateway_discovery_metadata,
                    discovery.version,
                    stringResource(discovery.gatewayMode.labelRes()),
                ),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
            color = tokens.colorScheme.onSurfaceVariant,
        )
        if (dashboardProfiles.isNotEmpty()) {
            GatewayRichProfileList(
                profiles = dashboardProfiles,
                discovery = discovery,
                selectedProfile = selectedProfile,
                onEvent = onEvent,
            )
        } else if (discovery.profiles.isEmpty()) {
            DiscoveryEmptyProfiles()
        } else {
            Text(
                text = stringResource(R.string.gateway_discovery_profiles_header, discovery.profiles.size),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
                color = tokens.colorScheme.onSurfaceVariant,
            )
            discovery.profiles.forEach { profile ->
                DiscoveryProfileRow(
                    profile = profile,
                    selected = profile == selectedProfile,
                    onSelect = { onEvent(GatewayUiEvent.Discovery.DiscoveredProfileSelected(profile)) },
                )
            }
        }
    }
}

@Composable
private fun DiscoveryEmptyProfiles() {
    val tokens = LocalHermesDesignTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
        Text(
            text = stringResource(R.string.gateway_discovery_empty_title),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = tokens.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.gateway_discovery_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiscoveryProfileRow(
    profile: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val background =
        if (selected) tokens.colorScheme.surfaceContainerHighest else tokens.colorScheme.surfaceContainerLow
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(tokens.shapes.small)
                .background(background)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = profile,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(R.string.gateway_discovery_profile_selected, profile),
                tint = tokens.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun DiscoveryNotice(
    messageRes: Int,
    onEvent: (EntryUiEvent) -> Unit,
    messageArg: String? = null,
    action: DiscoveryNoticeAction? = null,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.small)
                .background(tokens.colorScheme.surfaceContainerLow)
                .padding(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Text(
            text =
                if (messageArg == null) {
                    stringResource(messageRes)
                } else {
                    stringResource(messageRes, messageArg)
                },
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        action?.let { noticeAction ->
            GatewayBracketedAction(
                label = stringResource(noticeAction.labelRes),
                description = stringResource(noticeAction.descriptionRes),
                color = tokens.colorScheme.primary,
                onClick = { onEvent(noticeAction.event) },
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

private data class DiscoveryNoticeAction(
    val labelRes: Int,
    val descriptionRes: Int,
    val event: EntryUiEvent,
)

private fun DashboardGatewayMode.labelRes(): Int =
    when (this) {
        DashboardGatewayMode.MULTIPLEX -> R.string.gateway_mode_multiplex
        DashboardGatewayMode.SINGLE -> R.string.gateway_mode_single
        DashboardGatewayMode.MULTIPLE -> R.string.gateway_mode_multiple
        DashboardGatewayMode.NONE -> R.string.gateway_mode_none
        DashboardGatewayMode.UNKNOWN -> R.string.gateway_mode_unknown
    }
