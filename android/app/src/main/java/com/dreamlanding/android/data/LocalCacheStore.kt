package com.dreamlanding.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Lightweight JSON disk cache under `cacheDir/dl_cache/`.
 *
 * Design principles:
 * - Instant-display-then-refresh for offline & weak-network resilience.
 * - Atomic write via `.tmp` rename to avoid partial writes.
 * - Self-healing: corrupt JSON files are silently deleted so the app never crashes on startup.
 * - Thread-safe via ReentrantLock.
 */
class LocalCacheStore(context: Context) {
    private val cacheDir = File(context.applicationContext.cacheDir, "dl_cache").apply {
        if (!exists()) mkdirs()
    }
    private val lock = ReentrantLock()

    fun writeObject(key: String, json: JSONObject) {
        lock.withLock {
            writeRawLocked(key, json.toString())
        }
    }

    fun readObject(key: String): JSONObject? {
        return lock.withLock {
            val raw = readRawLocked(key) ?: return@withLock null
            try {
                JSONObject(raw)
            } catch (_: Exception) {
                deleteLocked(key)
                null
            }
        }
    }

    fun writeArray(key: String, array: JSONArray, maxItems: Int = 30) {
        lock.withLock {
            val trimmed = if (array.length() > maxItems) {
                val out = JSONArray()
                val start = array.length() - maxItems
                for (i in start until array.length()) {
                    out.put(array.get(i))
                }
                out
            } else {
                array
            }
            writeRawLocked(key, trimmed.toString())
        }
    }

    fun readArray(key: String): JSONArray? {
        return lock.withLock {
            val raw = readRawLocked(key) ?: return@withLock null
            try {
                JSONArray(raw)
            } catch (_: Exception) {
                deleteLocked(key)
                null
            }
        }
    }

    fun delete(key: String) {
        lock.withLock { deleteLocked(key) }
    }

    private fun fileFor(key: String): File {
        val safe = key.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(cacheDir, "$safe.json")
    }

    private fun writeRawLocked(key: String, content: String) {
        try {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val target = fileFor(key)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun readRawLocked(key: String): String? {
        return try {
            val target = fileFor(key)
            if (!target.exists() || target.length() == 0L) null
            else target.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            deleteLocked(key)
            null
        }
    }

    private fun deleteLocked(key: String) {
        try {
            fileFor(key).delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val KEY_SUMMARY = "summary"
        const val KEY_PARCELS = "parcels"
        const val KEY_TODOS = "todos"
    }
}
