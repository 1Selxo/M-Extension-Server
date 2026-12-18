package eu.kanade.tachiyomi

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AppModuleTest {
    @Serializable
    private data class Title(
        val id: Int,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `extensions can resolve the shared protobuf decoder by its base type`() {
        val scope = InjektScope(DefaultRegistrar())
        scope.importModule(AppModule(App()))

        val decoder = scope.get<ProtoBuf>()
        assertSame(decoder, scope.get<ProtoBuf>())
        assertEquals(Title(42), decoder.decodeFromByteArray(Title.serializer(), byteArrayOf(8, 42)))
    }
}
