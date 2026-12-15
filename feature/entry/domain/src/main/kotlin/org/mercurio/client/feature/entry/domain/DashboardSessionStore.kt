package org.mercurio.client.feature.entry.domain

/**
 * Process-local boundary for the dashboard sessions of every instance. Each session lives under
 * the instance key, so one phone keeps one session per instance and logging out of one leaves the
 * others untouched.
 */
interface DashboardSessionStore {
    fun load(instanceKey: String): DashboardSession?

    fun save(
        instanceKey: String,
        session: DashboardSession,
    )

    fun clear(instanceKey: String)

    fun migrate(
        fromKey: String,
        toKey: String,
    ) {
        if (fromKey == toKey) return
        val session = load(fromKey) ?: return
        save(toKey, session)
        clear(fromKey)
    }
}
