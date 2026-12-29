package mextensionserver.controller

import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.HttpSource
import fi.iki.elonen.NanoHTTPD
import io.github.oshai.kotlinlogging.KotlinLogging
import mextensionserver.impl.MExtensionServerLoader
import mextensionserver.impl.MihonInvoker
import mextensionserver.model.DataBody
import mextensionserver.webview.RemoteWebViewBridge
import okhttp3.Cookie
import okhttp3.HttpUrl
import xyz.nulldev.androidcompat.ToastQueue
import java.net.URI
import java.util.Base64

class DalvikHandler {
    private val objectMapper get() = JsonResponses.mapper

    fun serve(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response =
        try {
            // Parse JSON body first to get extension data
            val body = mutableMapOf<String, String>()
            session.parseBody(body)
            val json = body["postData"] ?: throw IllegalArgumentException("No JSON body")

            val dataBody = requestBody(json, session.headers)

            // NanoHTTPD lower-cases header names.
            RemoteWebViewBridge.configure(
                port = session.headers[RemoteWebViewBridge.PORT_HEADER]?.toIntOrNull(),
                token = session.headers[RemoteWebViewBridge.TOKEN_HEADER],
            )

            val invocation =
                MExtensionServerLoader.invokeWithExtension(dataBody.data, dataBody.extensionId) { loadedExtension ->
                    MihonInvoker.invokeMethod(loadedExtension, dataBody) { source ->
                        when (source) {
                            is HttpSource -> configureNetwork(source.network, session.headers) { source.baseUrl }
                            is AnimeHttpSource -> configureNetwork(source.network, session.headers) { source.baseUrl }
                            else -> Unit
                        }
                    }
                }

            // Serialize response
            val responseJson = objectMapper.writeValueAsString(invocation.result)

            JsonResponses
                .fixedLength(
                    NanoHTTPD.Response.Status.OK,
                    "application/json",
                    responseJson,
                ).apply {
                    addHeader("X-Mangayomi-Extension-Id", invocation.extensionId)
                    // Mangatan clients before 2026-11 read only this name.
                    addHeader("X-Mangatan-Extension-Id", invocation.extensionId)
                }
        } catch (e: LinkageError) {
            errorResponse(e)
        } catch (e: Exception) {
            errorResponse(e)
        }.withQueuedToasts()

    // A factory's children can share a language. Resolve the address before
    // selecting the child so its preferences and cookies go to the same source.
    internal fun requestBody(
        json: String,
        headers: Map<String, String>,
    ): DataBody {
        val body = JsonResponses.readDataBody(json)
        val baseUrl = headers[SOURCE_BASE_URL_HEADER] ?: headers["Source-Base-Url"]
        return if (body.sourceBaseUrl.isNullOrBlank() && !baseUrl.isNullOrBlank()) {
            body.copy(sourceBaseUrl = baseUrl)
        } else {
            body
        }
    }

    internal fun configureNetwork(
        network: NetworkHelper,
        headers: Map<String, String>,
        baseUrl: () -> String,
    ) {
        (headers["user-agent"] ?: headers["User-Agent"])?.let(network::setUA)
        // Mangatan omits this header when the user disables the proxy.
        network.setCloudflareProxyUrl((headers[CF_PROXY_HEADER] ?: headers["Cf-Proxy-Url"]).orEmpty())

        val cookieHeader = headers["cookie"] ?: headers["Cookie"] ?: return
        if (cookieHeader.isBlank()) return
        val domain =
            try {
                URI(baseUrl()).host?.removePrefix("www.")?.removePrefix(".")
            } catch (_: Exception) {
                null
            }
        if (domain.isNullOrBlank() || domain == "localhost") return
        val cookies =
            cookieHeader
                .split(';')
                .mapNotNull { cookie ->
                    val parts = cookie.split('=', limit = 2)
                    if (parts.size != 2) return@mapNotNull null
                    try {
                        Cookie
                            .Builder()
                            .name(parts[0].trim())
                            .value(parts[1].trim())
                            .domain(domain)
                            .path("/")
                            .build()
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }.distinctBy { it.name }
        if (cookies.isNotEmpty()) {
            val url =
                HttpUrl
                    .Builder()
                    .scheme("https")
                    .host(domain)
                    .build()
            network.cookieJar.addAll(url, cookies)
        }
    }

    /** Headers are ASCII, so the JSON list of toasts travels as base64. */
    private fun NanoHTTPD.Response.withQueuedToasts(): NanoHTTPD.Response =
        apply {
            val toasts = ToastQueue.drain()
            if (toasts.isEmpty()) return@apply
            val json = objectMapper.writeValueAsString(toasts)
            addHeader(
                "X-Mangatan-Toasts",
                Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8)),
            )
        }

    private fun errorResponse(error: Throwable): NanoHTTPD.Response {
        logger.error(error) { "Error handling request" }
        val status =
            when (error) {
                is MExtensionServerLoader.ExtensionNotLoadedException -> NanoHTTPD.Response.Status.CONFLICT
                is eu.kanade.tachiyomi.network.HttpException -> {
                    when (error.code) {
                        400 -> NanoHTTPD.Response.Status.BAD_REQUEST
                        401 -> NanoHTTPD.Response.Status.UNAUTHORIZED
                        403 -> NanoHTTPD.Response.Status.FORBIDDEN
                        404 -> NanoHTTPD.Response.Status.NOT_FOUND
                        429 -> NanoHTTPD.Response.Status.INTERNAL_ERROR
                        500 -> NanoHTTPD.Response.Status.INTERNAL_ERROR
                        else -> NanoHTTPD.Response.Status.INTERNAL_ERROR
                    }
                }
                else -> NanoHTTPD.Response.Status.INTERNAL_ERROR
            }
        val errorResponse =
            mapOf(
                "error" to (error.message ?: error.javaClass.simpleName),
                "code" to
                    when (error) {
                        is MExtensionServerLoader.ExtensionNotLoadedException -> 409
                        is eu.kanade.tachiyomi.network.HttpException -> error.code
                        else -> 500
                    },
            )
        val errorJson = objectMapper.writeValueAsString(errorResponse)
        return JsonResponses.fixedLength(
            status,
            "application/json",
            errorJson,
        )
    }

    companion object {
        // Created once: KotlinLogging derives the name from this lambda's class.
        private val logger = KotlinLogging.logger {}

        /** Optional per-request FlareSolverr / Byparr URL, sent by the client. */
        const val CF_PROXY_HEADER = "cf-proxy-url"

        /** Identifies which source of a multi-source extension the call is for. */
        const val SOURCE_BASE_URL_HEADER = "source-base-url"
    }
}
