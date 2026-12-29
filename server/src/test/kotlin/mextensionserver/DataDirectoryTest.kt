package mextensionserver

import ca.gosyer.appdirs.AppDirs
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DataDirectoryTest {
    @Test
    fun `a local profile directory preserves both server and legacy paths`() {
        val profile = createTempDirectory("Local AppData テスト").toFile()
        try {
            for (name in listOf("MExtensionServer", "Tachidesk")) {
                assertEquals(profile.resolve(name).path, DataDirectory.userDataDir(name, profile.path))
                val fallback = AppDirs { appName = name }.getUserDataDir()
                for (invalid in listOf(null, "", ".", profile.resolve("missing").path)) {
                    assertEquals(fallback, DataDirectory.userDataDir(name, invalid))
                }
            }
        } finally {
            profile.deleteRecursively()
        }
    }

    @Test
    fun `legacy settings are copied once and never overwrite newer ones`() {
        val base = createTempDirectory("data-directory").toFile()
        val legacy = base.resolve("Tachidesk").apply { resolve("settings").mkdirs() }
        legacy.resolve("settings/source_1.xml").writeText("legacy")
        val root = base.resolve("MExtensionServer")

        DataDirectory.copyLegacySettings(legacy, root)
        assertEquals("legacy", root.resolve("settings/source_1.xml").readText())
        assertFalse(root.resolve("settings.copying").exists())

        root.resolve("settings/source_1.xml").writeText("newer")
        legacy.resolve("settings/source_1.xml").writeText("changed later")
        DataDirectory.copyLegacySettings(legacy, root)
        assertEquals("newer", root.resolve("settings/source_1.xml").readText())

        base.deleteRecursively()
    }
}
