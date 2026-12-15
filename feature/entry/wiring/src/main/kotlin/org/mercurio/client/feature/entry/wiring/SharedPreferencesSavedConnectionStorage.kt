package org.mercurio.client.feature.entry.wiring

import android.content.Context
import org.mercurio.client.feature.entry.data.SavedConnectionStorage

class SharedPreferencesSavedConnectionStorage(
    context: Context,
) : SavedConnectionStorage {
    private val preferences =
        context.applicationContext.getSharedPreferences(
            PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        )

    override fun read(): String? = preferences.getString(CATALOG_KEY, null)

    override fun write(value: String) {
        check(preferences.edit().putString(CATALOG_KEY, value).commit()) {
            "Could not persist the saved Gateway connections."
        }
    }

    override fun clear() {
        check(preferences.edit().remove(CATALOG_KEY).commit()) {
            "Could not remove the saved Gateway connections."
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "gateway_connections"
        const val CATALOG_KEY = "catalog"
    }
}
