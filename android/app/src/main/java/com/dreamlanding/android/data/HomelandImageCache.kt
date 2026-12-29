package com.dreamlanding.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Lightweight two-tier image cache (LruCache + `cacheDir/dl_images/`) with ETag / Last-Modified
 * conditional GET validation. Used for 7843 scene backgrounds and album photos so images open
 * instantly without white flash and remain visible offline.
 */
class HomelandImageCache(context: Context) {
    private val imgDir = File(context.applicationContext.cacheDir, "dl_images").apply {
        if (!exists()) mkdirs()
    }
    private val metaFile = File(imgDir, "meta.json")
    private val memCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val lock = Any()

    private fun hashUrl(url: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun readMeta(): JSONObject {
        return try {
            if (metaFile.exists()) JSONObject(metaFile.readText(Charsets.UTF_8)) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeMeta(meta: JSONObject) {
        try {
            metaFile.writeText(meta.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun getMemoryCached(url: String, maxDim: Int = 1280): Bitmap? {
        return memCache.get("$url#$maxDim")
    }

    suspend fun loadBitmap(fullUrl: String, maxDim: Int = 1280): Bitmap? = withContext(Dispatchers.IO) {
        val memKey = "$fullUrl#$maxDim"
        memCache.get(memKey)?.let { return@withContext it }

        val key = hashUrl(fullUrl)
        val file = File(imgDir, "img_$key.bin")

        // If already cached on disk, decode immediately; also validate in background if needed
        if (file.exists() && file.length() > 0L) {
            val decoded = decodeSampled(file, maxDim)
            if (decoded != null) {
                memCache.put(memKey, decoded)
                return@withContext decoded
            } else {
                file.delete()
            }
        }

        // Download with conditional headers
        try {
            val meta = synchronized(lock) { readMeta() }
            val entry = meta.optJSONObject(key)
            val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 15000
                entry?.optString("etag")?.takeIf { it.isNotBlank() }?.let {
                    setRequestProperty("If-None-Match", it)
                }
                entry?.optString("lm")?.takeIf { it.isNotBlank() }?.let {
                    setRequestProperty("If-Modified-Since", it)
                }
            }
            try {
                val code = conn.responseCode
                if (code == 200) {
                    val bytes = conn.inputStream.readBytes()
                    if (bytes.isNotEmpty() && bytes.size <= 15 * 1024 * 1024) {
                        val tmp = File(imgDir, "img_$key.tmp")
                        tmp.writeBytes(bytes)
                        if (!tmp.renameTo(file)) {
                            file.writeBytes(bytes)
                            tmp.delete()
                        }
                        val newEntry = JSONObject().apply {
                            conn.getHeaderField("ETag")?.let { put("etag", it) }
                            conn.getHeaderField("Last-Modified")?.let { put("lm", it) }
                        }
                        synchronized(lock) {
                            val m = readMeta()
                            m.put(key, newEntry)
                            writeMeta(m)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (file.exists() && file.length() > 0L) {
                val decoded = decodeSampled(file, maxDim)
                if (decoded != null) {
                    memCache.put(memKey, decoded)
                    return@withContext decoded
                }
            }
        } catch (_: Exception) {
        }
        null
    }

    private fun decodeSampled(file: File, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (w / sample > maxDim || h / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }
}
