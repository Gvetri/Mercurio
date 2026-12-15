package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.ModelCatalog
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface

/**
 * Fetches the model catalog once the picker becomes relevant on an advertised row:
 * the fetch runs at most once per armed picker state — each new connection and each
 * re-verified connection re-arms it — and any failure lands as
 * [ModelPickerUiState.catalogFetchFailed] — control hidden, connection untouched.
 */
internal suspend fun EntryStateHolder.maybeFetchModelCatalog() {
    val request =
        applyStateChange {
            val state = mutableUiState.value
            val picker = state.sessionList?.modelPicker
            val surface = picker?.catalogSurface
            if (picker?.catalogFetchNeeded != true || surface == null) {
                null
            } else {
                claimModelCatalogFetch(state.endpoint, surface)
            }
        }
    if (request != null) {
        scope.launch { runModelCatalogFetch(request) }
    }
}

private fun EntryStateHolder.claimModelCatalogFetch(
    endpoint: String,
    surface: ModelCatalogSurface,
): ModelCatalogFetchRequest? {
    val port = catalogGateway
    if (port == null) {
        updateModelPicker { it.copy(catalogFetchFailed = true) }
        return null
    }
    updateModelPicker { it.copy(isFetchingCatalog = true) }
    return ModelCatalogFetchRequest(port, endpoint, surface, connectionGeneration)
}

internal suspend fun EntryStateHolder.runModelCatalogFetch(request: ModelCatalogFetchRequest) {
    val catalog =
        try {
            request.port.fetchModelCatalog(request.surface)
        } catch (error: CancellationException) {
            throw error
        } catch (_: GatewayException) {
            null
        } catch (_: Exception) {
            null
        }
    applyModelCatalogResult(request, catalog)
}

internal suspend fun EntryStateHolder.applyModelCatalogResult(
    request: ModelCatalogFetchRequest,
    catalog: ModelCatalog?,
) {
    applyStateChange {
        val state = mutableUiState.value
        if (connectionGeneration == request.connectionGeneration && state.endpoint == request.endpoint) {
            val connectionId = connectionScopeId()
            updateModelPicker {
                ModelPickerUiState(
                    capabilityKnown = true,
                    catalogSurface = request.surface,
                    catalog = catalog,
                    catalogFetchFailed = catalog == null,
                    selection = modelSelectionStore.read(connectionId),
                    favorites = modelSelectionStore.favorites(connectionId),
                    recents = modelSelectionStore.recents(connectionId),
                )
            }
        }
    }
}

/**
 * Applies a picker-state transform. Every caller runs on the state-change lane: the picker events
 * arrive through `onEvent`, and the catalog-fetch path claims and applies its result inside
 * `applyStateChange`.
 */
internal fun EntryStateHolder.updateModelPicker(transform: (ModelPickerUiState) -> ModelPickerUiState) {
    val state = mutableUiState.value
    val sessionList = state.sessionList ?: return
    mutableUiState.value = state.copy(sessionList = sessionList.copy(modelPicker = transform(sessionList.modelPicker)))
}
