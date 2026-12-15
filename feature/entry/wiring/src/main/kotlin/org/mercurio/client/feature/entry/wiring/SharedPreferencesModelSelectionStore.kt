package org.mercurio.client.feature.entry.wiring

import android.content.Context
import android.util.Base64
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import java.nio.charset.StandardCharsets

/**
 * Persists the per-connection Run model override, favorite model IDs, and recently used
 * model IDs in the same SharedPreferences tier as the composer drafts. Records are
 * namespaced by the connection id so selections never leak across connections, even on one
 * host; a cleared override returns submissions to the server default.
 */
class SharedPreferencesModelSelectionStore(
    context: Context,
) : ModelSelectionStore {
    private val preferences =
        context.applicationContext.getSharedPreferences(
            PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        )

    override fun read(connectionId: ConnectionId): ModelSelection? {
        val model = preferences.getString(ModelSelectionKeys.modelKey(connectionId), null) ?: return null
        return ModelSelection(
            model = model,
            effort = preferences.getString(ModelSelectionKeys.effortKey(connectionId), null),
        )
    }

    override fun write(
        connectionId: ConnectionId,
        selection: ModelSelection,
    ) {
        val editor = preferences.edit().putString(ModelSelectionKeys.modelKey(connectionId), selection.model)
        val effort = selection.effort
        if (effort == null) {
            editor.remove(ModelSelectionKeys.effortKey(connectionId))
        } else {
            editor.putString(ModelSelectionKeys.effortKey(connectionId), effort)
        }
        editor.apply()
    }

    override fun clear(connectionId: ConnectionId) {
        removePrefixed(ModelSelectionKeys.selectionNamespacePrefix(connectionId))
    }

    override fun favorites(connectionId: ConnectionId): Set<String> =
        preferences.getStringSet(ModelSelectionKeys.favoritesKey(connectionId), emptySet())?.toSet().orEmpty()

    override fun setFavorite(
        connectionId: ConnectionId,
        modelId: String,
        favorite: Boolean,
    ) {
        val updated =
            favorites(connectionId).toMutableSet().apply {
                if (favorite) add(modelId) else remove(modelId)
            }
        preferences.edit().putStringSet(ModelSelectionKeys.favoritesKey(connectionId), updated).apply()
    }

    override fun recents(connectionId: ConnectionId): List<String> =
        preferences
            .getString(ModelSelectionKeys.recentsKey(connectionId), null)
            ?.split(ModelSelectionKeys.RECENT_SEPARATOR)
            ?.filter(String::isNotEmpty)
            ?.map(ModelSelectionKeys::decodePart)
            .orEmpty()

    override fun recordUse(
        connectionId: ConnectionId,
        modelId: String,
    ) {
        val updated =
            (listOf(modelId) + recents(connectionId).filterNot { it == modelId })
                .take(ModelSelectionKeys.MAX_RECENT_MODELS)
        preferences
            .edit()
            .putString(
                ModelSelectionKeys.recentsKey(connectionId),
                updated.joinToString(
                    ModelSelectionKeys.RECENT_SEPARATOR,
                    transform = ModelSelectionKeys::encodePart,
                ),
            )
            .apply()
    }

    override fun clearForConnection(connectionId: ConnectionId) {
        ModelSelectionKeys.connectionPrefixes(connectionId).forEach(::removePrefixed)
    }

    override fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) {
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        val targetNamespace = connectionStorageNamespace(connectionId)
        val editor = preferences.edit()
        var changed = false
        preferences.all.forEach { (key, value) ->
            val targetKey = ModelSelectionKeys.migratedKey(key, legacyNamespace, targetNamespace) ?: return@forEach
            if (!preferences.contains(targetKey)) {
                when (value) {
                    is String -> editor.putString(targetKey, value)
                    is Set<*> -> editor.putStringSet(targetKey, value.filterIsInstance<String>().toSet())
                }
            }
            editor.remove(key)
            changed = true
        }
        if (changed) {
            check(editor.commit()) {
                "Could not migrate the persisted model selection records."
            }
        }
    }

    private fun removePrefixed(prefix: String) {
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        check(editor.commit()) {
            "Could not remove the persisted model selection records."
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "gateway_model_selection"
    }
}

private object ModelSelectionKeys {
    const val MAX_RECENT_MODELS = 10
    const val RECENT_SEPARATOR = "\n"

    private const val SELECTION_RECORDS = "selection"
    private const val FAVORITES_RECORDS = "favorites"
    private const val RECENTS_RECORDS = "recents"
    private const val MODEL_RECORD = "model"
    private const val EFFORT_RECORD = "effort"
    private const val IDS_RECORD = "ids"

    fun selectionNamespacePrefix(connectionId: ConnectionId) =
        "$SELECTION_RECORDS.${connectionNamespace(connectionId)}."

    fun modelKey(connectionId: ConnectionId) = "${selectionNamespacePrefix(connectionId)}$MODEL_RECORD"

    fun effortKey(connectionId: ConnectionId) = "${selectionNamespacePrefix(connectionId)}$EFFORT_RECORD"

    fun favoritesKey(connectionId: ConnectionId) = "$FAVORITES_RECORDS.${connectionNamespace(connectionId)}.$IDS_RECORD"

    fun recentsKey(connectionId: ConnectionId) = "$RECENTS_RECORDS.${connectionNamespace(connectionId)}.$IDS_RECORD"

    fun connectionPrefixes(connectionId: ConnectionId): List<String> {
        val namespace = connectionNamespace(connectionId)
        return recordPrefixes(namespace)
    }

    fun migratedKey(
        key: String,
        legacyNamespace: String,
        targetNamespace: String,
    ): String? {
        val category =
            recordCategories.firstOrNull { candidate -> key.startsWith("$candidate.$legacyNamespace.") }
                ?: return null
        val legacyPrefix = "$category.$legacyNamespace."
        return "$category.$targetNamespace.${key.removePrefix(legacyPrefix)}"
    }

    fun encodePart(value: String): String =
        Base64.encodeToString(value.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    fun decodePart(value: String): String = String(Base64.decode(value, Base64.NO_WRAP), StandardCharsets.UTF_8)

    private fun recordPrefixes(namespace: String): List<String> =
        recordCategories.map { category -> "$category.$namespace." }

    private val recordCategories = listOf(SELECTION_RECORDS, FAVORITES_RECORDS, RECENTS_RECORDS)

    private fun connectionNamespace(connectionId: ConnectionId): String = connectionStorageNamespace(connectionId)
}
