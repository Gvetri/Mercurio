package org.mercurio.client.feature.entry.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun EntryScreen(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            EntryLightboxHost {
                if (state.appLock.isUnlockRequired) {
                    AppLockContent(onEvent = onEvent, modifier = Modifier.fillMaxSize())
                } else {
                    EntryContent(state = state, onEvent = onEvent)
                }
            }
        }
    }
}

@Composable
private fun EntryLightboxHost(content: @Composable () -> Unit) {
    val opened = remember { mutableStateOf<OpenMessageImage?>(null) }
    val open = remember { { request: OpenMessageImage -> opened.value = request } }
    CompositionLocalProvider(LocalOpenMessageImage provides open) {
        content()
        opened.value?.let { request ->
            ChatImageLightbox(request = request, onClose = { opened.value = null })
        }
    }
}

@Composable
private fun EntryContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val sessionList = state.sessionList
    if (state.isSettingsOpen) {
        SettingsBackHandling(state, onEvent)
    }
    EntryPrimaryContent(state = state, onEvent = onEvent, sessionList = sessionList)
    EntryConfirmations(state = state, onEvent = onEvent, sessionList = sessionList)
}

@Composable
private fun EntryPrimaryContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    sessionList: SessionListUiState?,
) {
    if (state.isErrorReportingConsentRequired) {
        ErrorReportingConsentContent(onEvent = onEvent, modifier = Modifier.fillMaxSize())
    } else if (state.localDiagnostics.isOpen) {
        LocalDiagnosticsContent(
            state = state.localDiagnostics,
            onEvent = onEvent,
            modifier = Modifier.fillMaxSize(),
        )
    } else if (state.isSettingsOpen && !state.isChangingCredential) {
        SettingsRouteContent(state = state, onEvent = onEvent)
    } else if (sessionList != null && !state.isChangingCredential) {
        SessionShell(
            state = sessionList,
            onEvent = onEvent,
            modifier = Modifier.fillMaxSize().padding(LocalHermesDesignTokens.current.spacing.s),
            notice = state.inboundLinkNotice,
        )
    } else {
        ConnectionContent(state = state, onEvent = onEvent)
    }
}

@Composable
private fun SettingsRouteContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    when (state.gatewayRoute) {
        GatewayRoute.List ->
            GatewaysListContent(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.fillMaxSize(),
            )
        is GatewayRoute.Detail ->
            GatewayDetailContent(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.fillMaxSize(),
            )
        GatewayRoute.Add ->
            GatewayConnectionScreen(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.fillMaxSize().imePadding(),
            )
        null ->
            SettingsContent(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.fillMaxSize(),
            )
    }
}

@Composable
private fun EntryConfirmations(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
    sessionList: SessionListUiState?,
) {
    if (state.isRemoveConfirmationOpen) {
        RemoveGatewayConnectionConfirmation(onEvent = onEvent)
    }
    if (state.isClearHistoryCacheConfirmationOpen) {
        ClearHistoryCacheConfirmation(onEvent = onEvent)
    }
    if (sessionList?.openedSession?.isDiscardUnresolvedSendConfirmationOpen == true) {
        UnresolvedSendDiscardConfirmation(onEvent = onEvent)
    }
    sessionList?.pendingSessionDelete()?.let { pending ->
        DeleteSessionConfirmation(pending = pending, onEvent = onEvent)
    }
}

@Composable
private fun ConnectionContent(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val gatewayScreen =
        state.isChangingCredential ||
            state.connectionSetupRequested ||
            state.isConnected ||
            (state.isGatewayConnectionConfigured && state.errorCategory != null)
    if (gatewayScreen) {
        GatewayConnectionScreen(
            state = state,
            onEvent = onEvent,
            modifier = Modifier.fillMaxSize().imePadding(),
        )
    } else {
        ConnectionLanding(state = state, onEvent = onEvent)
    }
}

@Composable
private fun ConnectionLanding(
    state: EntryUiState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val spacing = LocalHermesDesignTokens.current.spacing
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(spacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.brand_name),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(24.dp))
        ConnectionInboundLinkNotice(notice = state.inboundLinkNotice)
        Text(
            text = state.title.resolve(),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = state.supportingText.resolve(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = { onEvent(EntryUiEvent.AddGatewayConnectionClicked) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
        ) {
            Text(text = state.actionLabel.resolve())
        }
    }
}

@Composable
private fun ConnectionInboundLinkNotice(notice: InboundLinkNoticeCategory?) {
    if (notice != null) {
        InboundLinkNoticeText(
            notice = notice,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}
