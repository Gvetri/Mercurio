package org.mercurio.client.feature.entry.wiring

import android.content.Context
import android.util.Base64
import org.mercurio.client.feature.entry.data.RunRecoveryStorage
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.connectionStorageNamespace
import org.mercurio.client.feature.entry.domain.isValid
import org.mercurio.client.feature.entry.domain.legacyEndpointStorageNamespace
import java.nio.charset.StandardCharsets

/** Android-only persistence bridge; registry behavior remains in the JVM data module. */
class SharedPreferencesRunRecoveryStorage(
    context: Context,
    private val connectionProvider: () -> ConnectionId?,
) : RunRecoveryStorage {
    private val preferences =
        context.applicationContext.getSharedPreferences(
            PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        )

    override fun load(): Set<RunRecoveryEntry> =
        preferences
            .getStringSet(entriesKey(), emptySet())
            .orEmpty()
            .mapNotNull(::decode)
            .filter(RunRecoveryEntry::isValid)
            .toSet()

    override fun save(entries: Set<RunRecoveryEntry>) {
        check(
            preferences
                .edit()
                .putStringSet(entriesKey(), entries.filter(RunRecoveryEntry::isValid).map(::encode).toSet())
                .commit(),
        ) { "Could not persist Gateway Run recovery metadata." }
    }

    override fun clear() {
        check(preferences.edit().remove(entriesKey()).commit()) {
            "Could not remove Gateway Run recovery metadata."
        }
    }

    override fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) {
        val legacyKey = "$ENTRIES_KEY.${legacyEndpointScopeNamespace(endpoint)}"
        val legacyEntries = preferences.getStringSet(legacyKey, null) ?: return
        val targetKey = entriesKey(connectionId)
        val existingEntries = preferences.getStringSet(targetKey, emptySet()).orEmpty()
        check(
            preferences
                .edit()
                .putStringSet(targetKey, existingEntries + legacyEntries)
                .remove(legacyKey)
                .commit(),
        ) { "Could not migrate Gateway Run recovery metadata." }
    }

    private fun encode(entry: RunRecoveryEntry): String =
        "${encode(entry.sessionId.value)}.${encode(entry.runId.value)}"

    private fun decode(value: String): RunRecoveryEntry? {
        val parts = value.split('.', limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            RunRecoveryEntry(
                sessionId = SessionId(decodePart(parts[0])),
                runId = RunId(decodePart(parts[1])),
            )
        }.getOrNull()
    }

    private fun encode(value: String): String =
        Base64.encodeToString(value.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    private fun decodePart(value: String): String =
        Base64.decode(value, Base64.NO_WRAP).toString(StandardCharsets.UTF_8)

    private fun entriesKey(): String = entriesKey(connectionProvider())

    private fun entriesKey(connectionId: ConnectionId?): String = "$ENTRIES_KEY.${connectionIdsNamespace(connectionId)}"

    private fun connectionIdsNamespace(connectionId: ConnectionId?): String =
        connectionId?.let(::connectionStorageNamespace) ?: UNBOUND_NAMESPACE

    private companion object {
        const val PREFERENCES_NAME = "gateway_run_recovery"
        const val ENTRIES_KEY = "entries"
        const val UNBOUND_ENDPOINT = "unbound"
        val UNBOUND_NAMESPACE: String = legacyEndpointStorageNamespace(UNBOUND_ENDPOINT)
    }
}
