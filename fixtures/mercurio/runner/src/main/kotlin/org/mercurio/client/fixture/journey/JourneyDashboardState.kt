package org.mercurio.client.fixture.journey

import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal data class JourneyDashboardPendingCode(
    val codeChallenge: String,
    val provider: String,
)

internal data class JourneyDashboardSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Int,
    val provider: String,
    val userId: String,
)

internal class JourneyDashboardState(
    val config: JourneyDashboardConfig,
) {
    private val lock = ReentrantLock()
    private val codeCounter = AtomicInteger(0)
    private val accessTokenCounter = AtomicInteger(0)
    private val refreshTokenCounter = AtomicInteger(0)
    private val profileReads = AtomicInteger(0)
    private val pendingCodes = ConcurrentHashMap<String, JourneyDashboardPendingCode>()
    private val sessions = ConcurrentHashMap<String, JourneyDashboardSession>()
    private val refreshTokens = ConcurrentHashMap<String, String>()

    fun mintCode(
        codeChallenge: String,
        provider: String,
    ): String {
        val code = "synthetic-dashboard-code-${codeCounter.incrementAndGet()}"
        pendingCodes[code] = JourneyDashboardPendingCode(codeChallenge, provider)
        return code
    }

    fun exchangeCode(
        code: String,
        codeVerifier: String,
    ): JourneyDashboardSession? {
        val pending = pendingCodes.remove(code)
        if (pending == null || !pkceMatches(codeVerifier, pending.codeChallenge)) {
            return null
        }
        return lock.withLock { createSession(pending.provider) }
    }

    fun refresh(refreshToken: String): JourneyDashboardSession? =
        lock.withLock {
            val accessToken = refreshTokens.remove(refreshToken)
            val existing = accessToken?.let { token -> sessions.remove(token) }
            existing?.let { session -> createSession(session.provider) }
        }

    fun sessionFor(accessToken: String?): JourneyDashboardSession? = accessToken?.let { token -> sessions[token] }

    fun logout(
        accessToken: String?,
        refreshToken: String?,
    ) {
        lock.withLock {
            val session = accessToken?.let { token -> sessions[token] }
            if (session != null) {
                sessions.remove(session.accessToken)
                refreshTokens.remove(session.refreshToken)
            }
            val mappedAccess = refreshToken?.let { token -> refreshTokens.remove(token) }
            if (mappedAccess != null) {
                sessions.remove(mappedAccess)
            }
        }
    }

    fun noteProfileRead() {
        val reads = profileReads.incrementAndGet()
        val threshold = config.expireAfterProfileReads
        if (threshold != null && reads >= threshold) {
            expireAllSessions()
        }
    }

    fun expireAllSessions() {
        lock.withLock {
            sessions.clear()
            refreshTokens.clear()
        }
    }

    private fun createSession(provider: String): JourneyDashboardSession {
        val session =
            JourneyDashboardSession(
                accessToken = "synthetic-dashboard-at-${accessTokenCounter.incrementAndGet()}",
                refreshToken = "synthetic-dashboard-rt-${refreshTokenCounter.incrementAndGet()}",
                expiresAt = config.expiresAt,
                provider = provider,
                userId = config.userId,
            )
        sessions[session.accessToken] = session
        refreshTokens[session.refreshToken] = session.accessToken
        return session
    }
}

internal fun pkceChallenge(codeVerifier: String): String =
    Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(
            MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.toByteArray(Charsets.US_ASCII)),
        )

private fun pkceMatches(
    codeVerifier: String,
    codeChallenge: String,
): Boolean = codeVerifier.isNotEmpty() && pkceChallenge(codeVerifier) == codeChallenge
