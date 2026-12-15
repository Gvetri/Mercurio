package org.mercurio.client.feature.entry.wiring

import android.content.Context
import android.util.Base64
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SessionDraftKey
import org.mercurio.client.feature.entry.domain.SessionDraftStore
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import java.nio.charset.StandardCharsets

/**
 * Persists the composer draft text for each Session so a failed submission or an app
 * restart can restore what the user typed. Only that text is stored, namespaced by the
 * connection id so drafts never leak across connections, even on one host.
 */
class SharedPreferencesSessionDraftStore(
    context: Context,
) : SessionDraftStore {
    private val preferences =
        context.applicationContext.getSharedPreferences(
            PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        )

    override fun read(key: SessionDraftKey): String? = preferences.getString(recordKey(key), null)

    override fun write(
        key: SessionDraftKey,
        text: String,
    ) {
        preferences.edit().putString(recordKey(key), text).apply()
    }

    override fun remove(key: SessionDraftKey) {
        check(preferences.edit().remove(recordKey(key)).commit()) {
            "Could not remove the persisted Session composer draft."
        }
    }

    override fun clearForConnection(connectionId: ConnectionId) {
        val prefix = "$RECORDS_KEY.${connectionStorageNamespace(connectionId)}."
        val editor = preferences.edit()
        preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        check(editor.commit()) {
            "Could not remove the persisted Session composer drafts."
        }
    }

    override fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) {
        val legacyPrefix = "$RECORDS_KEY.${legacyEndpointScopeNamespace(endpoint)}."
        val targetPrefix = "$RECORDS_KEY.${connectionStorageNamespace(connectionId)}."
        val editor = preferences.edit()
        var changed = false
        preferences.all.forEach { (key, value) ->
            if (!key.startsWith(legacyPrefix)) return@forEach
            val targetKey = targetPrefix + key.removePrefix(legacyPrefix)
            if (!preferences.contains(targetKey) && value is String) {
                editor.putString(targetKey, value)
            }
            editor.remove(key)
            changed = true
        }
        if (changed) {
            check(editor.commit()) {
                "Could not migrate the persisted Session composer drafts."
            }
        }
    }

    private fun recordKey(key: SessionDraftKey): String =
        "$RECORDS_KEY.${connectionStorageNamespace(key.connectionId)}.${encodePart(key.sessionId.value)}"

    private fun encodePart(value: String): String =
        Base64.encodeToString(value.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    private companion object {
        const val PREFERENCES_NAME = "gateway_session_drafts"
        const val RECORDS_KEY = "drafts"
    }
}
