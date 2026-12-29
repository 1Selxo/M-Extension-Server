package mextensionserver.controller

import java.io.ByteArrayInputStream
import java.io.EOFException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonRequestBodyTest {
    private class Connection(
        bytes: ByteArray,
    ) : ByteArrayInputStream(bytes) {
        var closed = false
        var largestRead = 0

        override fun read(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            largestRead = maxOf(largestRead, length)
            return super.read(bytes, offset, minOf(length, 73))
        }

        override fun close() {
            closed = true
        }
    }

    private fun headers(
        length: Int,
        type: String = "application/json",
    ) = mapOf("content-length" to length.toString(), "content-type" to type)

    @Test
    fun `a large APK can be followed by another JSON request on the same connection`() {
        val apk = "A".repeat(100_000)
        val json = """{"method":"extensionInfo","data":"$apk","preferences":[]}"""
        val first = (json + " ".repeat(20_000)).toByteArray()
        val second = """{"method":"getSearchManga","search":"漫画 café 🐱"}""".toByteArray()
        val stream = Connection(first + second)
        val body = JsonResponses.readFixedLengthJson(stream, headers(first.size, "application/json; charset=utf-8"))
        assertEquals(JsonResponses.readDataBody(json), body)
        assertTrue(stream.largestRead in 1 until first.size)
        assertEquals(second.size, stream.available())
        assertEquals("漫画 café 🐱", JsonResponses.readFixedLengthJson(stream, headers(second.size))?.search)
        assertEquals(0, stream.available())
        assertFalse(stream.closed)
    }

    @Test
    fun `the declared charset is honored and length counts bytes`() {
        val json = """{"method":"getSearchManga","search":"café"}"""
        val bytes = json.toByteArray(Charsets.ISO_8859_1)
        val headers = headers(bytes.size, "Application/JSON; charset=\"ISO-8859-1\"")
        assertEquals(JsonResponses.readDataBody(json), JsonResponses.readFixedLengthJson(Connection(bytes), headers))
    }

    @Test
    fun `parse errors drain this frame only`() {
        val next = """{"method":"sourcesManga"}""".toByteArray()
        for (value in listOf("!", "null")) {
            val invalid = (value + " ".repeat(24_000)).toByteArray()
            val stream = Connection(invalid + next)
            assertFails { JsonResponses.readFixedLengthJson(stream, headers(invalid.size)) }
            assertEquals(next.size, stream.available())
            assertEquals("sourcesManga", JsonResponses.readFixedLengthJson(stream, headers(next.size))?.method)
            assertFalse(stream.closed)
        }
    }

    @Test
    fun `a truncated upload cannot pass as a complete request or trigger a length-sized allocation`() {
        val stream = Connection("""{"method":"extensionInfo"}""".toByteArray())
        val headers = headers(1) + ("content-length" to Long.MAX_VALUE.toString())
        assertFailsWith<EOFException> { JsonResponses.readFixedLengthJson(stream, headers) }
        assertFalse(stream.closed)
    }

    @Test
    fun `unframed and non-JSON requests reach the original parser untouched`() {
        val bytes = """{"method":"extensionInfo"}""".toByteArray()
        val valid = headers(bytes.size)
        val variants =
            listOf(
                valid - "content-length",
                valid - "content-type",
                valid + ("content-length" to "unknown"),
                valid + ("content-length" to "9999999999999999999999999"),
                headers(-1),
                headers(0),
                headers(bytes.size, "application/x-www-form-urlencoded"),
                valid + ("transfer-encoding" to "chunked"),
            )
        variants.forEach { headers ->
            val stream = Connection(bytes)
            assertNull(JsonResponses.readFixedLengthJson(stream, headers))
            assertEquals(bytes.size, stream.available())
            assertFalse(stream.closed)
        }
    }
}
