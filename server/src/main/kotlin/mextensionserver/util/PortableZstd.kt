package mextensionserver.util

import io.airlift.compress.zstd.ZstdInputStream
import io.airlift.compress.zstd.ZstdOutputStream
import okhttp3.CompressionInterceptor
import okio.BufferedSource
import okio.Sink
import okio.Source
import okio.buffer
import okio.sink
import okio.source

/** OkHttp responses and Okio cache streams on iOS, where desktop JNI libraries are unavailable. */
object PortableZstd : CompressionInterceptor.DecompressionAlgorithm {
    override val encoding: String = "zstd"

    override fun decompress(compressedSource: BufferedSource): Source = zstdDecompress(compressedSource)

    @JvmStatic
    fun zstdCompress(sink: Sink): Sink = ZstdOutputStream(sink.buffer().outputStream()).sink()

    @JvmStatic
    fun zstdDecompress(source: Source): Source = ZstdInputStream(source.buffer().inputStream()).source()
}
