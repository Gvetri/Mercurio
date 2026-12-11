package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.domain.CodeFont
import org.mercurio.client.feature.entry.domain.CodeScale
import org.mercurio.client.feature.entry.domain.ImageLoadingSettingsStore
import org.mercurio.client.feature.entry.domain.InstallSource
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.TextFont
import org.mercurio.client.feature.entry.domain.TextScale
import org.mercurio.client.feature.entry.domain.TextSettings
import org.mercurio.client.feature.entry.domain.TextSettingsStore
import org.mercurio.client.feature.entry.domain.TextSpacing

class EntryStateHolderSettingsTest {
    @Test
    fun opening_settings_keeps_the_loaded_session_list_and_query() =
        runTest {
            val gateway = FakeSessionGateway()
            gateway.enqueueList(SessionPage(listOf(entrySession("session-one", "Listed title")), null))
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ ->
                        clientManifestCapabilities()
                    },
                    gateway = gateway,
                )

            try {
                verify(holder)
                awaitSessions(holder, "session-one")
                holder.onEvent(EntryUiEvent.SessionSearchQueryChanged("Listed"))

                holder.onEvent(EntryUiEvent.OpenSettingsClicked)

                val state = holder.uiState.value
                assertTrue(state.isSettingsOpen)
                val list = requireNotNull(state.sessionList)
                assertEquals("Listed", list.searchQuery)
                assertEquals("Listed title", list.visibleSessions.single().title)
            } finally {
                holder.close()
            }
        }

    @Test
    fun closing_settings_restores_the_session_list_without_a_new_request() =
        runTest {
            val gateway = FakeSessionGateway()
            gateway.enqueueList(SessionPage(listOf(entrySession("session-one", "Listed title")), null))
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ ->
                        clientManifestCapabilities()
                    },
                    gateway = gateway,
                )

            try {
                verify(holder)
                awaitSessions(holder, "session-one")
                holder.onEvent(EntryUiEvent.SessionSearchQueryChanged("Listed"))
                val requestsAfterLoad = gateway.listRequests.size

                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(EntryUiEvent.CloseSettingsClicked)

                val state = holder.uiState.value
                assertFalse(state.isSettingsOpen)
                val list = requireNotNull(state.sessionList)
                assertEquals("Listed", list.searchQuery)
                assertEquals("Listed title", list.visibleSessions.single().title)
                assertEquals(requestsAfterLoad, gateway.listRequests.size)
            } finally {
                holder.close()
            }
        }

    @Test
    fun opening_settings_requires_a_connected_session_surface() {
        val holder =
            EntryStateHolder(
                initialState = EntryState(isGatewayConnectionConfigured = false),
            )

        try {
            holder.onEvent(EntryUiEvent.OpenSettingsClicked)

            assertFalse(holder.uiState.value.isSettingsOpen)
        } finally {
            holder.close()
        }
    }

    @Test
    fun opening_settings_is_rejected_while_creation_is_submitting() =
        runTest {
            val created = entrySession("created", title = "Created")
            val createStarted = CompletableDeferred<Unit>()
            val createRelease = CompletableDeferred<Unit>()
            val gateway = ScriptedCreateGateway(entrySession("session-one", title = "Listed title"), created)
            gateway.onCreate = {
                createStarted.complete(Unit)
                createRelease.await()
            }
            val holder = scriptedHolder(gateway)

            try {
                verifyScripted(holder)
                holder.onEvent(EntryUiEvent.CreateSessionClicked)
                createStarted.await()
                assertTrue(requireNotNull(holder.uiState.value.sessionList).createSession != null)

                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.awaitStateChangesApplied()

                assertFalse(holder.uiState.value.isSettingsOpen)
            } finally {
                gateway.onCreate = null
                createRelease.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun auto_load_defaults_on_when_no_decision_is_stored() {
        val holder =
            EntryStateHolder(
                initialState = EntryState(),
                dependencies =
                    EntryStateHolderDependencies(
                        imageLoadingSettingsStore = FakeImageLoadingSettingsStore(),
                    ),
            )

        try {
            assertTrue(holder.uiState.value.autoLoadImages)
        } finally {
            holder.close()
        }
    }

    @Test
    fun removing_the_connection_keeps_media_and_build_metadata() {
        val store = FakeImageLoadingSettingsStore(enabled = true)
        val holder =
            EntryStateHolder(
                initialState =
                    EntryState(
                        isGatewayConnectionConfigured = true,
                        buildNumber = 412L,
                        installSource = InstallSource.GOOGLE_PLAY,
                    ),
                dependencies = EntryStateHolderDependencies(imageLoadingSettingsStore = store),
            )

        try {
            holder.onEvent(EntryUiEvent.AutoLoadImagesToggleClicked)
            runBlocking { holder.awaitStateChangesApplied() }
            assertFalse(holder.uiState.value.autoLoadImages)

            holder.releaseGatewayConnection()

            val state = holder.uiState.value
            assertFalse(state.autoLoadImages)
            assertEquals(412L, state.buildNumber)
            assertEquals(InstallSource.GOOGLE_PLAY, state.installSource)
        } finally {
            holder.close()
        }
    }

    @Test
    fun the_auto_load_switch_persists_and_updates_the_surface() {
        val store = FakeImageLoadingSettingsStore(enabled = false)
        val holder =
            EntryStateHolder(
                initialState = EntryState(),
                dependencies = EntryStateHolderDependencies(imageLoadingSettingsStore = store),
            )

        try {
            assertFalse(holder.uiState.value.autoLoadImages)
            holder.onEvent(EntryUiEvent.AutoLoadImagesToggleClicked)
            runBlocking { holder.awaitStateChangesApplied() }
            assertTrue(holder.uiState.value.autoLoadImages)
            assertTrue(store.loadEnabled())
            holder.onEvent(EntryUiEvent.AutoLoadImagesToggleClicked)
            runBlocking { holder.awaitStateChangesApplied() }
            assertFalse(holder.uiState.value.autoLoadImages)
            assertFalse(store.loadEnabled())
        } finally {
            holder.close()
        }
    }

    @Test
    fun a_stored_text_selection_lands_in_the_initial_state_before_any_composition() {
        val store =
            FakeTextSettingsStore(TextSettings(textFont = TextFont.PlexMono, spacing = TextSpacing.Relaxed))
        val holder =
            EntryStateHolder(
                initialState = EntryState(),
                dependencies = EntryStateHolderDependencies(textSettingsStore = store),
            )

        try {
            assertEquals(TextFont.PlexMono, holder.uiState.value.textSettings.textFont)
            assertEquals(TextSpacing.Relaxed, holder.uiState.value.textSettings.spacing)
        } finally {
            holder.close()
        }
    }

    @Test
    fun a_stored_text_selection_lands_in_the_state_through_the_startup_load_path() {
        val store =
            FakeTextSettingsStore(TextSettings(textFont = TextFont.PlexMono, spacing = TextSpacing.Relaxed))
        val holder =
            EntryStateHolder(
                initialState = EntryState(),
                dependencies =
                    EntryStateHolderDependencies(
                        textSettingsStore = store,
                        loadEntryState = { EntryState() },
                    ),
            )

        try {
            runBlocking { holder.startupApplied.await() }
            assertEquals(TextFont.PlexMono, holder.uiState.value.textSettings.textFont)
            assertEquals(TextSpacing.Relaxed, holder.uiState.value.textSettings.spacing)
        } finally {
            holder.close()
        }
    }

    @Test
    fun changing_each_text_value_updates_the_state_and_persists_the_selection() =
        runTest {
            val store = FakeTextSettingsStore()
            val holder = holderWithTextStore(store)

            try {
                holder.onEvent(EntryUiEvent.TextFontChanged(TextFont.SystemSans))
                holder.onEvent(EntryUiEvent.CodeFontChanged(CodeFont.SystemMono))
                holder.onEvent(EntryUiEvent.TextScaleChanged(TextScale.OneHundredForty))
                holder.onEvent(EntryUiEvent.CodeScaleChanged(CodeScale.OneHundredTwelve))
                holder.onEvent(EntryUiEvent.TextSpacingChanged(TextSpacing.Compact))
                awaitStateChangesApplied(holder)

                assertEquals(
                    TextSettings(
                        textFont = TextFont.SystemSans,
                        codeFont = CodeFont.SystemMono,
                        textScale = TextScale.OneHundredForty,
                        codeScale = CodeScale.OneHundredTwelve,
                        spacing = TextSpacing.Compact,
                    ),
                    holder.uiState.value.textSettings,
                )
                assertEquals(5, store.saveCount)
                assertEquals(holder.uiState.value.textSettings, store.load())
            } finally {
                holder.close()
            }
        }

    @Test
    fun resetting_writes_all_five_defaults_in_one_transition_and_one_save() =
        runTest {
            val store = FakeTextSettingsStore(TextSettings(textScale = TextScale.OneHundredTwentyFive))
            val holder = holderWithTextStore(store)

            try {
                holder.onEvent(EntryUiEvent.ResetTextSettingsClicked)
                awaitStateChangesApplied(holder)

                assertEquals(TextSettings(), holder.uiState.value.textSettings)
                assertEquals(1, store.saveCount)
                assertEquals(TextSettings(), store.load())
            } finally {
                holder.close()
            }
        }

    @Test
    fun the_text_settings_flow_never_touches_the_gateway() =
        runTest {
            val gateway = FakeSessionGateway()
            gateway.enqueueList(SessionPage(listOf(entrySession("session-one", "Listed title")), null))
            val store = FakeTextSettingsStore()
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ ->
                        clientManifestCapabilities()
                    },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(textSettingsStore = store),
                )

            try {
                verify(holder)
                awaitSessions(holder, "session-one")
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                val requestsAfterOpen = gateway.listRequests.size

                holder.onEvent(EntryUiEvent.TextFontChanged(TextFont.PlexMono))
                holder.onEvent(EntryUiEvent.TextScaleChanged(TextScale.Ninety))
                awaitStateChangesApplied(holder)
                assertEquals(
                    TextSettings(textFont = TextFont.PlexMono, textScale = TextScale.Ninety),
                    holder.uiState.value.textSettings,
                )

                holder.onEvent(EntryUiEvent.ResetTextSettingsClicked)
                awaitStateChangesApplied(holder)

                assertEquals(requestsAfterOpen, gateway.listRequests.size)
                assertEquals(TextSettings(), holder.uiState.value.textSettings)
                assertEquals(TextSettings(), store.load())
            } finally {
                holder.close()
            }
        }

    private fun holderWithTextStore(store: FakeTextSettingsStore): EntryStateHolder =
        EntryStateHolder(
            initialState = EntryState(),
            dependencies = EntryStateHolderDependencies(textSettingsStore = store),
        )

    private suspend fun awaitStateChangesApplied(holder: EntryStateHolder) {
        holder.awaitStateChangesApplied()
    }
}

private class FakeImageLoadingSettingsStore(
    private var enabled: Boolean = true,
) : ImageLoadingSettingsStore {
    override fun loadEnabled(): Boolean = enabled

    override fun saveEnabled(enabled: Boolean) {
        this.enabled = enabled
    }
}

private class FakeTextSettingsStore(
    private var settings: TextSettings = TextSettings(),
) : TextSettingsStore {
    var saveCount = 0
        private set

    override fun load(): TextSettings = settings

    override fun save(settings: TextSettings) {
        this.settings = settings
        saveCount++
    }
}
