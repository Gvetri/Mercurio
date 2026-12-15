package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSelectionStoreTest {
    @Test
    fun the_in_memory_default_holds_no_selection_no_favorites_and_no_recents() {
        val connectionId = ConnectionId.forConnection("https://gateway.example", "default")

        assertTrue(NoOpModelSelectionStore is ModelSelectionStore)
        assertNull(NoOpModelSelectionStore.read(connectionId))
        assertTrue(NoOpModelSelectionStore.favorites(connectionId).isEmpty())
        assertTrue(NoOpModelSelectionStore.recents(connectionId).isEmpty())

        NoOpModelSelectionStore.migrateLegacyEndpoint("https://gateway.example", connectionId)
        NoOpModelSelectionStore.write(connectionId, ModelSelection(model = "any-model", effort = "high"))
        NoOpModelSelectionStore.setFavorite(connectionId, "any-model", favorite = true)
        NoOpModelSelectionStore.recordUse(connectionId, "any-model")
        NoOpModelSelectionStore.clear(connectionId)
        NoOpModelSelectionStore.clearForConnection(connectionId)

        assertNull(NoOpModelSelectionStore.read(connectionId))
        assertTrue(NoOpModelSelectionStore.favorites(connectionId).isEmpty())
        assertTrue(NoOpModelSelectionStore.recents(connectionId).isEmpty())
    }

    @Test
    fun a_selection_carries_the_model_and_keeps_the_effort_optional() {
        val bare = ModelSelection(model = "deepseek-v4-flash")
        val combined = ModelSelection(model = "deepseek-v4-flash", effort = "medium")

        assertEquals("deepseek-v4-flash", bare.model)
        assertNull(bare.effort)
        assertEquals("medium", combined.effort)
    }

    @Test
    fun a_written_selection_round_trips_through_a_fake_store() {
        val store = RecordingSelectionStore()
        val connectionId = ConnectionId.forConnection("https://gateway.example", "default")

        store.write(connectionId, ModelSelection("deepseek-v4-flash", "medium"))

        assertEquals(ModelSelection("deepseek-v4-flash", "medium"), store.read(connectionId))
        store.clear(connectionId)
        assertNull(store.read(connectionId))
    }

    private class RecordingSelectionStore : ModelSelectionStore {
        private var selection: ModelSelection? = null

        override fun read(connectionId: ConnectionId): ModelSelection? = selection

        override fun write(
            connectionId: ConnectionId,
            selection: ModelSelection,
        ) {
            this.selection = selection
        }

        override fun clear(connectionId: ConnectionId) {
            selection = null
        }

        override fun favorites(connectionId: ConnectionId): Set<String> = emptySet()

        override fun setFavorite(
            connectionId: ConnectionId,
            modelId: String,
            favorite: Boolean,
        ) = Unit

        override fun recents(connectionId: ConnectionId): List<String> = emptyList()

        override fun recordUse(
            connectionId: ConnectionId,
            modelId: String,
        ) = Unit
    }
}
