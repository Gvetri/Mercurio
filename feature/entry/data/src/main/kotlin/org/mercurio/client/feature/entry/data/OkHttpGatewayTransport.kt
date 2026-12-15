package org.mercurio.client.feature.entry.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration

class OkHttpGatewayTransport(
    client: OkHttpClient = OkHttpClient(),
    eventStreamReadTimeout: Duration = DEFAULT_EVENT_STREAM_READ_TIMEOUT,
) : GatewayTransport {
    private val client =
        client
            .newBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    private val streamingClient =
        client
            .newBuilder()
            .readTimeout(eventStreamReadTimeout)
            .build()

    override fun execute(request: GatewayHttpRequest): GatewayHttpResponse =
        try {
            executeOnce(request)
        } catch (error: IOException) {
            if (request.method != GET_METHOD) throw error
            client.connectionPool.evictAll()
            executeOnce(request)
        }

    private fun executeOnce(request: GatewayHttpRequest): GatewayHttpResponse =
        client.newCall(request(request)).execute().use { response ->
            GatewayHttpResponse(
                statusCode = response.code,
                body = response.body.string(),
                headers = response.headers.toMultimap().mapValues { (_, values) -> values.lastOrNull().orEmpty() },
            )
        }

    override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream {
        val call = streamingClient.newCall(request(request))
        val response = call.execute()
        val source = response.body.source()

        val lines =
            sequence {
                try {
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        yield(line)
                    }
                } finally {
                    response.close()
                }
            }
        return GatewayEventStream(response.code, lines) { call.cancel() }
    }

    private fun request(request: GatewayHttpRequest): Request {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        val body = request.body?.toRequestBody(JSON_MEDIA_TYPE)
        val requestBody = if (request.method in METHODS_WITHOUT_BODY) null else body ?: EMPTY_REQUEST_BODY
        return builder.method(request.method, requestBody).build()
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val EMPTY_REQUEST_BODY = "".toRequestBody(JSON_MEDIA_TYPE)
        val METHODS_WITHOUT_BODY = setOf("GET", "DELETE", "HEAD")
        const val GET_METHOD = "GET"
        val DEFAULT_EVENT_STREAM_READ_TIMEOUT: Duration = Duration.ofSeconds(45)
    }
}
