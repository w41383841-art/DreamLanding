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

data class RoleplayCanon(
    val charName: String = "秦彻",
    val userName: String = "你",
    val worldSetting: String = "",
    val story: String = "",
    val roleplayPersona: String = "",
    val rules: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("variables", JSONObject().apply {
            put("char", charName.ifBlank { "秦彻" })
            put("user", userName.ifBlank { "你" })
        })
        put("world_setting", worldSetting.trim())
        put("story", story.trim())
        put("roleplay_persona", roleplayPersona.trim())
        if (rules.isNotEmpty()) {
            put("rules", JSONArray(rules))
        }
    }

    companion object {
        fun fromJson(obj: JSONObject?): RoleplayCanon {
            if (obj == null) return RoleplayCanon()
            val vars = obj.optJSONObject("variables")
            val rulesArr = obj.optJSONArray("rules")
            val rulesList = buildList {
                if (rulesArr != null) {
                    for (i in 0 until rulesArr.length()) {
                        val s = rulesArr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            return RoleplayCanon(
                charName = vars?.optString("char", "秦彻")?.ifBlank { "秦彻" } ?: "秦彻",
                userName = vars?.optString("user", "你")?.ifBlank { "你" } ?: "你",
                worldSetting = obj.optString("world_setting"),
                story = obj.optString("story"),
                roleplayPersona = obj.optString("roleplay_persona"),
                rules = rulesList
            )
        }
    }
}

data class RoleplaySessionSummary(
    val slug: String,
    val sessionId: String,
    val title: String,
    val model: String,
    val status: String,
    val updatedAt: String
)

data class RoleplayTurn(
    val id: String,
    val role: String, // "user" | "assistant"
    val content: String,
    val isStreaming: Boolean = false
)

data class RoleplaySessionDetail(
    val slug: String,
    val sessionId: String,
    val title: String,
    val model: String,
    val status: String,
    val canon: RoleplayCanon,
    val turnCount: Int,
    val turns: List<RoleplayTurn>
)

/**
 * Client for isolated `qinganew-roleplay` (8876), accessed safely over Tailscale
 * via the 7843 `/api/roleplay/` reverse proxy.
 */
class RoleplayApiClient(
    private val config: ConfigStore,
    private val cache: LocalCacheStore
) {
    private fun proxyBase(): String {
        val base = config.homelandUrl.trim().trimEnd('/')
        if (base.isBlank()) throw IllegalStateException("请先在设置里填写家园服务端地址 (7843)")
        return "$base/api/roleplay"
    }

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val url = URL("${proxyBase()}$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 120000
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
                throw IllegalStateException("小剧场请求失败 ($code): ${raw.take(140)}")
            }
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } finally {
            conn.disconnect()
        }
    }

    fun loadCachedSessions(): List<RoleplaySessionSummary> {
        val arr = cache.readArray("roleplay_sessions") ?: return emptyList()
        return parseSessions(arr)
    }

    suspend fun listSessions(): List<RoleplaySessionSummary> = withContext(Dispatchers.IO) {
        val json = request("GET", "/roleplay/sessions")
        val arr = json.optJSONArray("sessions") ?: JSONArray()
        cache.writeArray("roleplay_sessions", arr, maxItems = 60)
        parseSessions(arr)
    }

    private fun parseSessions(arr: JSONArray): List<RoleplaySessionSummary> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val slug = o.optString("slug")
            val sid = o.optString("session_id")
            if (slug.isBlank() || sid.isBlank()) continue
            add(
                RoleplaySessionSummary(
                    slug = slug,
                    sessionId = sid,
                    title = o.optString("title").ifBlank { "$slug / $sid" },
                    model = o.optString("model").ifBlank { "roleplay/$slug/$sid" },
                    status = o.optString("status", "active"),
                    updatedAt = o.optString("updated_at")
                )
            )
        }
    }

    suspend fun getSession(slug: String, sessionId: String): RoleplaySessionDetail = withContext(Dispatchers.IO) {
        val json = request("GET", "/roleplay/sessions/$slug/$sessionId")
        parseDetail(json)
    }

    suspend fun createSession(
        slug: String,
        sessionId: String,
        title: String,
        canon: RoleplayCanon
    ): RoleplaySessionDetail = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("slug", slug)
            put("session_id", sessionId)
            put("title", title.trim().ifBlank { "未命名剧场" })
            put("canon", canon.toJson())
        }
        val json = request("POST", "/roleplay/sessions", body)
        parseDetail(json)
    }

    suspend fun updateCanon(
        slug: String,
        sessionId: String,
        canon: RoleplayCanon
    ): RoleplaySessionDetail = withContext(Dispatchers.IO) {
        val body = JSONObject().put("canon", canon.toJson())
        val json = request("POST", "/roleplay/sessions/$slug/$sessionId/settings", body)
        parseDetail(json)
    }

    suspend fun undoLastTurn(slug: String, sessionId: String): Boolean = withContext(Dispatchers.IO) {
        request("POST", "/roleplay/sessions/$slug/$sessionId/undo-last-turn", JSONObject())
        true
    }

    suspend fun deleteSession(slug: String, sessionId: String): Boolean = withContext(Dispatchers.IO) {
        request("DELETE", "/roleplay/sessions/$slug/$sessionId")
        true
    }

    /**
     * Streams an SSE chat completion for the given isolated roleplay model.
     * Supports optional `directorNote` injected as a system message (`extra_system`).
     */
    suspend fun streamChat(
        model: String,
        userText: String,
        directorNote: String = "",
        onDelta: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val messages = JSONArray().apply {
            if (directorNote.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", directorNote.trim()))
            }
            put(JSONObject().put("role", "user").put("content", userText.trim()))
        }
        val body = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("messages", messages)
        }
        val url = URL("${proxyBase()}/v1/chat/completions")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 180000
            doOutput = true
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        val full = StringBuilder()
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { w ->
                w.write(body.toString())
                w.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.let {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
                }.orEmpty()
                throw IllegalStateException("小剧场生成失败 ($code): ${err.take(140)}")
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    try {
                        val obj = JSONObject(payload)
                        val choices = obj.optJSONArray("choices") ?: continue
                        val first = choices.optJSONObject(0) ?: continue
                        val delta = first.optJSONObject("delta") ?: continue
                        val piece = delta.optString("content")
                        if (piece.isNotEmpty()) {
                            full.append(piece)
                            onDelta(full.toString())
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            full.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun parseDetail(json: JSONObject): RoleplaySessionDetail {
        val slug = json.optString("slug")
        val sid = json.optString("session_id")
        val canon = RoleplayCanon.fromJson(json.optJSONObject("canon"))
        val state = json.optJSONObject("state")
        val summary = json.optJSONObject("summary")
        val turnCount = state?.optInt("turn", 0) ?: summary?.optInt("turn", 0) ?: 0

        val turns = mutableListOf<RoleplayTurn>()
        val recent = summary?.optJSONArray("recent")
        if (recent != null) {
            for (i in 0 until recent.length()) {
                val item = recent.optJSONObject(i) ?: continue
                val u = item.optString("user").trim()
                val a = item.optString("assistant").trim()
                if (u.isNotEmpty()) {
                    turns.add(RoleplayTurn(id = "u_${i}_${u.hashCode()}", role = "user", content = u))
                }
                if (a.isNotEmpty()) {
                    turns.add(RoleplayTurn(id = "a_${i}_${a.hashCode()}", role = "assistant", content = a))
                }
            }
        }
        return RoleplaySessionDetail(
            slug = slug,
            sessionId = sid,
            title = json.optString("title").ifBlank { "$slug / $sid" },
            model = json.optString("model").ifBlank { "roleplay/$slug/$sid" },
            status = json.optString("status", "active"),
            canon = canon,
            turnCount = turnCount,
            turns = turns
        )
    }
}
