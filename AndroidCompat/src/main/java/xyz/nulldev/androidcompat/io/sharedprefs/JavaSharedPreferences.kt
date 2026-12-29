package xyz.nulldev.androidcompat.io.sharedprefs

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import android.content.SharedPreferences
import com.russhwolf.settings.ExperimentalSettingsApi
import com.russhwolf.settings.PropertiesSettings
import com.russhwolf.settings.serialization.decodeValue
import com.russhwolf.settings.serialization.decodeValueOrNull
import com.russhwolf.settings.serialization.encodeValue
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import xyz.nulldev.androidcompat.util.SafePath
import xyz.nulldev.ts.config.ApplicationRootDir
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Properties
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.io.path.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream

@OptIn(ExperimentalSerializationApi::class, ExperimentalSettingsApi::class)
class JavaSharedPreferences(
    key: String,
) : SharedPreferences {
    companion object {
        private val logger = KotlinLogging.logger {}
    }

    private val file =
        Path(
            ApplicationRootDir,
            "settings",
            "${SafePath.buildValidFilename(key)}.xml",
        )
    private val properties =
        Properties().also { properties ->
            try {
                if (file.exists()) {
                    file.inputStream().use { properties.loadFromXML(it) }
                }
            } catch (e: Exception) {
                logger.error(e) { "Error loading settings from $key" }
            }
        }
    // A settings serializer stores a string set as several properties. Flush
    // once per editor commit so a reader never observes a half-written set.
    private val preferences = PropertiesSettings(properties, onModify = {})
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()

    private fun persist(): Boolean =
        try {
            if (properties.isEmpty) {
                file.deleteIfExists()
            } else {
                file.createParentDirectories()
                val pending = Files.createTempFile(file.parent, "settings-", ".tmp")
                try {
                    pending.outputStream().use { properties.storeToXML(it, null) }
                    try {
                        Files.move(pending, file, ATOMIC_MOVE, REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(pending, file, REPLACE_EXISTING)
                    }
                } finally {
                    pending.deleteIfExists()
                }
            }
            true
        } catch (error: Exception) {
            logger.error(error) { "Error saving settings in $file" }
            false
        }

    // TODO: 2021-05-29 Need to find a way to get this working with all pref types
    override fun getAll(): MutableMap<String, *> = preferences.keys.associateWith { preferences.getStringOrNull(it) }.toMutableMap()

    override fun getString(
        key: String,
        defValue: String?,
    ): String? =
        if (defValue != null) {
            preferences.getString(key, defValue)
        } else {
            preferences.getStringOrNull(key)
        }

    override fun getStringSet(
        key: String,
        defValues: Set<String>?,
    ): Set<String>? =
        synchronized(properties) {
            try {
                if (defValues != null) {
                    preferences.decodeValue(SetSerializer(String.serializer()), key, defValues)
                } else {
                    preferences.decodeValueOrNull(SetSerializer(String.serializer()), key)
                }
            } catch (_: SerializationException) {
                throw ClassCastException("$key was not a StringSet")
            }
        }

    override fun getInt(
        key: String,
        defValue: Int,
    ): Int = preferences.getInt(key, defValue)

    override fun getLong(
        key: String,
        defValue: Long,
    ): Long = preferences.getLong(key, defValue)

    override fun getFloat(
        key: String,
        defValue: Float,
    ): Float = preferences.getFloat(key, defValue)

    override fun getBoolean(
        key: String,
        defValue: Boolean,
    ): Boolean = preferences.getBoolean(key, defValue)

    // Existing files encode a Set<String> as key.size, key.0, key.1, ...
    // Only treat a complete sequence as a set. Other dotted keys are valid
    // independent preferences and must survive removal of their prefix.
    private fun storedSetSize(key: String): Int? {
        val count = properties.getProperty("$key.size")?.toIntOrNull() ?: return null
        if (count !in 0..properties.size || (0 until count).any { !preferences.hasKey("$key.$it") }) return null
        return count
    }

    override fun contains(key: String): Boolean =
        synchronized(properties) { preferences.hasKey(key) || storedSetSize(key) != null }

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private var clearRequested = false
        private var changes = linkedMapOf<String, Any?>()

        @Synchronized
        private fun put(key: String, value: Any?): SharedPreferences.Editor {
            changes[key] = value
            return this
        }

        override fun putString(key: String, value: String?) = put(key, value)

        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values?.toSet())

        override fun putInt(key: String, value: Int) = put(key, value)

        override fun putLong(key: String, value: Long) = put(key, value)

        override fun putFloat(key: String, value: Float) = put(key, value)

        override fun putBoolean(key: String, value: Boolean) = put(key, value)

        override fun remove(key: String) = put(key, null)

        @Synchronized
        override fun clear(): SharedPreferences.Editor {
            clearRequested = true
            return this
        }

        override fun apply() {
            commit()
        }

        override fun commit(): Boolean {
            val pending: Map<String, Any?>
            val clear: Boolean
            synchronized(this) {
                if (!clearRequested && changes.isEmpty()) return true
                pending = changes
                changes = linkedMapOf()
                clear = clearRequested
                clearRequested = false
            }
            val saved =
                synchronized(properties) {
                    // Android clears first, regardless of where clear() was
                    // called in the edit. Each key's last operation wins.
                    if (clear) preferences.clear()
                    pending.forEach { (key, value) ->
                        storedSetSize(key)?.let { count ->
                            preferences.remove("$key.size")
                            repeat(count) { preferences.remove("$key.$it") }
                        }
                        @Suppress("UNCHECKED_CAST")
                        when (value) {
                            null -> preferences.remove(key)
                            is Set<*> -> {
                                preferences.remove(key)
                                preferences.encodeValue(SetSerializer(String.serializer()), key, value as Set<String>)
                            }
                            is String -> preferences.putString(key, value)
                            is Int -> preferences.putInt(key, value)
                            is Long -> preferences.putLong(key, value)
                            is Float -> preferences.putFloat(key, value)
                            is Boolean -> preferences.putBoolean(key, value)
                        }
                    }
                    persist()
                }
            // Listeners may read other changed values or unregister themselves.
            pending.keys.forEach { key ->
                listeners.forEach { it.onSharedPreferenceChanged(this@JavaSharedPreferences, key) }
            }
            return saved
        }
    }

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.remove(listener)
    }

    fun deleteAll(): Boolean = edit().clear().commit()
}
