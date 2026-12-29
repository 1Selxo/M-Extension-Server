package mextensionserver.controller

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import fi.iki.elonen.NanoHTTPD
import mextensionserver.model.DataBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.Charset

/** JSON plumbing shared by the request handlers. */
internal object JsonResponses {
    /**
     * Keep the Kotlin module on the response path. Extension-defined filter
     * classes in particular depend on its property naming rules.
     */
    val mapper: ObjectMapper =
        jacksonObjectMapper().apply {
            configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        }

    // No Kotlin module needed to read records. This avoids introspecting
    // every nested request type with kotlin-reflect on the first APK call.
    private val requestReader by lazy { ObjectMapper().readerFor(DataBody::class.java) }

    fun readDataBody(json: String): DataBody = requestReader.readValue(json)

    fun readDataBody(session: NanoHTTPD.IHTTPSession): DataBody {
        if (session.method == NanoHTTPD.Method.POST) {
            readFixedLengthJson(session.inputStream, session.headers)?.let { return it }
        }
        // Preserve NanoHTTPD's handling of unframed requests and other formats.
        val files = mutableMapOf<String, String>()
        session.parseBody(files)
        return readDataBody(files["postData"] ?: throw IllegalArgumentException("No JSON body"))
    }

    /**
     * NanoHTTPD maps bodies of 1 KiB or more into a temporary file. Windows
     * can refuse to delete it while the mapping exists. Decode the bridge's
     * JSON in place, without buffering a second copy of an entire encoded APK.
     * Return null without consuming input when NanoHTTPD must parse it.
     */
    internal fun readFixedLengthJson(
        input: InputStream,
        headers: Map<String, String>,
    ): DataBody? {
        val length = headers["content-length"]?.toLongOrNull() ?: return null
        if (length <= 0 || "transfer-encoding" in headers) return null
        val type = headers["content-type"]?.toMediaTypeOrNull() ?: return null
        if (type.type != "application" || type.subtype != "json") return null
        return RequestBodyStream(input, length).use { body ->
            val charset = type.parameter("charset")?.let(Charset::forName) ?: Charsets.UTF_8
            // A JSON null consumes its frame. Never ask the fallback parser
            // to read the same length again from the following request.
            requestReader.readValue<DataBody?>(body.reader(charset)) ?: throw IllegalArgumentException("No JSON body")
        }
    }

    /**
     * Same response as `NanoHTTPD.newFixedLengthResponse(status, mimeType, text)`
     * for a [mimeType] without a charset parameter.
     *
     * NanoHTTPD checks the whole text with a US-ASCII `CharsetEncoder` before
     * encoding it a second time. That check runs character by character
     * through a `CharBuffer` and dominated small responses under `-Xint`.
     * This encodes once and derives the same answer: the text is US-ASCII
     * when its UTF-8 form has one byte per character and no character was
     * replaced (an unpaired surrogate encodes to `?`). As in NanoHTTPD, a
     * non-ASCII text is sent as UTF-8 and its content type gains
     * `; charset=UTF-8`.
     */
    fun fixedLength(
        status: NanoHTTPD.Response.IStatus,
        mimeType: String,
        text: String,
    ): NanoHTTPD.Response {
        require(!mimeType.contains("charset", ignoreCase = true)) { "mimeType must not carry a charset" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        val contentType = if (isAscii(text, bytes)) mimeType else "$mimeType; charset=UTF-8"
        return NanoHTTPD.newFixedLengthResponse(status, contentType, ByteArrayInputStream(bytes), bytes.size.toLong())
    }

    internal fun isAscii(
        text: String,
        utf8: ByteArray,
    ): Boolean {
        if (utf8.size != text.length) return false
        // One byte per character: every character is ASCII except ones the
        // encoder replaced with '?'.
        for (index in utf8.indices) {
            val byte = utf8[index]
            if (byte < 0) return false
            if (byte == QUESTION_MARK && text[index] != '?') return false
        }
        return true
    }

    private const val QUESTION_MARK = '?'.code.toByte()
}
