package mextensionserver.impl

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ConvertedJarCacheTest {
    private val root = Files.createTempDirectory("converted-jars-").toFile()

    private fun target() = File.createTempFile("extension-", ".jar", root)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun `a relaunched server reuses the conversion of the same APK`() {
        var conversions = 0
        val convert = { jar: File ->
            conversions++
            jar.writeText("converted")
        }

        ConvertedJarCache(root, "r1").load("abc", target(), convert) { it.readText() }
        val relaunched = target()
        ConvertedJarCache(root, "r1").load("abc", relaunched, convert) { it.readText() }

        assertEquals(1, conversions)
        assertEquals("converted", relaunched.readText())
    }

    @Test
    fun `another server revision or APK converts again`() {
        var conversions = 0
        val convert = { jar: File ->
            conversions++
            jar.writeText("converted $conversions")
        }

        ConvertedJarCache(root, "r1").load("abc", target(), convert) { it.readText() }
        ConvertedJarCache(root, "r1").load("def", target(), convert) { it.readText() }
        ConvertedJarCache(root, "r2").load("abc", target(), convert) { it.readText() }

        assertEquals(3, conversions)
        assertFalse(File(root, "extension-jars/r1-java${System.getProperty("java.specification.version")}").exists())
    }

    @Test
    fun `a failed conversion keeps nothing`() {
        val cache = ConvertedJarCache(root, "r1")
        assertFailsWith<IllegalStateException> {
            cache.load("abc", target(), { error("dex2jar failed") }) { it.readText() }
        }
        var conversions = 0
        cache.load("abc", target(), { conversions++ }) { it.readText() }

        assertEquals(1, conversions)
    }

    @Test
    fun `an unreadable cached entry class is rebuilt once then reused`() {
        var conversions = 0
        val convert = { jar: File ->
            conversions++
            jar.writeText("converted $conversions")
        }

        fun load() =
            ConvertedJarCache(root, "r1").load("abc", target(), convert) { file ->
                if (file.length() == 0L) throw ClassNotFoundException("PerfFixture")
                file.readText()
            }

        assertEquals("converted 1", load())
        root.walk().single { it.name == "abc.jar" }.writeText("")
        assertEquals("converted 2", load())
        assertEquals("converted 2", load())
        assertEquals(2, conversions)
    }

    @Test
    fun `an invalid replacement fails after one attempt and leaves no broken cache entry`() {
        val cache = ConvertedJarCache(root, "r1")
        var conversions = 0
        val convert = { jar: File ->
            conversions++
            jar.writeText("converted")
        }
        cache.load("abc", target(), convert) { it.readText() }
        val cached = root.walk().single { it.name == "abc.jar" }
        var attempts = 0
        assertFailsWith<ClassFormatError> {
            cache.load("abc", target(), convert) {
                attempts++
                throw ClassFormatError()
            }
        }
        assertEquals(2, attempts)
        assertEquals(2, conversions)
        assertFalse(cached.exists())
    }

    @Test
    fun `failed class loads are not cached and constructor failures do not retry`() {
        val cache = ConvertedJarCache(root, "r1")
        var conversions = 0
        val convert = { jar: File ->
            conversions++
            jar.writeText("converted")
        }
        assertFailsWith<ClassFormatError> {
            cache.load("abc", target(), convert) { throw ClassFormatError() }
        }
        cache.load("abc", target(), convert) { it.readText() }
        assertFailsWith<IllegalStateException> {
            cache.load("abc", target(), convert) { error("constructor failed") }
        }
        assertEquals(2, conversions)
    }
}
