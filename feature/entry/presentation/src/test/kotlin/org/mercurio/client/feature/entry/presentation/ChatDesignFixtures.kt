package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunControlAvailability
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunReasoningBlock
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunSubagentRow
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState
import org.mercurio.client.feature.entry.domain.SessionId
import java.time.Instant

/**
 * The Session states the approved Chat design draws, built from the same `SessionDetailState`
 * the production shell renders. Every value is the design page's own copy; a state that needs a
 * block renderer another issue owns is not built here.
 */
internal object ChatDesignFixtures {
    val sessionId = SessionId("nightly-release-triage")

    val runId = RunId("4b2a6c1e-9f31-4b8e-9c6d-000000000000")

    private const val LOST_SEND_TEXT = "Re-run the gate."

    private const val LOST_SEND_NEW_TEXT = "keep the last APK"

    private val day = Instant.parse("2026-11-01T08:12:00Z")

    private val later = Instant.parse("2026-11-01T08:13:00Z")

    private fun session(): SessionItemUiState =
        SessionItemUiState(
            id = sessionId,
            title = "Nightly release triage",
            preview = "Two failing tests; retry green",
            pinned = true,
            lastActive = relativeLastActive("1h"),
        )

    @Suppress("LongParameterList")
    private fun details(
        content: OpenSessionUiState,
        mutation: SessionMutationUiState? = null,
        actionsEnabled: Boolean = true,
        listIsStale: Boolean = false,
        listErrorCategory: SessionListErrorCategory? = null,
        runControl: RunControlAvailability = RunControlAvailability.NONE,
        toolProgressEvents: Boolean = false,
        reasoningStreaming: Boolean = false,
    ): SessionDetailState =
        SessionDetailState(
            content = content,
            mutation = mutation,
            modelPicker = ModelPickerUiState(),
            runControl = runControl,
            toolProgressEvents = toolProgressEvents,
            reasoningStreaming = reasoningStreaming,
            actionsEnabled = actionsEnabled,
            listRequestActive = false,
            listIsStale = listIsStale,
            listErrorCategory = listErrorCategory,
        )

    @Suppress("LongParameterList")
    private fun content(
        messages: List<SessionMessageUiState> = baseMessages(),
        composerText: String = "",
        isRefreshing: Boolean = false,
        isStale: Boolean = false,
        isCached: Boolean = false,
        errorCategory: SessionHistoryErrorCategory? = null,
        latestRun: Run? = null,
        latestRunState: RunPresentationState? = null,
        isSending: Boolean = false,
        activeResponse: SessionMessageUiState? = null,
        isReconciliationInProgress: Boolean = false,
        pendingPrompts: List<PendingPromptUiState> = emptyList(),
        isStopRequested: Boolean = false,
        stoppedRunId: RunId? = null,
        hasUnresolvedSubmission: Boolean = false,
        sendErrorCategory: MessageSendErrorCategory? = null,
        unknownRunCheck: UnknownRunCheck? = null,
        lostSend: ChatLostSendState? = null,
    ): OpenSessionUiState =
        OpenSessionUiState(
            session = session(),
            messages = messages,
            composerText = composerText,
            isRefreshing = isRefreshing,
            isStale = isStale,
            isCached = isCached,
            errorCategory = errorCategory,
            latestRun = latestRun,
            latestRunState = latestRunState,
            isSending = isSending,
            activeResponse = activeResponse,
            isReconciliationInProgress = isReconciliationInProgress,
            pendingPrompts = pendingPrompts,
            isStopRequested = isStopRequested,
            stoppedRunId = stoppedRunId,
            hasUnresolvedSubmission = hasUnresolvedSubmission,
            sendErrorCategory = sendErrorCategory,
            unknownRunCheck = unknownRunCheck,
            lostSend = lostSend,
        )

    fun baseMessages(): List<SessionMessageUiState> =
        listOf(
            SessionMessageUiState(
                id = "message-1",
                role = "user",
                content = "Check the nightly release. `compose-jvm-tests` failed after the last merge.",
                timestamp = day,
            ),
            SessionMessageUiState(
                id = "message-2",
                role = "assistant",
                content =
                    "### What failed\n\n" +
                        "Two checks in compose-jvm-tests did not pass. The app still builds; " +
                        "the gate stops the release.\n\n" +
                        "- verifyRoborazziDebug — one Session list baseline differs.\n" +
                        "- check-design-values — two roles do not match the token package.",
                timestamp = day,
            ),
            SessionMessageUiState(
                id = "message-3",
                role = "assistant",
                content =
                    "```bash\n# gate output, run 4b2a\n./gradlew :app:composeJvmTest --no-daemon\n" +
                        "# 42 passed · 1 image differs\n```",
                timestamp = later,
            ),
        )

    fun empty(): SessionDetailState = details(content(messages = emptyList(), latestRun = null))

    fun loading(): SessionDetailState = details(content(messages = emptyList(), isRefreshing = true))

    fun cachedRefreshing(): SessionDetailState = details(content(isCached = true, isRefreshing = true))

    fun cachedUnavailable(): SessionDetailState =
        details(
            content(
                isCached = true,
                isStale = true,
                errorCategory = SessionHistoryErrorCategory.GATEWAY_REQUEST_FAILED,
            ),
        )

    fun unavailable(): SessionDetailState =
        details(
            content(
                messages = emptyList(),
                errorCategory = SessionHistoryErrorCategory.GATEWAY_REQUEST_FAILED,
            ),
            listErrorCategory = SessionListErrorCategory.GATEWAY_UNAVAILABLE,
        )

    fun populated(): SessionDetailState = details(content())

    fun sending(): SessionDetailState =
        details(
            content(
                messages =
                    baseMessages() +
                        SessionMessageUiState(
                            id = "local-user:${runId.value}",
                            role = "user",
                            content = "Re-record the baseline and re-run the gate.",
                            runId = runId,
                        ),
                isSending = true,
                latestRun = Run(runId, sessionId, "starting"),
                latestRunState = RunPresentationState.STARTING,
            ),
        )

    fun streaming(): SessionDetailState =
        details(
            content(
                latestRun = Run(runId, sessionId, "running"),
                latestRunState = RunPresentationState.RUNNING,
                activeResponse =
                    SessionMessageUiState(
                        id = "active-response",
                        role = "assistant",
                        content =
                            "The gate output will list each role and the delta. " +
                                "The run is still writing its answer",
                        runId = runId,
                        runState = RunPresentationState.RUNNING,
                        isStreaming = true,
                    ),
            ),
        )

    fun failed(): SessionDetailState =
        details(
            content(
                messages =
                    baseMessages() +
                        SessionMessageUiState(
                            id = "message-failed",
                            role = "assistant",
                            content = "",
                            runId = runId,
                            runState = RunPresentationState.FAILED,
                            failureMessage = UiText.Resource(R.string.error_run_failed),
                            failureTechnicalDetail = "gateway status 500 · run 4b2a",
                            retryAvailable = true,
                            timestamp = later,
                        ),
                latestRun = Run(runId, sessionId, "failed"),
                latestRunState = RunPresentationState.FAILED,
            ),
        )

    fun interrupted(): SessionDetailState =
        details(
            content(
                latestRun = Run(runId, sessionId, "interrupted"),
                latestRunState = RunPresentationState.UNCERTAIN,
                activeResponse =
                    SessionMessageUiState(
                        id = "active-response",
                        role = "assistant",
                        content =
                            "I stopped before the last table was written. The rows above are the " +
                                "part the Gateway confirmed.",
                        runId = runId,
                        streamInterrupted = true,
                    ),
            ),
        )

    fun stale(): SessionDetailState =
        details(
            content(
                latestRun = Run(runId, sessionId, "succeeded"),
                latestRunState = RunPresentationState.SUCCEEDED,
                isStale = true,
            ),
        )

    fun reconciling(): SessionDetailState =
        details(
            content(
                latestRun = Run(runId, sessionId, "running"),
                latestRunState = RunPresentationState.RUNNING,
                isRefreshing = true,
                isReconciliationInProgress = true,
            ),
        )

    fun draft(): SessionDetailState =
        details(
            content(
                composerText =
                    "re-record the list image\nagainst the approved hash\nre-run the value check\n" +
                        "attach both logs first\nkeep the last APK",
            ),
        )

    fun streamingWithDraft(): SessionDetailState =
        details(
            content(
                composerText = "Re-record the baseline",
                latestRun = Run(runId, sessionId, "running"),
                latestRunState = RunPresentationState.RUNNING,
                activeResponse =
                    SessionMessageUiState(
                        id = "active-response",
                        role = "assistant",
                        content = "Re-recording the Session list image against the approved hash.",
                        runId = runId,
                        runState = RunPresentationState.RUNNING,
                        isStreaming = true,
                    ),
            ),
        )

    fun staleWithDraft(): SessionDetailState =
        details(
            content(
                composerText = "Keep the partial answer",
                latestRun = Run(runId, sessionId, "interrupted"),
                latestRunState = RunPresentationState.UNCERTAIN,
                isStale = true,
            ),
        )

    /** The approved checking state: the band between the run line and the composer mid-check. */
    fun unknownChecking(): SessionDetailState =
        details(
            content(
                composerText = "Check the nightly release. `compose-jvm-tests` failed after the last merge.",
                latestRun = Run(runId, sessionId, "unknown"),
                latestRunState = RunPresentationState.UNCERTAIN,
                hasUnresolvedSubmission = true,
                sendErrorCategory = MessageSendErrorCategory.UNCERTAIN,
                unknownRunCheck = UnknownRunCheck.CHECKING,
            ),
        )

    /**
     * Design s61: the closed check restores the failed text into the empty composer. The notice
     * carries the restored copy and no control, the run line reads `no answer`, and the composer
     * is ready to send again.
     */
    fun lostSendRestored(): SessionDetailState = lostSend(composerText = LOST_SEND_TEXT)

    /** Design s63: the composer holds new text, so the failed text waits behind the control. */
    fun lostSendConflict(): SessionDetailState = lostSend(composerText = LOST_SEND_NEW_TEXT)

    /** Design s64: the same conflict with the disclosure open. */
    fun lostSendOriginal(): SessionDetailState = lostSend(composerText = LOST_SEND_NEW_TEXT, originalVisible = true)

    private fun lostSend(
        composerText: String,
        originalVisible: Boolean = false,
    ): SessionDetailState =
        details(
            content(
                composerText = composerText,
                latestRun = Run(runId, sessionId, "unknown"),
                latestRunState = RunPresentationState.UNCERTAIN,
                unknownRunCheck = UnknownRunCheck.CLOSED,
                lostSend = ChatLostSendState(runId, LOST_SEND_TEXT, originalVisible),
            ),
        )

    fun longMessage(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "user",
                            content = "Write the release plan for the blocked nightly.",
                            timestamp = Instant.parse("2026-11-01T09:02:00Z"),
                        ),
                        SessionMessageUiState(
                            id = "message-2",
                            role = "assistant",
                            content = longReleasePlan(),
                            timestamp = Instant.parse("2026-11-01T09:03:00Z"),
                        ),
                    ),
            ),
        )

    private fun longReleasePlan(): String =
        buildString {
            appendLine("### Release plan")
            appendLine()
            appendLine("The nightly stays blocked until both failing checks pass. This plan keeps the run")
            appendLine("reproducible and the evidence on disk.")
            appendLine()
            repeat(5) { index ->
                appendLine("- Re-record the Session list image against the approved page hash, step ${index + 1}.")
            }
            appendLine()
            appendLine("A re-record is deliberate only when the design issue carries the hash. Otherwise it is")
            append("a regression with a new name.")
        }

    fun codeBlock(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "user",
                            content = "Show the exact gate command.",
                            timestamp = Instant.parse("2026-11-01T09:08:00Z"),
                        ),
                        SessionMessageUiState(
                            id = "message-2",
                            role = "assistant",
                            content = "Run it on the build host, not in CI. The value check reads the private package.",
                            timestamp = Instant.parse("2026-11-01T09:08:00Z"),
                        ),
                        SessionMessageUiState(
                            id = "message-3",
                            role = "assistant",
                            content =
                                "```bash\n# on local-server-2\npython3 scripts/check-design-values \\\n" +
                                    "  --package /srv/mercurio-design/mercurio \\\n" +
                                    "  --theme app/src/main/kotlin/Theme.kt\n" +
                                    "# exit 0 match · exit 1 mismatch · exit 2 unreadable\n```",
                            timestamp = Instant.parse("2026-11-01T09:08:00Z"),
                        ),
                    ),
            ),
        )

    fun pipeTable(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "user",
                            content = "Which roles drifted?",
                            timestamp = Instant.parse("2026-11-01T09:15:00Z"),
                        ),
                        SessionMessageUiState(
                            id = "message-2",
                            role = "assistant",
                            content =
                                "| role | design | app | delta |\n" +
                                    "| --- | --- | --- | --- |\n" +
                                    "| surface-container-high | #E3E6EA | #E6E8EB | +2 R |\n" +
                                    "| outline-variant | #D7DBE0 | #D7DBE0 | match |\n" +
                                    "| on-surface-variant | #5B6168 | #5B6168 | match |\n" +
                                    "| error | #C7222D | #C3242F | +1 R |",
                            timestamp = Instant.parse("2026-11-01T09:15:00Z"),
                        ),
                    ),
            ),
        )

    fun tableExpanded(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "user",
                            content = "Which checks gate the release?",
                            timestamp = Instant.parse("2026-11-01T10:12:00Z"),
                        ),
                        SessionMessageUiState(
                            id = "message-2",
                            role = "assistant",
                            content =
                                "| gate | compares | runs | blocks merge |\n" +
                                    "| --- | --- | --- | --- |\n" +
                                    "| compose-jvm-tests | app against its own goldens | CI | yes |\n" +
                                    "| check-design-values | design package against the theme | build host | yes |\n" +
                                    "| verifyRoborazziDebug | current capture against baseline | CI | yes |\n" +
                                    "| impeccable audit | implemented screen against the floor | reviewer | no |\n" +
                                    "| journey-session-list | app against the scripted journey | emulator | yes |\n" +
                                    "| release-readiness | bundle against the checklist | CI | yes |",
                            timestamp = Instant.parse("2026-11-01T10:12:00Z"),
                        ),
                    ),
            ),
        )

    fun narrowTable(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "assistant",
                            content = "| a | b |\n| --- | --- |\n| 1 | 2 |",
                            timestamp = Instant.parse("2026-11-01T10:14:00Z"),
                        ),
                    ),
            ),
        )

    fun tableAmongManyMessages(): SessionDetailState =
        details(
            content(
                messages =
                    listOf(
                        SessionMessageUiState(
                            id = "message-1",
                            role = "user",
                            content = "Start here.",
                            timestamp = day,
                        ),
                        SessionMessageUiState(
                            id = "message-2",
                            role = "assistant",
                            content = "First reply.",
                            timestamp = day,
                        ),
                        SessionMessageUiState(
                            id = "message-3",
                            role = "user",
                            content = "Show the roles table.",
                            timestamp = day,
                        ),
                        SessionMessageUiState(
                            id = "message-4",
                            role = "assistant",
                            content =
                                "| role | design | app | delta |\n" +
                                    "| --- | --- | --- | --- |\n" +
                                    "| surface-container-high | #E3E6EA | #E6E8EB | +2 R |\n" +
                                    "| outline-variant | #D7DBE0 | #D7DBE0 | match |\n" +
                                    "| on-surface-variant | #5B6168 | #5B6168 | match |\n" +
                                    "| error | #C7222D | #C3242F | +1 R |",
                            timestamp = day,
                        ),
                        SessionMessageUiState(
                            id = "message-5",
                            role = "user",
                            content = "After the table.",
                            timestamp = later,
                        ),
                        SessionMessageUiState(
                            id = "message-6",
                            role = "assistant",
                            content = "Last reply.",
                            timestamp = later,
                        ),
                    ),
            ),
        )

    @Suppress("LongParameterList")
    private fun approvalPrompt(
        choices: List<String> = listOf("once", "session", "always", "deny"),
        command: String = "bundle exec fastlane deploy --env staging",
        description: String = "Deploy the latest nightly APK to the staging track.",
        promptId: String = "prompt-approval-1",
        timeoutSeconds: Int? = null,
        sending: Boolean = false,
        stale: Boolean = false,
        permanentAllowConfirmationOpen: Boolean = false,
    ): PendingPromptUiState =
        PendingPromptUiState(
            control =
                PendingControl(
                    kind = PendingControlKind.APPROVAL,
                    promptId = promptId,
                    executionGeneration = 7L,
                    choices = choices,
                    command = command,
                    description = description,
                    timeoutSeconds = timeoutSeconds,
                ),
            sending = sending,
            stale = stale,
            permanentAllowConfirmationOpen = permanentAllowConfirmationOpen,
        )

    private fun clarificationPrompt(
        question: String = "Which checks should I run before the release?",
        choices: List<String> = listOf("unit-tests", "compose-jvm-tests", "maestro-journeys"),
        multiSelect: Boolean = true,
        selectedChoices: Set<String> = emptySet(),
        timeoutSeconds: Int? = null,
    ): PendingPromptUiState =
        PendingPromptUiState(
            control =
                PendingControl(
                    kind = PendingControlKind.CLARIFY,
                    promptId = "prompt-clarify-1",
                    executionGeneration = 8L,
                    choices = choices,
                    question = question,
                    multiSelect = multiSelect,
                    timeoutSeconds = timeoutSeconds,
                ),
            selectedChoices = selectedChoices,
        )

    private fun activeRun(status: String = "running"): Run = Run(runId, sessionId, status)

    private val promptRunControl = RunControlAvailability(stop = true, approval = true, clarify = true)

    fun stopping(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                isStopRequested = true,
                stoppedRunId = runId,
                activeResponse =
                    SessionMessageUiState(
                        id = "active-response",
                        role = "assistant",
                        content = "The run is still writing its answer.",
                        runId = runId,
                        runState = RunPresentationState.RUNNING,
                        isStreaming = true,
                    ),
            ),
        )

    fun stopFinished(): SessionDetailState =
        details(
            content(
                latestRun = activeRun("cancelled"),
                latestRunState = RunPresentationState.CANCELLED,
                stoppedRunId = runId,
            ),
        )

    fun approval(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts = listOf(approvalPrompt()),
            ),
            runControl = promptRunControl,
        )

    fun permanentAllow(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts = listOf(approvalPrompt(permanentAllowConfirmationOpen = true)),
            ),
            runControl = promptRunControl,
        )

    fun editApproval(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        approvalPrompt(
                            choices = listOf("once", "deny"),
                            command = "package.json",
                            description = "This edit replaces the whole file. The payload is not drawn as a diff.",
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun approvalSending(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts = listOf(approvalPrompt(sending = true)),
            ),
            runControl = promptRunControl,
        )

    fun approvalStale(): SessionDetailState =
        details(
            content(
                latestRun = activeRun("succeeded"),
                latestRunState = RunPresentationState.SUCCEEDED,
                pendingPrompts = listOf(approvalPrompt(stale = true)),
            ),
            runControl = promptRunControl,
        )

    fun clarification(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        clarificationPrompt(
                            multiSelect = false,
                            choices = listOf("staging", "production"),
                            selectedChoices = setOf("staging"),
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun clarificationMulti(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        clarificationPrompt(
                            selectedChoices = setOf("unit-tests", "compose-jvm-tests"),
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun stackedPrompts(): SessionDetailState =
        details(
            content(
                messages = baseMessages().take(1),
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        approvalPrompt(),
                        clarificationPrompt(
                            question = "Which checks should I run before the release?",
                            choices = listOf("unit-tests", "e2e"),
                            multiSelect = false,
                            selectedChoices = setOf("unit-tests"),
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun promptTimeout(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts = listOf(approvalPrompt(timeoutSeconds = 272)),
            ),
            runControl = promptRunControl,
        )

    fun clarificationFontScale200(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        clarificationPrompt(
                            question = "Use staging?",
                            choices = listOf("yes", "no"),
                            multiSelect = false,
                            selectedChoices = setOf("yes"),
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun approvalWithDraft(): SessionDetailState =
        details(
            content(
                composerText =
                    "re-record the list image\nagainst the approved hash\nre-run the value check\n" +
                        "attach both logs first\nkeep the last APK",
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts = listOf(approvalPrompt()),
            ),
            runControl = promptRunControl,
        )

    fun clarificationFiveOptions(): SessionDetailState =
        details(
            content(
                latestRun = activeRun(),
                latestRunState = RunPresentationState.RUNNING,
                pendingPrompts =
                    listOf(
                        clarificationPrompt(
                            choices =
                                listOf(
                                    "unit-tests",
                                    "compose-jvm-tests",
                                    "maestro-journeys",
                                    "architecture-check",
                                    "coverage-mutation",
                                ),
                            selectedChoices = setOf("unit-tests", "compose-jvm-tests"),
                        ),
                    ),
            ),
            runControl = promptRunControl,
        )

    fun toolRowRunning(): SessionDetailState =
        toolRowDetail(listOf(RunToolRow("call-1", "shell", preview = SHELL_ARGUMENT)))

    fun toolRowSettled(): SessionDetailState =
        toolRowDetail(listOf(RunToolRow("call-2", "grep", RunToolRowState.SETTLED, durationSeconds = 0.4)))

    fun toolRowSettledPreview(): SessionDetailState =
        toolRowDetail(
            listOf(
                RunToolRow(
                    "call-3",
                    "grep",
                    RunToolRowState.SETTLED,
                    preview =
                        "feature/entry/presentation/RowReducer.kt:41: private fun rowKey(event: RunEvent): RowKey\n" +
                            "feature/entry/presentation/RowReducer.kt:58: val toolCallId: String? = null",
                    durationSeconds = 0.4,
                ),
            ),
        )

    fun toolRowFailed(): SessionDetailState =
        toolRowDetail(
            listOf(
                RunToolRow(
                    "call-4",
                    "web_fetch",
                    RunToolRowState.FAILED,
                    preview = "Fetch failed: the host answered 502.",
                    durationSeconds = 0.9,
                    error = "Fetch failed: the host answered 502.",
                ),
            ),
        )

    fun toolRowCapped(): SessionDetailState =
        toolRowDetail(
            listOf(
                RunToolRow(
                    "call-5",
                    "grep",
                    RunToolRowState.SETTLED,
                    preview = CAPPED_PREVIEW,
                    durationSeconds = 0.4,
                ),
            ),
        )

    fun toolRowEnded(): SessionDetailState =
        toolRowDetail(listOf(RunToolRow("call-6", "shell", RunToolRowState.ENDED_WITHOUT_RESULT)))

    fun toolRowsInArrivalOrder(): SessionDetailState =
        toolRowDetail(
            listOf(
                RunToolRow("call-7", "shell", RunToolRowState.SETTLED, durationSeconds = 1.2),
                RunToolRow("call-8", "read_file", RunToolRowState.SETTLED, durationSeconds = 0.2),
                RunToolRow("call-9", "grep", RunToolRowState.SETTLED, durationSeconds = 0.4),
                RunToolRow("call-10", "web_fetch", preview = SHELL_ARGUMENT),
                RunToolRow(
                    "call-11",
                    "shell",
                    RunToolRowState.SETTLED,
                    preview = "Reading the parser tree before the change.",
                    durationSeconds = 0.8,
                ),
            ),
        )

    fun toolRowLongName(): SessionDetailState =
        toolRowDetail(
            listOf(
                RunToolRow(
                    "call-12",
                    "browser_snapshot_accessibility_tree",
                    RunToolRowState.FAILED,
                    preview = "The page answered 504 after the retry window closed.",
                    durationSeconds = 12.5,
                    error = "The page answered 504 after the retry window closed.",
                ),
            ),
        )

    fun reasoningBlockLive(): SessionDetailState = reasoningBlockDetail(state = RunReasoningBlockState.LIVE)

    fun reasoningBlockSettled(): SessionDetailState = reasoningBlockDetail(state = RunReasoningBlockState.SETTLED)

    fun subagentRowRunning(): SessionDetailState =
        subagentRowDetail(rows = listOf(RunSubagentRow(SUBAGENT_KEY, "researcher", preview = SUBAGENT_GOAL)))

    fun subagentRowSettled(): SessionDetailState =
        subagentRowDetail(
            rows =
                listOf(
                    RunSubagentRow(
                        SUBAGENT_KEY,
                        "researcher",
                        RunToolRowState.SETTLED,
                        preview = SUBAGENT_RESULT,
                        durationSeconds = 3.4,
                    ),
                ),
        )

    fun subagentRowWithoutALabel(): SessionDetailState =
        subagentRowDetail(rows = listOf(RunSubagentRow(UNLABELLED_SUBAGENT_KEY, label = null, preview = SUBAGENT_GOAL)))

    private fun subagentRowDetail(rows: List<RunSubagentRow>): SessionDetailState =
        details(
            toolProgressEvents = true,
            content =
                content(
                    latestRun = Run(runId, sessionId, RunPresentationState.RUNNING.name.lowercase()),
                    latestRunState = RunPresentationState.RUNNING,
                    activeResponse =
                        SessionMessageUiState(
                            id = "active-response:${runId.value}",
                            role = "assistant",
                            content = null,
                            runId = runId,
                            runState = RunPresentationState.RUNNING,
                            timestamp = later,
                            isStreaming = true,
                            transcriptRows = rows.map(RunSubagentRow::toTranscriptRow),
                        ),
                ),
        )

    private fun reasoningBlockDetail(state: RunReasoningBlockState): SessionDetailState {
        val streaming = state == RunReasoningBlockState.LIVE
        val runState = if (streaming) RunPresentationState.RUNNING else RunPresentationState.SUCCEEDED
        return details(
            reasoningStreaming = true,
            content =
                content(
                    latestRun = Run(runId, sessionId, runState.name.lowercase()),
                    latestRunState = runState,
                    activeResponse =
                        SessionMessageUiState(
                            id = "active-response:${runId.value}",
                            role = "assistant",
                            content = if (streaming) null else REASONING_ANSWER,
                            runId = runId,
                            runState = runState,
                            timestamp = later,
                            isStreaming = streaming,
                            transcriptRows =
                                listOf(
                                    RunReasoningBlock(REASONING_PREVIEW, state)
                                        .toTranscriptRow(CHAT_REASONING_ROW_KEY_PREFIX + runId.value),
                                ),
                        ),
                ),
        )
    }

    private fun toolRowDetail(
        rows: List<RunToolRow>,
        body: String = "",
        latestRunState: RunPresentationState = RunPresentationState.RUNNING,
        streaming: Boolean = true,
    ): SessionDetailState =
        details(
            toolProgressEvents = true,
            content =
                content(
                    latestRun = Run(runId, sessionId, latestRunState.name.lowercase()),
                    latestRunState = latestRunState,
                    activeResponse =
                        SessionMessageUiState(
                            id = "active-response:${runId.value}",
                            role = "assistant",
                            content = body.takeIf(String::isNotEmpty),
                            runId = runId,
                            runState = latestRunState,
                            isStreaming = streaming,
                            transcriptRows = rows.map(RunToolRow::toTranscriptRow),
                        ),
                ),
        )

    private const val SHELL_ARGUMENT = "rg -n \"tool_call_id\" feature/entry | head -20"

    private const val REASONING_PREVIEW =
        "The failure names verifyRoborazziDebug, so the drift is in the transcript baselines. " +
            "Read the manifest before re-recording, then re-record only the drifted set."

    private const val REASONING_ANSWER = "Two checks failed. The app builds; the gate stops the release."

    private const val SUBAGENT_KEY = "sub-researcher"

    private const val UNLABELLED_SUBAGENT_KEY = "sub-unlabelled"

    private const val SUBAGENT_GOAL =
        "Scan the parser tree for the tool_call_id default and report every read site."

    private const val SUBAGENT_RESULT = "4 read sites, no default found"

    private const val CAPPED_PREVIEW =
        "12 files match. The reducer builds the row key from tool_call_id when the event carries it and " +
            "from the per-Run sequence when it does not; a replayed event reconciles to the same row. Every " +
            "read site keys the collapsed row by that id, and a settled row does not re-render on later ticks. " +
            "The capability gate reads tool_progress_events before any row is built, so an older Gateway " +
            "leaves the transcript exactly as it is today. The parser accepts both payload shapes and the " +
            "fixture set pins both. No further output is available to the client, which is the reason the cap " +
            "is stated instead of a link the row cannot honour."
}
