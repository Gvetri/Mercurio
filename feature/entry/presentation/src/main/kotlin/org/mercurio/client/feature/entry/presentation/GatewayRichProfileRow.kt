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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

@Composable
internal fun GatewayRichProfileList(
    profiles: List<DashboardProfile>,
    discovery: GatewayDiscoveryUiState.Available,
    selectedProfile: String,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text = stringResource(R.string.gateway_discovery_profiles_header, profiles.size),
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
        color = tokens.colorScheme.onSurfaceVariant,
    )
    profiles.forEach { profile ->
        GatewayRichProfileRow(
            profile = profile,
            availability = profile.availabilityFor(discovery.gatewayMode, discovery.gatewayRunning),
            selected = profile.name == selectedProfile,
            onSelect = { onEvent(GatewayUiEvent.Discovery.DiscoveredProfileSelected(profile.name)) },
        )
    }
}

@Composable
internal fun GatewayRichProfileRow(
    profile: DashboardProfile,
    availability: DashboardProfileAvailability,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val background =
        if (selected) tokens.colorScheme.surfaceContainerHighest else tokens.colorScheme.surfaceContainerLow
    val rowModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(tokens.shapes.small).background(background)
    val rowSelection =
        if (availability.isSelectable()) {
            rowModifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
        } else {
            rowModifier
        }
    Row(
        modifier = rowSelection.padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GatewayRichProfileText(profile = profile, availability = availability, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(R.string.gateway_discovery_profile_selected, profile.name),
                tint = tokens.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun GatewayRichProfileText(
    profile: DashboardProfile,
    availability: DashboardProfileAvailability,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Text(
            text = profile.displayTitle,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSurface,
        )
        if (profile.displayTitle != profile.name) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = GatewayRichProfileSecondaryText(profile = profile, availability = availability),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurfaceVariant,
        )
        if (profile.description.isNotBlank()) {
            Text(
                text = profile.description.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GatewayRichProfileSecondaryText(
    profile: DashboardProfile,
    availability: DashboardProfileAvailability,
): String {
    val availabilityText = stringResource(availability.labelRes())
    return listOfNotNull(
        profile.modelProviderSummary.takeIf(String::isNotBlank),
        availabilityText,
    ).joinToString(" · ")
}

internal fun DashboardProfileAvailability.labelRes(): Int =
    when (this) {
        DashboardProfileAvailability.RUNNING -> R.string.gateway_profile_state_running
        DashboardProfileAvailability.NOT_RUNNING -> R.string.gateway_profile_state_not_running
        DashboardProfileAvailability.NO_API_ENDPOINT -> R.string.gateway_profile_state_no_endpoint
    }

internal fun DashboardProfileAvailability.isSelectable(): Boolean = this != DashboardProfileAvailability.NO_API_ENDPOINT

internal fun EntryUiState.freshNoEndpointProfile(): DashboardProfile? {
    val discovery = gatewayDiscovery as? GatewayDiscoveryUiState.Available
    val profiles = (dashboardAuth as? DashboardAuthUiState.SignedIn)?.profiles
    val target = profileName.trim().ifEmpty { SavedGatewayConnection.DEFAULT_PROFILE_NAME }
    if (discovery == null || profiles == null) return null
    return profiles.firstOrNull { profile ->
        profile.name == target &&
            profile.availabilityFor(discovery.gatewayMode, discovery.gatewayRunning) ==
            DashboardProfileAvailability.NO_API_ENDPOINT
    }
}
