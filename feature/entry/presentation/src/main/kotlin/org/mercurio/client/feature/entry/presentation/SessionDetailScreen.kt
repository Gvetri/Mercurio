package org.mercurio.client.feature.entry.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

/**
 * The approved Chat composition: the 40 dp bar island, and one transcript island that holds the
 * messages, the run line and the composer. The derivation belongs to [chatTranscriptItems],
 * [chatRunLineState] and [chatComposerState]; this file only arranges what they return.
 */
@Composable
internal fun SessionDetailContent(
    detail: SessionDetailState,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    val state = detail.content
    val transcriptScroll = rememberTranscriptScroll()
    var openTable by remember(state.session.id) { mutableStateOf<MarkdownBlock.Table?>(null) }
    BackHandler(enabled = openTable != null) { openTable = null }
    val items = rememberChatItems(state, detail)
    val messageActions = rememberMessageActions()
    val callbacks =
        rememberChatCallbacks(detail, messageActions, state.session.id, { table -> openTable = table }, onEvent)
    PinNewestTranscriptItem(items = items, transcriptScroll = transcriptScroll)
    val table = openTable
    Column(
        modifier = modifier.fillMaxSize().padding(CHAT_ISLAND_GUTTER),
        verticalArrangement = Arrangement.spacedBy(CHAT_ISLAND_GUTTER),
    ) {
        ChatTopBar(
            detail = detail,
            table = table,
            onCloseTable = { openTable = null },
            onEvent = onEvent,
        )
        if (table == null) {
            ChatMainIsland(
                detail = detail,
                items = items,
                listState = transcriptScroll.listState,
                callbacks = callbacks,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                color = tokens.colorScheme.surface,
                shape = tokens.shapes.large,
            ) {
                MarkdownTableViewer(
                    block = table,
                    actions = messageActions,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun rememberChatItems(
    state: OpenSessionUiState,
    detail: SessionDetailState,
): List<ChatTranscriptItem> {
    val prompts = detail.visiblePrompts()
    val showTranscriptRows = detail.toolProgressEvents
    val showReasoning = detail.reasoningStreaming
    return remember(
        state.messages,
        state.activeResponse,
        state.steerNotes,
        prompts,
        showTranscriptRows,
        showReasoning,
    ) {
        chatTranscriptItems(
            state.messages + listOfNotNull(state.activeResponse) + state.steerNotes.map(::steeredMessage),
            prompts = prompts,
            showTranscriptRows = showTranscriptRows,
            showReasoning = showReasoning,
        )
    }
}

private fun steeredMessage(note: SteerNoteUiState): SessionMessageUiState =
    SessionMessageUiState(
        id = note.id,
        role = "user",
        content = note.text,
        origin =
            UiText.Resource(
                when (note.delivery) {
                    SteerDelivery.QUEUED -> R.string.chat_steer_queued
                    SteerDelivery.DELIVERED -> R.string.chat_steer_origin
                    SteerDelivery.NOT_ACCEPTED -> R.string.chat_steer_rejected
                },
            ),
    )

@Composable
private fun rememberChatCallbacks(
    detail: SessionDetailState,
    messageActions: MessageActions,
    sessionId: SessionId,
    onTableExpand: (MarkdownBlock.Table) -> Unit,
    onEvent: (EntryUiEvent) -> Unit,
): ChatCallbacks =
    remember(detail, messageActions, sessionId) {
        ChatCallbacks(
            actions = messageActions,
            retryEnabled = detail.retryEnabled(chatCanSubmit(detail)),
            onRetry = { runId: RunId -> onEvent(EntryUiEvent.RetryRunClicked(runId)) },
            onTableExpand = onTableExpand,
            onEvent = onEvent,
        )
    }

@Composable
private fun PinNewestTranscriptItem(
    items: List<ChatTranscriptItem>,
    transcriptScroll: TranscriptScroll,
) {
    LaunchedEffect(items) {
        if (items.isEmpty()) return@LaunchedEffect
        val newestIndex = items.lastIndex
        repeat(PIN_ATTEMPTS) {
            if (transcriptScroll.settleNewestItemPin(newestIndex)) return@LaunchedEffect
            withFrameNanos { }
        }
    }
}

@Composable
private fun ChatTopBar(
    detail: SessionDetailState,
    table: MarkdownBlock.Table?,
    onCloseTable: () -> Unit,
    onEvent: (EntryUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    val state = detail.content
    val menuEnabled = detail.actionsEnabled && detail.mutation?.pendingAction == null
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = tokens.colorScheme.surface,
        shape = tokens.shapes.large,
    ) {
        if (table == null) {
            ChatAppBar(session = state.session, menuEnabled = menuEnabled, onEvent = onEvent)
        } else {
            ChatTableAppBar(
                title = tableTitle(table.header.size).resolve(),
                session = state.session,
                menuEnabled = menuEnabled,
                onEvent = onEvent,
                onBack = onCloseTable,
            )
        }
    }
}

@Composable
private fun ChatMainIsland(
    detail: SessionDetailState,
    items: List<ChatTranscriptItem>,
    listState: LazyListState,
    callbacks: ChatCallbacks,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalHermesDesignTokens.current
    Surface(
        modifier = modifier,
        color = tokens.colorScheme.surface,
        shape = tokens.shapes.large,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val tail = maxHeight * CHAT_TAIL_FRACTION
            Column(modifier = Modifier.fillMaxSize()) {
                ChatTranscriptRegion(
                    detail = detail,
                    items = items,
                    listState = listState,
                    callbacks = callbacks,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = tail)
                            .verticalScroll(rememberScrollState()),
                ) {
                    ChatMutationPanel(detail = detail, onEvent = callbacks.onEvent)
                    ChatRunLine(model = remember(detail) { chatRunLineState(detail) }, onEvent = callbacks.onEvent)
                    ChatCheckingNoticeBand(state = detail.content)
                    ChatLostSendNotice(state = detail.content, onEvent = callbacks.onEvent)
                    ChatComposer(
                        state = detail.content,
                        composer = remember(detail) { chatComposerState(detail) },
                        modelPicker = detail.modelPicker,
                        onEvent = callbacks.onEvent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatTranscriptRegion(
    detail: SessionDetailState,
    items: List<ChatTranscriptItem>,
    listState: LazyListState,
    callbacks: ChatCallbacks,
    modifier: Modifier = Modifier,
) {
    val state = detail.content
    Box(modifier = modifier.fillMaxWidth()) {
        when {
            items.isNotEmpty() ->
                ChatTranscript(
                    items = items,
                    listState = listState,
                    callbacks = callbacks,
                    sessionKey = state.session.id,
                )
            state.isRefreshing ->
                ChatEmptyState(
                    title = stringResource(R.string.chat_history_loading_title),
                    body = stringResource(R.string.chat_history_loading_body),
                )
            state.errorCategory != null && !state.isCached ->
                ChatEmptyState(
                    title = stringResource(R.string.chat_history_unavailable_title),
                    body = stringResource(R.string.chat_history_unavailable_body),
                    actionLabel = stringResource(R.string.chat_try_again_label),
                    onAction = { callbacks.onEvent(EntryUiEvent.RefreshSessionsClicked) },
                )
            else ->
                ChatEmptyState(
                    title = stringResource(R.string.chat_history_empty_title),
                    body = stringResource(R.string.chat_history_empty_body),
                )
        }
    }
}

@Composable
private fun ChatMutationPanel(
    detail: SessionDetailState,
    onEvent: (EntryUiEvent) -> Unit,
) {
    val mutation = detail.mutation
    val visible = mutation?.rename != null || mutation?.delete != null || mutation?.errorCategory != null
    if (visible) {
        ChatMutationContent(detail = detail, mutation = mutation, onEvent = onEvent)
    }
}

/**
 * The empty, loading and unavailable state: one title, one body, and at most one action, as the
 * approved design draws it. No state pretends history exists.
 */
@Composable
internal fun ChatEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = LocalHermesDesignTokens.current
    Column(
        modifier = modifier.fillMaxSize().padding(tokens.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (actionLabel != null && onAction != null) {
            ChatTextControl(
                label = actionLabel,
                enabled = true,
                onClick = onAction,
                modifier = Modifier.padding(top = tokens.spacing.s),
            )
        }
    }
}

internal val CHAT_ISLAND_GUTTER = 4.dp

private const val CHAT_TAIL_FRACTION = 0.6f

private const val PIN_ATTEMPTS = 3
