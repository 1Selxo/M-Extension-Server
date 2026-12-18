package mextensionserver.util

import okio.Buffer
import okio.buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class PortableZstdTest {
    @Test
    fun `extension cache streams close with a complete Zstandard frame`() {
        val frame = Buffer()
        val data = ByteArray(300_000) { it.toByte() }
        PortableZstd.zstdCompress(frame).buffer().use { it.write(data) }
        assertEquals(0x28b52ffd, frame.peek().readInt())
        PortableZstd.zstdDecompress(frame).buffer().use { assertContentEquals(data, it.readByteArray()) }
    }
}
