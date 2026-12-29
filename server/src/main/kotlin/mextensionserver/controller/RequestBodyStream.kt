package mextensionserver.controller

import java.io.InputStream

/** A single fixed-length request on a persistent NanoHTTPD connection. */
internal class RequestBodyStream(
    private val source: InputStream,
    private var remaining: Long,
) : InputStream() {
    override fun read(): Int {
        if (remaining == 0L) return -1
        val value = source.read()
        if (value >= 0) remaining--
        return value
    }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val count = source.read(bytes, offset, minOf(remaining, length.toLong()).toInt())
        if (count > 0) remaining -= count
        return count
    }

    override fun close() {
        // Jackson can stop after the first value or a parse error. Drain only
        // this request's remaining bytes and keep the underlying socket open.
        val unread = remaining
        remaining = 0
        if (unread > 0) source.skipNBytes(unread)
    }
}
