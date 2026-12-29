package mextensionserver.impl

import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.HexFormat

/**
 * Keeps image requests inside the extension's OkHttp client.
 *
 * Some extensions use interceptors to turn a synthetic page URL into image
 * bytes. Returning that URL to the caller bypasses the interceptor, so page
 * entries are registered here and exposed through a loopback URL instead.
 */
internal object MihonImageProxy {
    private const val MAX_ENTRIES = 4096
    private const val MANGADEX_COVER_HOST = "uploads.mangadex.org"
    private const val IMAGE_REQUEST_ATTEMPTS = 2

    data class ImageData(
        val bytes: ByteArray,
        val contentType: String,
    )

    private sealed interface Entry {
        val key: String
    }

    private data class PageEntry(
        override val key: String,
        val source: HttpSource,
        val page: Page,
    ) : Entry

    private data class PosterEntry(
        override val key: String,
        val source: HttpSource,
        val title: String,
        val originalUrl: String,
        val resolver: (OkHttpClient, String) -> String?,
        var resolvedUrl: String? = null,
    ) : Entry

    private val lock = Any()
    private val entriesByToken = LinkedHashMap<String, Entry>(16, 0.75f, true)

    @Volatile
    private var port: Int = 0

    fun configure(port: Int) {
        require(port > 0) { "Image proxy port must be positive" }
        this.port = port
    }

    fun register(
        source: HttpSource,
        page: Page,
    ): String? {
        val currentPort = port
        if (currentPort <= 0) return null

        val key =
            buildString {
                append(source.id)
                append("\u0000page\u0000")
                append(page.index)
                append('\u0000')
                append(page.url)
                append('\u0000')
                append(page.imageUrl.orEmpty())
            }
        val token = tokenForKey(key)
        synchronized(lock) {
            if (!entriesByToken.containsKey(token)) {
                while (entriesByToken.size >= MAX_ENTRIES) {
                    val iterator = entriesByToken.entries.iterator()
                    iterator.next()
                    iterator.remove()
                }
            }
            entriesByToken[token] = PageEntry(key, source, page)
        }

        return proxyUrl(currentPort, token)
    }

    internal fun registerPoster(
        source: HttpSource,
        title: String,
        url: String,
        resolver: (OkHttpClient, String) -> String? = { _, _ -> null },
    ): String? {
        val currentPort = port
        if (currentPort <= 0) return null

        val key =
            buildString {
                append(source.id)
                append("\u0000poster\u0000")
                append(title)
                append('\u0000')
                append(url)
            }
        val token = tokenForKey(key)
        synchronized(lock) {
            val existing = entriesByToken[token] as? PosterEntry
            if (existing == null) {
                while (entriesByToken.size >= MAX_ENTRIES) {
                    val iterator = entriesByToken.entries.iterator()
                    iterator.next()
                    iterator.remove()
                }
            }
            entriesByToken[token] =
                PosterEntry(
                    key = key,
                    source = source,
                    title = title,
                    originalUrl = url,
                    resolver = resolver,
                    resolvedUrl = existing?.resolvedUrl,
                )
        }

        return proxyUrl(currentPort, token)
    }

    private fun tokenForKey(key: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))

    fun fetch(token: String): ImageData? {
        val entry = synchronized(lock) { entriesByToken[token] } ?: return null
        return when (entry) {
            is PageEntry -> fetchPage(entry)
            is PosterEntry -> fetchPoster(entry)
        }
    }

    private fun fetchPage(entry: PageEntry): ImageData {
        if (entry.page.imageUrl == null) {
            entry.page.imageUrl =
                runBlocking {
                    entry.source.getImageUrl(entry.page)
                }
        }
        val request = entry.source.imageRequest(entry.page)
        val imageClient =
            entry.source.client
                .newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .build()
        return executeImageRequest(imageClient, request).use { response ->
            check(response.isSuccessful) {
                "Extension image request to ${request.url.host} failed with HTTP ${response.code}"
            }
            val body = requireNotNull(response.body) { "Extension returned an empty image response" }
            ImageData(
                bytes = body.bytes(),
                contentType = body.contentType()?.toString() ?: "application/octet-stream",
            )
        }
    }

    private fun executeImageRequest(
        client: OkHttpClient,
        request: Request,
    ): Response {
        repeat(IMAGE_REQUEST_ATTEMPTS) { attempt ->
            try {
                val response = client.newCall(request).execute()
                if (
                    response.isSuccessful ||
                    !isTransientImageStatus(response.code) ||
                    attempt == IMAGE_REQUEST_ATTEMPTS - 1
                ) {
                    return response
                }
                response.close()
            } catch (error: IOException) {
                if (attempt == IMAGE_REQUEST_ATTEMPTS - 1) throw error
            }
        }
        error("Image retry loop finished without a response")
    }

    private fun isTransientImageStatus(statusCode: Int): Boolean =
        statusCode == 408 ||
            statusCode == 425 ||
            statusCode == 429 ||
            statusCode == 500 ||
            statusCode in 502..504 ||
            statusCode in 520..527

    private fun fetchPoster(entry: PosterEntry): ImageData? {
        // Cache only successful fallbacks. A transient failure otherwise
        // disabled ordinary posters until eviction or a server restart.
        val previous = synchronized(lock) { entry.resolvedUrl }
        if (previous != null) {
            fetchUrl(entry.source, previous)?.let { return it }
            synchronized(lock) {
                if (entry.resolvedUrl == previous) entry.resolvedUrl = null
            }
        }

        fetchUrl(entry.source, entry.originalUrl)?.let { return it }
        val resolved = entry.resolver(entry.source.client, entry.title) ?: return null
        if (resolved == previous || resolved == entry.originalUrl) return null
        val image = fetchUrl(entry.source, resolved) ?: return null
        synchronized(lock) { entry.resolvedUrl = resolved }
        return image
    }

    private fun fetchUrl(
        source: HttpSource,
        url: String,
    ): ImageData? =
        runCatching {
            val requestUrl = url.toHttpUrl()
            val sourceHeaders = runCatching { source.headers }.getOrDefault(Headers.Builder().build())
            val request =
                Request
                    .Builder()
                    .url(requestUrl)
                    .headers(headersForImage(requestUrl, sourceHeaders))
                    .build()
            source.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body
                val contentType = body.contentType()?.toString() ?: "application/octet-stream"
                if (!contentType.startsWith("image/")) return@use null
                ImageData(
                    bytes = body.bytes(),
                    contentType = contentType,
                )
            }
        }.getOrNull()

    internal fun headersForImage(
        url: HttpUrl,
        headers: Headers,
    ): Headers =
        if (url.host == MANGADEX_COVER_HOST) {
            headers
                .newBuilder()
                .removeAll("Referer")
                .removeAll("Origin")
                .build()
        } else {
            headers
        }

    private fun proxyUrl(
        currentPort: Int,
        token: String,
    ): String = "http://127.0.0.1:$currentPort/image/$token"

    fun clear() {
        synchronized(lock) {
            entriesByToken.clear()
        }
        port = 0
    }
}
