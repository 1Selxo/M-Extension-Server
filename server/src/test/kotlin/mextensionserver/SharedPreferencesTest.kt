package mextensionserver

import android.content.SharedPreferences
import xyz.nulldev.androidcompat.io.sharedprefs.JavaSharedPreferences
import java.io.File
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedPreferencesTest {
    private fun withSettings(block: (File) -> Unit) {
        val root = createTempDirectory("extension-settings-").toFile()
        val previous = System.setProperty(DataDirectory.ROOT_DIR_PROPERTY, root.absolutePath)
        try {
            block(root.resolve("settings"))
        } finally {
            if (previous == null) {
                System.clearProperty(DataDirectory.ROOT_DIR_PROPERTY)
            } else {
                System.setProperty(DataDirectory.ROOT_DIR_PROPERTY, previous)
            }
            root.deleteRecursively()
        }
    }

    @Test
    fun `legacy sets are recognized without rewriting or deleting unrelated dotted keys`() =
        withSettings { directory ->
            directory.mkdirs()
            val file = directory.resolve("source_1.xml")
            val legacy =
                Properties().apply {
                    setProperty("genres.size", "2")
                    setProperty("genres.0", "Action")
                    setProperty("genres.1", "Drama")
                    setProperty("genres.label", "Genres")
                    setProperty("account", "A")
                    setProperty("account.nick", "B")
                }
            file.outputStream().use { legacy.storeToXML(it, null) }
            val preferences = JavaSharedPreferences("source_1")
            assertTrue(preferences.contains("genres"))
            assertEquals(setOf("Action", "Drama"), preferences.getStringSet("genres", null))
            preferences
                .edit()
                .remove("account")
                .remove("genres")
                .apply()

            val next = JavaSharedPreferences("source_1")
            assertFalse(next.contains("genres"))
            assertFalse(next.contains("genres.1"))
            assertEquals("Genres", next.getString("genres.label", null))
            assertEquals("B", next.getString("account.nick", null))
        }

    @Test
    fun `set edits copy input and replace previous contents including an empty selection`() =
        withSettings {
            val preferences = JavaSharedPreferences("source_2")
            val choices = mutableSetOf("A", "B")
            val editor = preferences.edit().putStringSet("choices", choices)
            choices.clear()
            assertTrue(editor.commit())
            assertEquals(setOf("A", "B"), preferences.getStringSet("choices", null))
            editor.putStringSet("choices", choices).apply()

            val next = JavaSharedPreferences("source_2")
            assertTrue(next.contains("choices"))
            assertEquals(emptySet(), next.getStringSet("choices", null))
            assertFalse(next.contains("choices.0"))
            next.edit().putString("choices", "one").apply()
            assertEquals("one", next.getString("choices", null))
            assertFalse(next.contains("choices.size"))
        }

    @Test
    fun `listeners see a complete persisted edit and editors do not replay prior changes`() =
        withSettings { directory ->
            val preferences = JavaSharedPreferences("source_3")
            val calls = mutableListOf<String>()
            val listener =
                object : SharedPreferences.OnSharedPreferenceChangeListener {
                    override fun onSharedPreferenceChanged(
                        shared: SharedPreferences,
                        key: String,
                    ) {
                        calls += key
                        shared.unregisterOnSharedPreferenceChangeListener(this)
                        val saved = JavaSharedPreferences("source_3")
                        assertEquals("first", saved.getString("key", null))
                        assertEquals(42, saved.getInt("count", 0))
                    }
                }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            val editor = preferences.edit()
            editor
                .putString("key", "ignored")
                .putString("key", "first")
                .clear()
                .putInt("count", 42)
                .apply()
            assertEquals(listOf("key"), calls)
            preferences.edit().putString("key", "second").apply()
            editor.putBoolean("flag", true).apply()
            assertEquals("second", JavaSharedPreferences("source_3").getString("key", null))
            assertEquals(listOf("source_3.xml"), directory.list()?.toList())
            assertTrue(preferences.deleteAll())
            assertTrue(directory.list().isNullOrEmpty())
        }

    @Test
    fun `commit reports a failed write`() =
        withSettings { directory ->
            directory.writeText("not a directory")
            assertFalse(JavaSharedPreferences("source_4").edit().putString("key", "value").commit())
        }
}
