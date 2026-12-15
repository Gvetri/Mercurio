package org.mercurio.client.feature.entry.data

class InMemorySavedConnectionStorage(
    var value: String? = null,
) : SavedConnectionStorage {
    var readFailure: RuntimeException? = null
    var writeFailure: RuntimeException? = null
    var writes: Int = 0
        private set

    override fun read(): String? {
        readFailure?.let { failure -> throw failure }
        return value
    }

    override fun write(value: String) {
        writeFailure?.let { failure -> throw failure }
        writes += 1
        this.value = value
    }

    override fun clear() {
        value = null
    }
}
