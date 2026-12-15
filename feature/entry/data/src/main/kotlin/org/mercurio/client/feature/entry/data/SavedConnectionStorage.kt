package org.mercurio.client.feature.entry.data

interface SavedConnectionStorage {
    fun read(): String?

    fun write(value: String)

    fun clear() = Unit
}
