package mextensionserver.util

import io.airlift.compress.zstd.ZstdInputStream
import io.airlift.compress.zstd.ZstdOutputStream
import okio.Sink
import okio.Source
import okio.buffer
import okio.sink
import okio.source

/** Okio cache streams for the embedded runtime, which cannot load desktop JNI libraries. */
object PortableZstd {
    @JvmStatic
    fun zstdCompress(sink: Sink): Sink = ZstdOutputStream(sink.buffer().outputStream()).sink()

    @JvmStatic
    fun zstdDecompress(source: Source): Source = ZstdInputStream(source.buffer().inputStream()).source()
}
