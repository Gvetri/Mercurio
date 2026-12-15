package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The standalone deterministic dashboard surface.
 *
 * Serves the public status probe, the session-gated profile list, the native PKCE login routes, and
 * the deterministic expiry control endpoint on its own loopback HTTP server. It uses no clock and no
 * randomness: every code and token comes from a per-process counter.
 */
class JourneyDashboardProcess private constructor(
    private val server: HttpServer,
    private val executor: ExecutorService,
    val endpoint: URI,
    private val state: JourneyDashboardState,
) {
    @Volatile
    private var serverStopped = false

    @Volatile
    var isRunning: Boolean = true
        private set

    fun expireAllSessions() {
        state.expireAllSessions()
    }

    fun stop() {
        if (!isRunning) {
            return
        }
        if (!serverStopped) {
            server.stop(0)
            serverStopped = true
        }
        executor.shutdownNow()
        check(executor.awaitTermination(1, TimeUnit.SECONDS)) {
            "Journey dashboard executor did not stop."
        }
        isRunning = false
    }

    companion object {
        fun start(
            config: JourneyDashboardConfig,
            port: Int = 0,
        ): JourneyDashboardProcess {
            val executor = Executors.newCachedThreadPool()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
            server.executor = executor
            val state = JourneyDashboardState(config)
            JourneyDashboardRouter.register(server, state, ::defaultDashboardBodyReader)
            server.start()
            return JourneyDashboardProcess(
                server = server,
                executor = executor,
                endpoint = URI.create("http://127.0.0.1:${server.address.port}"),
                state = state,
            )
        }
    }
}
