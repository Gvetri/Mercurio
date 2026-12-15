package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ModelSelection

/**
 * Composer model-picker event handlers. Selection, effort, and favorites persist through
 * the per-connection [ModelSelectionStore]; recents are only recorded when a submission is
 * admitted (the #277 wiring), so a selection re-reads the store instead of writing it.
 * An effort without a selected model is unrepresentable: [ModelSelection] only carries
 * effort with its model, and the handler drops the event when no model is selected.
 */
internal fun EntryStateHolder.handleModelPickerEvent(event: EntryUiEvent.ModelPicker) {
    when (event) {
        is EntryUiEvent.ModelPickerClicked -> openModelPicker()
        is EntryUiEvent.ModelPickerDismissed -> closeModelPicker()
        is EntryUiEvent.ServerDefaultModelClicked -> clearModelSelection()
        is EntryUiEvent.ModelRowClicked -> selectModel(event.modelId)
        is EntryUiEvent.ModelEffortClicked -> selectModelEffort(event.effort)
        is EntryUiEvent.ModelFavoriteClicked -> setModelFavorite(event.modelId, event.favorite)
    }
}

private fun EntryStateHolder.openModelPicker() {
    refreshModelPickerFromStore()
    updateModelPicker { it.copy(isPickerOpen = true) }
}

private fun EntryStateHolder.closeModelPicker() = updateModelPicker { it.copy(isPickerOpen = false) }

private fun EntryStateHolder.selectModel(modelId: String) {
    val connectionId = connectionScopeId()
    val current = modelSelectionStore.read(connectionId)
    val next = current?.takeIf { it.model == modelId } ?: ModelSelection(modelId)
    modelSelectionStore.write(connectionId, next)
    refreshModelPickerFromStore()
}

private fun EntryStateHolder.selectModelEffort(effort: String) {
    val connectionId = connectionScopeId()
    val current = modelSelectionStore.read(connectionId)
    if (current != null) {
        modelSelectionStore.write(connectionId, current.copy(effort = effort))
        refreshModelPickerFromStore()
    }
}

private fun EntryStateHolder.clearModelSelection() {
    modelSelectionStore.clear(connectionScopeId())
    refreshModelPickerFromStore()
}

private fun EntryStateHolder.setModelFavorite(
    modelId: String,
    favorite: Boolean,
) {
    modelSelectionStore.setFavorite(connectionScopeId(), modelId, favorite)
    refreshModelPickerFromStore()
}

private fun EntryStateHolder.refreshModelPickerFromStore() {
    val connectionId = connectionScopeId()
    updateModelPicker {
        it.copy(
            selection = modelSelectionStore.read(connectionId),
            favorites = modelSelectionStore.favorites(connectionId),
            recents = modelSelectionStore.recents(connectionId),
        )
    }
}
