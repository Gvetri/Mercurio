package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardSessionStore

internal class FakeDashboardSessionStore : DashboardSessionStore {
    private val sessions = mutableMapOf<String, DashboardSession>()
    val clearedKeys = mutableListOf<String>()

    override fun load(instanceKey: String): DashboardSession? = sessions[instanceKey]

    override fun save(
        instanceKey: String,
        session: DashboardSession,
    ) {
        sessions[instanceKey] = session
    }

    override fun clear(instanceKey: String) {
        clearedKeys += instanceKey
        sessions.remove(instanceKey)
    }
}
