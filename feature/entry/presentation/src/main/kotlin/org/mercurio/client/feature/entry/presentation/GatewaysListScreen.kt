package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

@Composable
internal fun GatewaysListContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier.fillMaxSize().padding(tokens.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        GatewaysTopBar(onEvent = onEvent)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(tokens.shapes.large)
                    .background(tokens.colorScheme.surface)
                    .padding(tokens.spacing.m),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (state.savedGateways.isEmpty()) {
                GatewaysEmptyState(onEvent = onEvent, modifier = Modifier.weight(1f))
            } else {
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                ) {
                    state.savedGateways.forEach { gateway ->
                        GatewayListRow(
                            gateway = gateway,
                            activeUnreachable = gateway.isActive && state.errorCategory != null,
                            onEvent = onEvent,
                        )
                    }
                }
                GatewaysAddAction(onEvent = onEvent)
            }
        }
    }
}

@Composable
private fun GatewaysTopBar(onEvent: (EntryUiEvent) -> Unit) {
    val tokens = LocalHermesDesignTokens.current
    val spacing = tokens.spacing
    val backDescription = stringResource(R.string.gateway_back)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.xxxl)
                .clip(tokens.shapes.large)
                .background(tokens.colorScheme.surface)
                .padding(horizontal = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(spacing.xxxl)
                    .clip(tokens.shapes.small)
                    .clickable(role = Role.Button) { onEvent(GatewayUiEvent.Navigation.CloseGatewaysClicked) }
                    .semantics { contentDescription = backDescription },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chat_back),
                contentDescription = null,
                tint = tokens.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.gateways_title),
            style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.06.em),
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(start = spacing.s).semantics { heading() },
        )
    }
}

@Composable
private fun GatewayListRow(
    gateway: SavedGatewayUiState,
    activeUnreachable: Boolean,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val active = gateway.isActive
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = SETTINGS_ROW_HEIGHT)
                .clip(tokens.shapes.small)
                .background(if (active) tokens.colorScheme.secondaryContainer else Color.Transparent)
                .clickable(role = Role.Button) {
                    onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(gateway.id))
                }
                .padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GatewayActiveDot(active = active)
        Column(modifier = Modifier.weight(1f).padding(start = tokens.spacing.s)) {
            Text(
                text = gateway.profileName,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    if (activeUnreachable) {
                        stringResource(R.string.gateways_row_unreachable, gateway.machineLabel)
                    } else {
                        gateway.machineLabel
                    },
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            GatewayActiveMark()
        } else {
            GatewayBracketedAction(
                label = stringResource(R.string.gateways_use_action),
                description = stringResource(R.string.gateways_use_description, gateway.profileName),
                color = tokens.colorScheme.primary,
                onClick = { onEvent(GatewayUiEvent.Navigation.UseGatewayClicked(gateway.id)) },
            )
        }
    }
}

@Composable
private fun GatewayActiveDot(active: Boolean) {
    val tokens = LocalHermesDesignTokens.current
    Box(
        modifier =
            Modifier
                .size(12.dp)
                .clip(HermesFullShape)
                .background(if (active) tokens.colorScheme.primary else Color.Transparent),
    )
}

@Composable
private fun GatewayActiveMark() {
    val tokens = LocalHermesDesignTokens.current
    val activeDescription = stringResource(R.string.gateways_active_description)
    Text(
        text = stringResource(R.string.gateways_active_mark),
        style = MaterialTheme.typography.labelLarge,
        color = tokens.colorScheme.primary,
        modifier = Modifier.semantics { contentDescription = activeDescription },
    )
}

@Composable
private fun GatewaysEmptyState(
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.gateways_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = tokens.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(tokens.spacing.s))
        Text(
            text = stringResource(R.string.gateways_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(tokens.spacing.l))
        Button(
            onClick = { onEvent(GatewayUiEvent.Navigation.AddGatewayClicked) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = tokens.shapes.small,
        ) {
            Text(text = stringResource(R.string.gateways_add_action))
        }
    }
}

@Composable
private fun GatewaysAddAction(onEvent: (EntryUiEvent) -> Unit) {
    val tokens = LocalHermesDesignTokens.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onEvent(GatewayUiEvent.Navigation.AddGatewayClicked) }
                .padding(horizontal = tokens.spacing.s),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            text = stringResource(R.string.gateways_add_action),
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colorScheme.primary,
        )
    }
}
