package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

@Composable
internal fun GatewayDetailContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail = state.gatewayDetail ?: return
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier.fillMaxSize().padding(tokens.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        GatewayDetailTopBar(onEvent = onEvent)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(tokens.shapes.large)
                    .background(tokens.colorScheme.surface)
                    .verticalScroll(rememberScrollState())
                    .padding(tokens.spacing.m),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
        ) {
            Text(
                text = detail.profileName,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (detail.isEditing) {
                GatewayDetailEditForm(detail = detail, onEvent = onEvent)
            } else {
                GatewayDetailFactsBlock(detail = detail, onEvent = onEvent)
            }
        }
    }
    if (detail.isRemoveConfirmationOpen) {
        RemoveGatewayConfirmation(onEvent = onEvent)
    }
}

@Composable
private fun GatewayDetailFactsBlock(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    if (detail.isActive) {
        Text(
            text = stringResource(R.string.gateway_detail_lede_active),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSurfaceVariant,
        )
    }
    GatewayDetailBanner(detail)
    GatewayDetailVerificationRow(detail)
    GatewayDetailFacts(detail)
    GatewayDashboardAuthSection(state = detail.dashboardAuth, onEvent = onEvent, detail = true)
    GatewayDetailActions(detail, onEvent)
}

@Composable
private fun GatewayDetailTopBar(onEvent: (EntryUiEvent) -> Unit) {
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
                    .clickable(role = Role.Button) { onEvent(GatewayUiEvent.Navigation.CloseGatewayDetailClicked) }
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
            text = stringResource(R.string.gateway_detail_bar_title),
            style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.06.em),
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(start = spacing.s).semantics { heading() },
        )
    }
}

@Composable
internal fun GatewayDetailBanner(detail: GatewayDetailUiState) {
    val tokens = LocalHermesDesignTokens.current
    val category = detail.errorCategory
    val messageRes =
        when {
            category != null && category != EntryErrorCategory.AUTHENTICATION_FAILED ->
                if (category == EntryErrorCategory.CREDENTIAL_STORAGE_FAILED) {
                    R.string.gateway_detail_error_storage
                } else {
                    R.string.gateway_detail_error_network
                }
            detail.isUnreachable && category == null && !detail.isEditing -> R.string.gateway_detail_error_network
            else -> null
        }
    if (messageRes != null) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(tokens.shapes.small)
                    .background(tokens.colorScheme.errorContainer)
                    .padding(tokens.spacing.m),
        ) {
            Text(
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colorScheme.onErrorContainer,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
    }
}

@Composable
internal fun GatewayDetailVerificationRow(detail: GatewayDetailUiState) {
    val tokens = LocalHermesDesignTokens.current
    val failed = detail.errorCategory != null || detail.isUnreachable
    val inFlight = detail.isVerifying || detail.isSaving
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(gatewayVerificationLabelRes(failed = failed, inFlight = inFlight)),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = tokens.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            GatewayVerificationIndicator(failed = failed, inFlight = inFlight)
        }
        if (!failed) {
            detail.lastVerifiedLabel?.let { label ->
                Text(
                    text = stringResource(R.string.gateway_detail_verified_fact, label),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun gatewayVerificationLabelRes(
    failed: Boolean,
    inFlight: Boolean,
): Int =
    when {
        failed -> R.string.gateway_verify_not_verified
        inFlight -> R.string.gateway_verify_checking
        else -> R.string.gateway_verify_verified
    }

@Composable
private fun GatewayVerificationIndicator(
    failed: Boolean,
    inFlight: Boolean,
) {
    val tokens = LocalHermesDesignTokens.current
    when {
        failed ->
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = tokens.colorScheme.error,
                modifier = Modifier.size(16.dp),
            )
        inFlight ->
            Text(
                text = stringResource(R.string.gateway_verify_in_progress),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.08.em),
                color = tokens.colorScheme.onSurfaceVariant,
            )
        else ->
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = tokens.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
    }
}

@Composable
private fun GatewayDetailFacts(detail: GatewayDetailUiState) {
    val tokens = LocalHermesDesignTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
        GatewayDetailFactRow(stringResource(R.string.gateway_detail_fact_address), detail.apiOrigin)
        GatewayDetailFactRow(stringResource(R.string.gateway_detail_fact_machine_label), detail.machineLabel)
        GatewayDetailFactRow(stringResource(R.string.gateway_detail_fact_profile), detail.profileName)
        GatewayDetailProfileMetadata(detail)
        GatewayCredentialFact(detail)
        GatewayDetailFactRow(
            label = stringResource(R.string.gateway_detail_fact_last_verified),
            value = detail.lastVerifiedLabel ?: stringResource(R.string.gateway_detail_never_verified),
        )
    }
}

@Composable
internal fun GatewayDetailFactRow(
    label: String,
    value: String,
) {
    val tokens = LocalHermesDesignTokens.current
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.xs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 104.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GatewayCredentialFact(detail: GatewayDetailUiState) {
    val tokens = LocalHermesDesignTokens.current
    var visible by remember(detail.connectionId) { mutableStateOf(false) }
    val description =
        stringResource(
            if (visible) R.string.connection_credential_hide else R.string.connection_credential_show,
        )
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.gateway_detail_fact_credential),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 104.dp),
        )
        Text(
            text =
                when {
                    detail.credential.isBlank() -> stringResource(R.string.gateway_detail_credential_missing)
                    visible -> detail.credential
                    else -> "•".repeat(CREDENTIAL_FACT_MASK_LENGTH)
                },
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (detail.credential.isNotBlank()) {
            TextButton(
                onClick = { visible = !visible },
                modifier = Modifier.semantics { contentDescription = description },
            ) {
                Text(
                    text =
                        stringResource(
                            if (visible) R.string.gateway_bracket_hide else R.string.gateway_bracket_show,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun GatewayDetailActions(
    detail: GatewayDetailUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    val pending = detail.isVerifying || detail.isSaving
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        Button(
            onClick = { onEvent(GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked) },
            enabled = !pending,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = tokens.shapes.small,
        ) {
            Text(text = stringResource(R.string.gateway_detail_change_values))
        }
        GatewayBracketedAction(
            label = stringResource(R.string.gateway_detail_remove_gateway),
            description = stringResource(R.string.gateway_detail_remove_gateway),
            color = tokens.colorScheme.error,
            onClick = { onEvent(GatewayUiEvent.Detail.GatewayDetailRemoveClicked) },
        )
    }
}

private const val CREDENTIAL_FACT_MASK_LENGTH = 16
