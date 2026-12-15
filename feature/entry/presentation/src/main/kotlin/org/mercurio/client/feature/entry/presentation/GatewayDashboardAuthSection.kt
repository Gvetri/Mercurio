package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun GatewayDashboardAuthSection(
    state: DashboardAuthUiState,
    onEvent: (EntryUiEvent) -> Unit,
    detail: Boolean,
) {
    val events = DashboardAuthSectionEvents.forSurface(detail)
    when (state) {
        DashboardAuthUiState.Hidden -> Unit
        DashboardAuthUiState.SignedOut ->
            if (detail) {
                DashboardAuthDetailSignIn(events, onEvent)
            } else {
                DashboardAuthSignedOut(events, onEvent)
            }
        DashboardAuthUiState.WaitingForBrowser -> DashboardAuthWaiting(events, onEvent)
        DashboardAuthUiState.Failed -> DashboardAuthFailed(events, onEvent)
        is DashboardAuthUiState.Expired -> DashboardAuthExpired(events, onEvent, detail)
        is DashboardAuthUiState.SignedIn -> DashboardAuthSignedIn(events, onEvent, detail)
    }
}

@Composable
private fun DashboardAuthSignedOut(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(tokens.shapes.small)
                .background(tokens.colorScheme.surfaceContainerLow)
                .padding(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        DashboardAuthHeadline(
            titleRes = R.string.gateway_dashboard_sign_in_title,
            bodyRes = R.string.gateway_dashboard_sign_in_body,
        )
        Button(
            onClick = { onEvent(events.signIn) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = tokens.shapes.small,
        ) {
            Text(text = stringResource(R.string.gateway_dashboard_sign_in_action))
        }
    }
}

@Composable
private fun DashboardAuthDetailSignIn(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val tokens = LocalHermesDesignTokens.current
    GatewayBracketedAction(
        label = stringResource(R.string.gateway_dashboard_detail_sign_in),
        description = stringResource(R.string.gateway_dashboard_detail_sign_in_description),
        color = tokens.colorScheme.primary,
        onClick = { onEvent(events.signIn) },
    )
}

@Composable
private fun DashboardAuthWaiting(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
) {
    DashboardAuthNotice(
        titleRes = R.string.gateway_dashboard_waiting_title,
        bodyRes = R.string.gateway_dashboard_waiting_body,
        action =
            DashboardAuthAction(
                labelRes = R.string.gateway_dashboard_cancel_action,
                descriptionRes = R.string.gateway_dashboard_cancel_description,
                event = events.cancel,
            ),
        onEvent = onEvent,
    )
}

@Composable
private fun DashboardAuthFailed(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
) {
    DashboardAuthNotice(
        bodyRes = R.string.gateway_dashboard_failed,
        action =
            DashboardAuthAction(
                labelRes = R.string.gateway_dashboard_try_again,
                descriptionRes = R.string.gateway_dashboard_try_again_description,
                event = events.signIn,
            ),
        onEvent = onEvent,
    )
}

@Composable
private fun DashboardAuthExpired(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
    detail: Boolean,
) {
    DashboardAuthNotice(
        bodyRes =
            if (detail) {
                R.string.gateway_dashboard_expired_detail
            } else {
                R.string.gateway_dashboard_expired
            },
        action =
            DashboardAuthAction(
                labelRes = R.string.gateway_dashboard_sign_in_again,
                descriptionRes = R.string.gateway_dashboard_sign_in_again_description,
                event = events.signIn,
            ),
        onEvent = onEvent,
    )
}

@Composable
private fun DashboardAuthSignedIn(
    events: DashboardAuthSectionEvents,
    onEvent: (EntryUiEvent) -> Unit,
    detail: Boolean,
) {
    val tokens = LocalHermesDesignTokens.current
    if (detail) {
        DashboardAuthNotice(
            bodyRes = R.string.gateway_dashboard_detail_signed_in,
            action =
                DashboardAuthAction(
                    labelRes = R.string.gateway_dashboard_sign_out,
                    descriptionRes = R.string.gateway_dashboard_sign_out_description,
                    event = events.signOut,
                ),
            onEvent = onEvent,
        )
    } else {
        GatewayBracketedAction(
            label = stringResource(R.string.gateway_dashboard_sign_out),
            description = stringResource(R.string.gateway_dashboard_sign_out_description),
            color = tokens.colorScheme.primary,
            onClick = { onEvent(events.signOut) },
        )
    }
}

@Composable
private fun DashboardAuthNotice(
    bodyRes: Int,
    action: DashboardAuthAction,
    onEvent: (EntryUiEvent) -> Unit,
    titleRes: Int? = null,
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
        if (titleRes == null) {
            DashboardAuthBody(bodyRes)
        } else {
            DashboardAuthHeadline(titleRes = titleRes, bodyRes = bodyRes)
        }
        GatewayBracketedAction(
            label = stringResource(action.labelRes),
            description = stringResource(action.descriptionRes),
            color = tokens.colorScheme.primary,
            onClick = { onEvent(action.event) },
            modifier = Modifier.align(Alignment.End),
        )
    }
}

@Composable
private fun DashboardAuthHeadline(
    titleRes: Int,
    bodyRes: Int,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = tokens.colorScheme.onSurface,
        )
        DashboardAuthBody(bodyRes)
    }
}

@Composable
private fun DashboardAuthBody(bodyRes: Int) {
    val tokens = LocalHermesDesignTokens.current
    Text(
        text = stringResource(bodyRes),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

private data class DashboardAuthAction(
    val labelRes: Int,
    val descriptionRes: Int,
    val event: GatewayUiEvent.DashboardAuth,
)
