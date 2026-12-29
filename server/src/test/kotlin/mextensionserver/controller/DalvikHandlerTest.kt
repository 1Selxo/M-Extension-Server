package mextensionserver.controller

import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.network.NetworkHelper
import mextensionserver.model.DataBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class DalvikHandlerTest {
    private val handler = DalvikHandler()

    @Test
    fun `request body overrides the fallback source header`() {
        val headers = mapOf("source-base-url" to "https://second.example")
        val body = DataBody(method = "headersManga", sourceBaseUrl = "https://first.example")
        assertEquals("https://first.example", handler.requestBody(body, headers).sourceBaseUrl)
        assertEquals("https://second.example", handler.requestBody(body.copy(sourceBaseUrl = null), headers).sourceBaseUrl)
    }

    @Test
    fun `cookies use the selected child and proxy is cleared when disabled`() {
        val network = NetworkHelper(App())
        val headers =
            mapOf(
                "cookie" to "session=abc==; bad; session=duplicate; locale=ja",
                "cf-proxy-url" to "http://127.0.0.1:8191",
                "user-agent" to "browser",
            )
        handler.configureNetwork(network, headers) { "https://www.second.example/" }
        val cookies = network.cookieJar.loadForRequest("https://second.example/".toHttpUrl())
        assertEquals(mapOf("session" to "abc==", "locale" to "ja"), cookies.associate { it.name to it.value })
        assertEquals("http://127.0.0.1:8191", network.cloudflareProxyUrlProvider())

        var lookups = 0
        handler.configureNetwork(network, mapOf("user-agent" to "Dart/3")) {
            lookups++
            "https://www.first.example/"
        }
        assertEquals(0, lookups)
        assertEquals("", network.cloudflareProxyUrlProvider())
        assertEquals("browser", network.defaultUserAgentProvider())
        assertEquals(emptyList(), network.cookieJar.loadForRequest("https://first.example/".toHttpUrl()))
    }
}
