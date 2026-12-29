package com.dreamlanding.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class HomelandChar(
    val id: String,
    val name: String,
    val accentHex: String,
    val bgHex: String,
    val cardHex: String,
    val guideAvailable: Boolean,
    val guideOn: Boolean
)

data class HomelandStatus(
    val typing: Boolean,
    val pendingCount: Int,
    val guideOn: Boolean,
    val guideAvailable: Boolean,
    val scheduleLabel: String
)

data class HomelandScene(
    val file: String,
    val label: String,
    val url: String
)

data class MeetMessage(
    val seq: Long,
    val charId: String,
    val role: String, // "user" | "assistant"
    val content: String,
    val scene: String = "",
    val status: String = "done", // "done" | "pending" | "failed"
    val createdAt: Double = 0.0,
    val isLocalOptimistic: Boolean = false,
    val localId: String? = null
)

data class LibraryFileItem(
    val sectionId: String,
    val sectionName: String,
    val rel: String,
    val title: String,
    val date: String,
    val month: String,
    val mtime: Long,
    val size: Long
)

data class LibrarySection(
    val id: String,
    val name: String,
    val count: Int,
    val files: List<LibraryFileItem>
)

data class LibraryArticle(
    val charId: String,
    val sectionId: String,
    val sectionName: String,
    val rel: String,
    val title: String,
    val content: String
)

data class LibrarySearchHit(
    val sectionId: String,
    val sectionName: String,
    val rel: String,
    val title: String,
    val date: String,
    val snippet: String
)

data class AlbumPhoto(
    val file: String,
    val url: String,
    val mtime: Long,
    val date: String,
    val month: String,
    val tag: String,
    val size: Long
)

/**
 * Native client for our Linux `homeland-chat` service (port 7843).
 * Covers: Meet room (`/api/history`, `/api/msg`, `/api/scenes`, `/api/status`),
 * Study library (`/api/library`, `/api/library/file`, `/api/library/search`),
 * and Album (`/api/album`).
 */
class HomelandApiClient(
    private val config: ConfigStore,
    private val cache: LocalCacheStore
) {
    private fun baseUrl(): String {
        val raw = config.homelandUrl.trim().trimEnd('/')
        if (raw.isBlank()) throw IllegalStateException("请先在设置里填写家园服务端地址 (7843)")
        return raw
    }

    fun fullUrl(relativeOrAbsolute: String): String {
        if (relativeOrAbsolute.startsWith("http://") || relativeOrAbsolute.startsWith("https://")) {
            return relativeOrAbsolute
        }
        val path = if (relativeOrAbsolute.startsWith("/")) relativeOrAbsolute else "/$relativeOrAbsolute"
        return "${baseUrl()}$path"
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val url = URL("${baseUrl()}$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { w ->
                    w.write(body.toString())
                    w.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("家园请求失败 ($code): ${raw.take(120)}")
            }
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchChars(): List<HomelandChar> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/chars")
        val arr = json.optJSONArray("items") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val theme = o.optJSONObject("theme")
                add(
                    HomelandChar(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        accentHex = theme?.optString("accent", "#c7515a") ?: "#c7515a",
                        bgHex = theme?.optString("bg", "#140d0e") ?: "#140d0e",
                        cardHex = theme?.optString("card", "#1f1516") ?: "#1f1516",
                        guideAvailable = o.optBoolean("guide_available", false),
                        guideOn = o.optBoolean("guide_on", false)
                    )
                )
            }
        }
    }

    suspend fun fetchStatus(charId: String): HomelandStatus = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/status?char_id=${enc(charId)}")
        val label = json.optString("label")
            .ifBlank { json.optString("activity") }
            .ifBlank { json.optString("status_text") }
        HomelandStatus(
            typing = json.optBoolean("typing", false),
            pendingCount = json.optInt("pending_count", 0),
            guideOn = json.optBoolean("guide_on", false),
            guideAvailable = json.optBoolean("guide_available", false),
            scheduleLabel = label
        )
    }

    suspend fun fetchScenes(charId: String): List<HomelandScene> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/scenes?char_id=${enc(charId)}")
        val arr = json.optJSONArray("items") ?: JSONArray()
        cache.writeArray("scenes_$charId", arr, maxItems = 40)
        parseScenes(arr)
    }

    fun loadCachedScenes(charId: String): List<HomelandScene> {
        val arr = cache.readArray("scenes_$charId") ?: return emptyList()
        return parseScenes(arr)
    }

    private fun parseScenes(arr: JSONArray): List<HomelandScene> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                HomelandScene(
                    file = o.optString("file"),
                    label = o.optString("label"),
                    url = o.optString("url")
                )
            )
        }
    }

    fun loadCachedMeetHistory(charId: String): List<MeetMessage> {
        val arr = cache.readArray("meet_$charId") ?: return emptyList()
        return parseMeetMessages(arr, charId)
    }

    fun saveCachedMeetHistory(charId: String, messages: List<MeetMessage>) {
        val arr = JSONArray()
        messages.filter { !it.isLocalOptimistic && it.seq > 0 }.takeLast(30).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("seq", m.seq)
                    put("char_id", m.charId)
                    put("role", m.role)
                    put("content", m.content)
                    put("scene", m.scene)
                    put("status", m.status)
                    put("created_at", m.createdAt)
                }
            )
        }
        cache.writeArray("meet_$charId", arr, maxItems = 30)
    }

    suspend fun fetchMeetHistory(
        charId: String,
        afterSeq: Long = 0,
        beforeSeq: Long = 0,
        limit: Int = 30
    ): List<MeetMessage> = withContext(Dispatchers.IO) {
        val qs = buildString {
            append("char_id=${enc(charId)}&limit=$limit")
            if (afterSeq > 0) append("&after_seq=$afterSeq")
            if (beforeSeq > 0) append("&before_seq=$beforeSeq")
        }
        val json = request("GET", "/api/history?$qs")
        val arr = json.optJSONArray("items") ?: JSONArray()
        val list = parseMeetMessages(arr, charId)
        if (afterSeq == 0L && beforeSeq == 0L && list.isNotEmpty()) {
            saveCachedMeetHistory(charId, list)
        }
        list
    }

    private fun parseMeetMessages(arr: JSONArray, defaultCharId: String): List<MeetMessage> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                MeetMessage(
                    seq = o.optLong("seq"),
                    charId = o.optString("char_id", defaultCharId),
                    role = o.optString("role", "assistant"),
                    content = o.optString("content"),
                    scene = o.optString("scene"),
                    status = o.optString("status", "done"),
                    createdAt = o.optDouble("created_at", 0.0)
                )
            )
        }
    }

    suspend fun sendMeetMessage(
        charId: String,
        content: String,
        scene: String = "",
        guideOn: Boolean? = null
    ): Long = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("char_id", charId)
            put("content", content)
            if (scene.isNotBlank()) put("scene", scene)
            if (guideOn != null) put("guide_on", guideOn)
        }
        val res = request("POST", "/api/msg", body)
        res.optLong("seq", -1L)
    }

    suspend fun deleteMeetMessage(seq: Long): Boolean = withContext(Dispatchers.IO) {
        val res = request("DELETE", "/api/msg/$seq")
        res.optBoolean("ok", true)
    }

    suspend fun setGuideMode(charId: String, guideOn: Boolean): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("char_id", charId)
            put("guide_on", guideOn)
        }
        val res = request("POST", "/api/settings", body)
        res.optBoolean("guide_on", guideOn)
    }

    // ---- Study / Library (7843 Obsidian reader) ----

    fun loadCachedLibrary(charId: String): List<LibrarySection> {
        val obj = cache.readObject("library_$charId") ?: return emptyList()
        return parseLibrarySections(obj)
    }

    suspend fun fetchLibrary(charId: String): List<LibrarySection> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/library?char_id=${enc(charId)}")
        cache.writeObject("library_$charId", json)
        parseLibrarySections(json)
    }

    private fun parseLibrarySections(json: JSONObject): List<LibrarySection> {
        val secs = json.optJSONArray("sections") ?: return emptyList()
        return buildList {
            for (i in 0 until secs.length()) {
                val s = secs.optJSONObject(i) ?: continue
                val secId = s.optString("id")
                val secName = s.optString("name", secId)
                val fArr = s.optJSONArray("files") ?: JSONArray()
                val files = buildList {
                    for (j in 0 until fArr.length()) {
                        val f = fArr.optJSONObject(j) ?: continue
                        add(
                            LibraryFileItem(
                                sectionId = secId,
                                sectionName = secName,
                                rel = f.optString("rel"),
                                title = f.optString("title"),
                                date = f.optString("date"),
                                month = f.optString("month"),
                                mtime = f.optLong("mtime"),
                                size = f.optLong("size")
                            )
                        )
                    }
                }
                add(LibrarySection(id = secId, name = secName, count = s.optInt("count", files.size), files = files))
            }
        }
    }

    suspend fun searchLibrary(charId: String, query: String): List<LibrarySearchHit> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/library/search?char_id=${enc(charId)}&q=${enc(query)}")
        val arr = json.optJSONArray("items") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    LibrarySearchHit(
                        sectionId = o.optString("section_id"),
                        sectionName = o.optString("section_name"),
                        rel = o.optString("rel"),
                        title = o.optString("title"),
                        date = o.optString("date"),
                        snippet = o.optString("snippet")
                    )
                )
            }
        }
    }

    fun loadCachedArticle(charId: String, sectionId: String, rel: String): LibraryArticle? {
        val arr = cache.readArray("study_recent_$charId") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("section_id") == sectionId && o.optString("rel") == rel) {
                return LibraryArticle(
                    charId = charId,
                    sectionId = sectionId,
                    sectionName = o.optString("section_name"),
                    rel = rel,
                    title = o.optString("title"),
                    content = o.optString("content")
                )
            }
        }
        return null
    }

    private fun saveCachedArticle(article: LibraryArticle) {
        val key = "study_recent_${article.charId}"
        val existing = cache.readArray(key) ?: JSONArray()
        val kept = mutableListOf<JSONObject>()
        for (i in 0 until existing.length()) {
            val o = existing.optJSONObject(i) ?: continue
            if (!(o.optString("section_id") == article.sectionId && o.optString("rel") == article.rel)) {
                kept.add(o)
            }
        }
        kept.add(
            JSONObject().apply {
                put("section_id", article.sectionId)
                put("section_name", article.sectionName)
                put("rel", article.rel)
                put("title", article.title)
                put("content", article.content)
            }
        )
        val out = JSONArray()
        kept.takeLast(3).forEach { out.put(it) }
        cache.writeArray(key, out, maxItems = 3)
    }

    suspend fun fetchLibraryFile(charId: String, sectionId: String, rel: String): LibraryArticle =
        withContext(Dispatchers.IO) {
            val json = request(
                "GET",
                "/api/library/file?char_id=${enc(charId)}&section=${enc(sectionId)}&rel=${enc(rel)}"
            )
            val article = LibraryArticle(
                charId = charId,
                sectionId = sectionId,
                sectionName = json.optString("section", sectionId),
                rel = json.optString("rel", rel),
                title = json.optString("title"),
                content = json.optString("content")
            )
            saveCachedArticle(article)
            article
        }

    // ---- Album ----

    fun loadCachedAlbum(charId: String): List<AlbumPhoto> {
        val arr = cache.readArray("album_$charId") ?: return emptyList()
        return parseAlbum(arr)
    }

    suspend fun fetchAlbum(charId: String): List<AlbumPhoto> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/album?char_id=${enc(charId)}")
        val arr = json.optJSONArray("items") ?: JSONArray()
        cache.writeArray("album_$charId", arr, maxItems = 120)
        parseAlbum(arr)
    }

    private fun parseAlbum(arr: JSONArray): List<AlbumPhoto> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
                AlbumPhoto(
                    file = o.optString("file"),
                    url = o.optString("url"),
                    mtime = o.optLong("mtime"),
                    date = o.optString("date"),
                    month = o.optString("month"),
                    tag = o.optString("tag"),
                    size = o.optLong("size")
                )
            )
        }
    }
}
