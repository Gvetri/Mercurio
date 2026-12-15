package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.mercurio.client.feature.entry.application.DashboardSignInResult
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignInToDashboardRequest
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardSessionStore
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.fixture.journey.JourneyDashboardConfig
import org.mercurio.client.fixture.journey.JourneyDashboardGatewayMode
import org.mercurio.client.fixture.journey.JourneyDashboardProcess
import org.mercurio.client.fixture.journey.JourneyDashboardProfile

internal const val DASHBOARD_FIXTURE_INSTALL_ID = "synthetic-install-1"

internal class InMemoryDashboardSessionStore : DashboardSessionStore {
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

internal fun dashboardFixtureConfig(): JourneyDashboardConfig =
    JourneyDashboardConfig(
        installId = DASHBOARD_FIXTURE_INSTALL_ID,
        version = "2.4.0",
        releaseDate = "2026-12-15",
        gatewayRunning = true,
        gatewayState = "running",
        gatewayMode = JourneyDashboardGatewayMode.MULTIPLEX,
        profiles =
            listOf(
                JourneyDashboardProfile(
                    name = "default",
                    isDefault = true,
                    model = "claude-sonnet",
                    provider = "anthropic",
                    hasEnv = true,
                    skillCount = 3,
                    gatewayRunning = true,
                    description = "Primary profile",
                    descriptionAuto = true,
                    displayName = "Default",
                    distributionName = "mercurio",
                    distributionVersion = "2.4.0",
                    distributionSource = "registry",
                    hasAlias = true,
                ),
                JourneyDashboardProfile(
                    name = "records-dev",
                    gatewayRunning = true,
                    displayName = "Records Dev",
                ),
            ),
        authRequired = true,
        nativePkce = true,
    )

internal fun expectedDashboardProfiles(): List<DashboardProfile> =
    listOf(
        DashboardProfile(
            name = "default",
            isDefault = true,
            model = "claude-sonnet",
            provider = "anthropic",
            hasEnv = true,
            skillCount = 3,
            gatewayRunning = true,
            description = "Primary profile",
            descriptionAuto = true,
            displayName = "Default",
            distributionName = "mercurio",
            distributionVersion = "2.4.0",
            distributionSource = "registry",
            hasAlias = true,
        ),
        DashboardProfile(name = "records-dev", gatewayRunning = true, displayName = "Records Dev"),
    )

internal fun richDashboardFixtureConfig(): JourneyDashboardConfig =
    JourneyDashboardConfig(
        installId = DASHBOARD_FIXTURE_INSTALL_ID,
        version = "2.4.0",
        releaseDate = "2026-12-15",
        gatewayRunning = true,
        gatewayState = "running",
        gatewayMode = JourneyDashboardGatewayMode.MULTIPLEX,
        profiles =
            listOf(
                JourneyDashboardProfile(
                    name = "hermes-agent",
                    isDefault = true,
                    model = "claude-sonnet",
                    provider = "anthropic",
                    hasEnv = true,
                    skillCount = 4,
                    gatewayRunning = true,
                    description = "Main assistant profile",
                    displayName = "Hermes Agent",
                    hasAlias = true,
                ),
                JourneyDashboardProfile(
                    name = "records-dev",
                    model = "claude-sonnet",
                    gatewayRunning = true,
                    displayName = "Records Dev",
                ),
                JourneyDashboardProfile(
                    name = "background-sync",
                    gatewayRunning = false,
                    description = "Keeps the records in sync.",
                    displayName = "Background Sync",
                ),
            ),
        authRequired = true,
        nativePkce = true,
    )

internal fun expectedRichDashboardProfiles(): List<DashboardProfile> =
    listOf(
        DashboardProfile(
            name = "hermes-agent",
            isDefault = true,
            model = "claude-sonnet",
            provider = "anthropic",
            hasEnv = true,
            skillCount = 4,
            gatewayRunning = true,
            description = "Main assistant profile",
            displayName = "Hermes Agent",
            hasAlias = true,
        ),
        DashboardProfile(
            name = "records-dev",
            model = "claude-sonnet",
            gatewayRunning = true,
            displayName = "Records Dev",
        ),
        DashboardProfile(
            name = "background-sync",
            gatewayRunning = false,
            description = "Keeps the records in sync.",
            displayName = "Background Sync",
        ),
    )

internal fun <T> withDashboardFixture(
    config: JourneyDashboardConfig = dashboardFixtureConfig(),
    block: (JourneyDashboardProcess) -> T,
): T {
    val process = JourneyDashboardProcess.start(config)
    try {
        return block(process)
    } finally {
        process.stop()
    }
}

internal fun runDashboardSignIn(
    signIn: SignInToDashboard,
    request: SignInToDashboardRequest,
): DashboardSignInResult {
    var result: DashboardSignInResult? = null
    runTest { result = signIn.execute(request) }
    return requireNotNull(result)
}

internal fun syntheticBrowser(authorizeUrls: MutableList<String>): (String) -> Boolean =
    { url ->
        authorizeUrls += url
        runCatching { followAuthorizeRedirect(url) }.isSuccess
    }

private fun followAuthorizeRedirect(authorizeUrl: String) {
    val httpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    val authorizeRequest = Request.Builder().url(authorizeUrl).get().build()
    httpClient.newCall(authorizeRequest).execute().use { response ->
        check(response.code == 302) { "The authorize route did not answer a 302 redirect." }
        val location = requireNotNull(response.header("Location")) { "The authorize redirect has no Location." }
        val callbackRequest = Request.Builder().url(location).get().build()
        httpClient.newCall(callbackRequest).execute().use { callback ->
            check(callback.code == 200) { "The loopback callback did not answer 200." }
        }
    }
}

internal fun expireDashboardSessions(origin: String) {
    val httpClient = OkHttpClient.Builder().followRedirects(false).build()
    val request = Request.Builder().url("$origin/__fixture/dashboard/expire-sessions").post(EMPTY_BODY).build()
    httpClient.newCall(request).execute().use { response ->
        check(response.code == 200) { "The fixture expiry route did not answer 200." }
    }
}

internal fun storedConnectionRepository(): StoredGatewayConnectionRepository =
    StoredGatewayConnectionRepository(
        storage = InMemorySavedConnectionStorage(),
        credentialStore = InMemoryGatewayCredentialStore(),
        legacyRepository =
            DefaultGatewayConnectionRepository(
                InMemoryGatewayConnectionDataSource(),
                InMemoryGatewayCredentialStore(),
            ),
        normalizeEndpoint = ::normalizeGatewayEndpoint,
        clock = { FIXED_VERIFIED_AT_MILLIS },
    )

internal fun savedGatewayConnection(
    apiOrigin: String,
    credential: String,
): SavedGatewayConnection =
    SavedGatewayConnection(
        id = ConnectionId.forConnection(apiOrigin, "default"),
        machineLabel = SavedGatewayConnection.machineLabelFor(apiOrigin),
        instance = InstanceIdentity(installId = DASHBOARD_FIXTURE_INSTALL_ID, origin = apiOrigin),
        apiOrigin = apiOrigin,
        profileName = "default",
        credential = credential,
        lastVerifiedAtMillis = FIXED_VERIFIED_AT_MILLIS,
    )

private const val FIXED_VERIFIED_AT_MILLIS = 9_000L

private val EMPTY_BODY = "".toRequestBody(null)
