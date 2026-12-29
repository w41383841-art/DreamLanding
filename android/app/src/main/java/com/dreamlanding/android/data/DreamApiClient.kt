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
import java.time.Instant
import java.util.UUID

class DreamApiClient(
    private val config: ConfigStore,
    private val cache: LocalCacheStore? = null
) {

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        requireAuth: Boolean = true
    ): JSONObject {
        val base = config.serverUrl.trimEnd('/')
        if (base.isBlank()) throw IllegalStateException("请先在设置里填写服务端地址")
        val url = URL("$base$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            if (requireAuth) {
                val token = config.bearerToken
                if (token.isBlank()) throw IllegalStateException("请先在设置里填写 Bearer Token")
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                    writer.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            }.orEmpty()
            if (code == 401) throw IllegalStateException("Token 验证失败 (401)")
            if (code !in 200..299) throw IllegalStateException("请求失败 ($code): $raw")
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun healthCheck(): Boolean = withContext(Dispatchers.IO) {
        val res = request("GET", "/health", requireAuth = false)
        res.optString("status") == "ok"
    }

    fun loadCachedSummary(): SummaryState? {
        val json = cache?.readObject(LocalCacheStore.KEY_SUMMARY) ?: return null
        return try {
            parseSummaryJson(json)
        } catch (_: Exception) {
            cache?.delete(LocalCacheStore.KEY_SUMMARY)
            null
        }
    }

    suspend fun fetchSummary(): SummaryState = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/state/summary")
        cache?.writeObject(LocalCacheStore.KEY_SUMMARY, json)
        val state = parseSummaryJson(json)
        config.cachedNote = state.note?.message ?: "暂时还没有新小纸条"
        config.cachedParcelsCount = state.pendingParcelsCount
        config.cachedTodosCount = state.pendingTodosCount
        config.cachedSleepLabel = state.sleepStatus?.displayLabel() ?: "清醒"
        config.lastUpdatedText = state.updatedAt
        state
    }

    private fun parseSummaryJson(json: JSONObject): SummaryState {
        val noteObj = json.optJSONObject("companion_note")
        val note = if (noteObj != null && noteObj.optString("message").isNotBlank()) {
            CompanionNote(
                message = noteObj.optString("message"),
                updatedAt = noteObj.optString("updated_at").ifBlank { noteObj.optString("created_at") },
                agentId = noteObj.optString("agent_id", "sylus").ifBlank { "sylus" }
            )
        } else null

        val dutyObj = json.optJSONObject("duty")
        val duty = dutyObj?.let {
            DutyState(
                today = it.optString("today"),
                onDuty = it.optString("on_duty", "sylus").ifBlank { "sylus" },
                scheduled = it.optString("scheduled", "sylus").ifBlank { "sylus" },
                isOverride = it.optBoolean("is_override", false)
            )
        }

        val mailboxUnread = json.optInt("mailbox_unread_count", 0)
        val mailboxArr = json.optJSONArray("mailbox_preview")
        val mailboxPreview = buildList {
            if (mailboxArr != null) {
                for (i in 0 until mailboxArr.length()) {
                    val m = mailboxArr.optJSONObject(i) ?: continue
                    add(
                        MailboxNote(
                            id = m.optInt("id"),
                            message = m.optString("message"),
                            agentId = m.optString("agent_id", "caleb"),
                            isRead = m.optInt("is_read", 0) == 1 || m.optBoolean("is_read", false),
                            createdAt = m.optString("created_at")
                        )
                    )
                }
            }
        }

        val weatherObj = json.optJSONObject("weather")
        val weather = weatherObj?.let {
            val cond = it.optString("condition", it.optString("text")).trim()
            val tempNum = if (it.has("temp") && !it.isNull("temp")) {
                it.optDouble("temp").let { d -> if (d % 1.0 == 0.0) d.toInt().toString() else String.format("%.1f", d) }
            } else {
                it.optString("temp_c", it.optString("temperature"))
            }
            val feels = if (it.has("feels_like") && !it.isNull("feels_like")) {
                String.format("%.0f°", it.optDouble("feels_like"))
            } else ""
            val tMin = if (it.has("temp_min") && !it.isNull("temp_min")) String.format("%.0f°", it.optDouble("temp_min")) else ""
            val tMax = if (it.has("temp_max") && !it.isNull("temp_max")) String.format("%.0f°", it.optDouble("temp_max")) else ""
            val range = if (tMin.isNotBlank() && tMax.isNotBlank()) " $tMin~$tMax" else ""
            val feelsPart = if (feels.isNotBlank()) " · 体感$feels" else ""
            val builtSummary = listOf(
                cond,
                if (tempNum.isNotBlank()) "${tempNum}°$range$feelsPart" else ""
            ).filter { s -> s.isNotBlank() }.joinToString(" ")
            WeatherInfo(
                city = it.optString("city"),
                tempC = tempNum,
                condition = cond,
                summaryLine = it.optString("summary_line").ifBlank { builtSummary }
            )
        }

        val sleepObj = json.optJSONObject("sleep_status")
        val sleep = sleepObj?.let {
            SleepStatus(
                state = it.optString("state", "awake"),
                isInferred = it.optBoolean("is_inferred_state", false),
                stateSinceHm = it.optString("state_since_hm"),
                silentMinutes = if (it.isNull("silent_minutes")) null else it.optInt("silent_minutes"),
                isCharging = it.optBoolean("is_charging", false),
                summaryLine = it.optString("summary_line")
            )
        }

        val signals = json.optJSONObject("signals")
        val placeObj = signals?.optJSONObject("location.place")?.optJSONObject("value")
        val placeName = placeObj?.optString("place_name").orEmpty()

        val shiftObj = json.optJSONObject("shift_summary")?.optJSONObject("today")
        val todayShift = shiftObj?.optString("raw_label").orEmpty()
        val tomorrowShift = json.optJSONObject("shift_summary")?.optJSONObject("tomorrow")?.optString("raw_label").orEmpty()

        val periodSum = json.optJSONObject("period_summary")
        val periodPred = periodSum?.optString("predicted_next_start").orEmpty()
        val latestPeriod = periodSum?.optJSONObject("latest")?.optString("start_date").orEmpty()
        val moodObj = json.optJSONObject("latest_mood")
        val latestMood = moodObj?.let { "${it.optString("sticker")} ${it.optString("note")}".trim() }.orEmpty()
        val homeLine = json.optJSONObject("home")?.optString("line").orEmpty()

        val batVal = signals?.optJSONObject("device.battery")?.optJSONObject("value")
        val batteryPct = if (batVal != null && batVal.has("percent") && !batVal.isNull("percent")) batVal.optInt("percent") else null
        val stepsVal = signals?.optJSONObject("health.steps")?.optJSONObject("value")
        val steps = if (stepsVal != null && stepsVal.has("count") && !stepsVal.isNull("count")) stepsVal.optInt("count") else null
        val hrVal = signals?.optJSONObject("health.heart_rate")?.optJSONObject("value")
        val hr = if (hrVal != null && hrVal.has("bpm") && !hrVal.isNull("bpm")) hrVal.optInt("bpm") else null
        val sleepSigVal = signals?.optJSONObject("health.sleep")?.optJSONObject("value")
        val sleepHours = if (sleepSigVal != null && sleepSigVal.has("hours") && !sleepSigVal.isNull("hours")) sleepSigVal.optDouble("hours") else null

        val miObj = json.optJSONObject("mi_health")
        val miHealth = miObj?.let { mh ->
            val actObj = mh.optJSONObject("activity")
            val miAct = actObj?.takeIf { it.has("steps") && !it.isNull("steps") }?.let { a ->
                MiActivity(
                    date = a.optString("date"),
                    steps = a.optInt("steps"),
                    distanceMeters = if (a.has("distance_m") && !a.isNull("distance_m")) a.optDouble("distance_m") else null,
                    activeKcal = if (a.has("active_kcal") && !a.isNull("active_kcal")) a.optDouble("active_kcal") else null
                )
            }
            val hrObj = mh.optJSONObject("heart_rate")
            val miHr = hrObj?.takeIf { it.has("latest_bpm") && !it.isNull("latest_bpm") }?.let { h ->
                val sArr = h.optJSONArray("samples")
                val samples = buildList {
                    if (sArr != null) {
                        for (i in 0 until sArr.length()) {
                            val pt = sArr.optJSONObject(i) ?: continue
                            if (pt.has("bpm") && !pt.isNull("bpm")) {
                                add(HeartRateSample(pt.optString("t"), pt.optInt("bpm")))
                            }
                        }
                    }
                }
                MiHeartRate(
                    latestBpm = h.optInt("latest_bpm"),
                    latestHm = h.optString("latest_hm"),
                    restingBpm = if (h.has("resting_bpm") && !h.isNull("resting_bpm")) h.optInt("resting_bpm") else null,
                    minBpm = if (h.has("min_bpm") && !h.isNull("min_bpm")) h.optInt("min_bpm") else null,
                    maxBpm = if (h.has("max_bpm") && !h.isNull("max_bpm")) h.optInt("max_bpm") else null,
                    samples = samples
                )
            }
            val slpObj = mh.optJSONObject("sleep")
            val mainObj = slpObj?.optJSONObject("main")
            val miMain = mainObj?.takeIf { it.has("duration_minutes") && !it.isNull("duration_minutes") }?.let { s ->
                MiSleepMain(
                    startHm = s.optString("start_hm"),
                    endHm = s.optString("end_hm"),
                    durationMinutes = s.optInt("duration_minutes"),
                    hours = s.optDouble("hours"),
                    deepMinutes = s.optInt("deep_minutes", 0),
                    lightMinutes = s.optInt("light_minutes", 0),
                    remMinutes = s.optInt("rem_minutes", 0),
                    awakeMinutes = s.optInt("awake_minutes", 0)
                )
            }
            val napObj = slpObj?.optJSONObject("nap")
            val miNap = napObj?.takeIf { it.has("duration_minutes") && !it.isNull("duration_minutes") }?.let { n ->
                MiSleepNap(
                    startHm = n.optString("start_hm"),
                    endHm = n.optString("end_hm"),
                    durationMinutes = n.optInt("duration_minutes")
                )
            }
            if (miAct != null || miHr != null || miMain != null || miNap != null) {
                MiHealth(
                    device = mh.optString("device", "小米手环 9 Pro"),
                    syncedAt = mh.optString("synced_at"),
                    activity = miAct,
                    heartRate = miHr,
                    sleepMain = miMain,
                    sleepNap = miNap
                )
            } else null
        }

        val state = SummaryState(
            updatedAt = json.optString("updated_at"),
            chibiPose = json.optString("chibi_pose", "waiting"),
            pendingParcelsCount = json.optInt("pending_parcels_count", 0),
            pendingTodosCount = json.optInt("pending_todos_count", 0),
            note = note,
            weather = weather,
            sleepStatus = sleep,
            placeName = placeName,
            summaryText = json.optString("summary_text"),
            latestMood = latestMood,
            todayShift = todayShift,
            tomorrowShift = tomorrowShift,
            predictedNextPeriod = periodPred,
            latestPeriodDate = latestPeriod,
            batteryPercent = batteryPct,
            steps = miHealth?.activity?.steps ?: steps,
            heartRate = miHealth?.heartRate?.latestBpm ?: hr,
            sleepHours = miHealth?.sleepMain?.hours ?: sleepHours,
            homeLine = homeLine,
            duty = duty,
            mailboxUnreadCount = mailboxUnread,
            mailboxPreview = mailboxPreview,
            miHealth = miHealth
        )

        return state
    }

    suspend fun setDutyOverride(agentId: String?): DutyState = withContext(Dispatchers.IO) {
        val body = JSONObject().put("agent_id", agentId ?: "auto")
        val json = request("POST", "/api/duty/override", body)
        val d = json.optJSONObject("duty") ?: JSONObject()
        DutyState(
            today = d.optString("today"),
            onDuty = d.optString("on_duty", agentId ?: "sylus"),
            scheduled = d.optString("scheduled", "sylus"),
            isOverride = d.optBoolean("is_override", false)
        )
    }

    suspend fun fetchMailbox(): List<MailboxNote> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/mailbox")
        val arr = json.optJSONArray("items") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                add(
                    MailboxNote(
                        id = m.optInt("id"),
                        message = m.optString("message"),
                        agentId = m.optString("agent_id", "caleb"),
                        isRead = m.optInt("is_read", 0) == 1 || m.optBoolean("is_read", false),
                        createdAt = m.optString("created_at")
                    )
                )
            }
        }
    }

    suspend fun markMailboxRead(noteId: Int? = null): Int = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (noteId != null) body.put("id", noteId)
        val json = request("POST", "/api/mailbox/read", body)
        json.optInt("unread_count", 0)
    }

    suspend fun reportState(
        placeName: String,
        isHome: Boolean,
        batteryPercent: Int? = null,
        latApprox: Double? = null,
        lonApprox: Double? = null,
        steps: Int? = null,
        heartRate: Int? = null,
        sleepHours: Double? = null,
        triggerReason: String = "manual_refresh"
    ): JSONObject = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        val signals = JSONObject()

        val placeVal = JSONObject()
            .put("place_name", placeName)
            .put("is_home", isHome)
        if (latApprox != null && lonApprox != null) {
            placeVal.put("lat_approx", latApprox)
            placeVal.put("lon_approx", lonApprox)
        }
        signals.put(
            "location.place",
            JSONObject()
                .put("status", "ok")
                .put("observed_at", nowIso)
                .put("value", placeVal)
        )

        if (batteryPercent != null) {
            signals.put(
                "device.battery",
                JSONObject()
                    .put("status", "ok")
                    .put("observed_at", nowIso)
                    .put("value", JSONObject().put("percent", batteryPercent))
            )
        }

        if (steps != null) {
            signals.put(
                "health.steps",
                JSONObject()
                    .put("status", "ok")
                    .put("observed_at", nowIso)
                    .put("value", JSONObject().put("count", steps))
            )
        }
        if (heartRate != null) {
            signals.put(
                "health.heart_rate",
                JSONObject()
                    .put("status", "ok")
                    .put("observed_at", nowIso)
                    .put("value", JSONObject().put("bpm", heartRate))
            )
        }
        if (sleepHours != null) {
            signals.put(
                "health.sleep",
                JSONObject()
                    .put("status", "ok")
                    .put("observed_at", nowIso)
                    .put("value", JSONObject().put("hours", sleepHours))
            )
        }

        val payload = JSONObject()
            .put("schema_version", "1.0")
            .put("report_id", UUID.randomUUID().toString())
            .put("device_id", config.deviceId)
            .put("ts", nowIso)
            .put("trigger_reason", triggerReason)
            .put("signals", signals)

        request("POST", "/api/report", payload)
    }

    suspend fun sendMood(sticker: String, note: String = ""): JSONObject = withContext(Dispatchers.IO) {
        request("POST", "/api/mood", JSONObject().put("sticker", sticker).put("note", note))
    }

    suspend fun sendSleepSignal(event: String, source: String = "android"): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                "POST",
                "/api/sleep/signal",
                JSONObject()
                    .put("event", event)
                    .put("source", source)
                    .put("ts", Instant.now().toString())
            )
        }

    suspend fun fetchParcels(status: String? = null): List<ParcelItem> = withContext(Dispatchers.IO) {
        val q = if (status.isNullOrBlank()) "" else "?status=$status"
        val res = request("GET", "/api/parcels$q")
        val arr = res.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ParcelItem(
                id = o.optString("id"),
                pickupCode = o.optString("pickup_code"),
                stationName = o.optString("station_name"),
                courier = o.optString("courier"),
                status = o.optString("status", "pending"),
                source = o.optString("source"),
                createdAt = o.optString("created_at")
            )
        }
    }

    suspend fun addParcel(code: String, station: String, courier: String = ""): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                "POST",
                "/api/parcels",
                JSONObject()
                    .put("pickup_code", code)
                    .put("station_name", station)
                    .put("courier", courier)
                    .put("source", "manual_android")
            )
        }

    suspend fun ingestSmsText(text: String, source: String = "sms_android"): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                "POST",
                "/api/parcels/ingest_sms",
                JSONObject().put("text", text).put("source", source)
            )
        }

    suspend fun updateParcelStatus(id: String, status: String): JSONObject = withContext(Dispatchers.IO) {
        request("PATCH", "/api/parcels/$id", JSONObject().put("status", status))
    }

    suspend fun deleteParcel(id: String): JSONObject = withContext(Dispatchers.IO) {
        request("DELETE", "/api/parcels/$id")
    }

    suspend fun fetchTodos(): List<TodoItem> = withContext(Dispatchers.IO) {
        val res = request("GET", "/api/todos?include_done=1")
        val arr = res.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TodoItem(
                id = o.optInt("id"),
                title = o.optString("title"),
                done = o.optBoolean("done", false),
                dueDate = o.optString("due_date"),
                priority = o.optInt("priority", 0)
            )
        }
    }

    suspend fun addTodo(title: String, dueDate: String = ""): JSONObject = withContext(Dispatchers.IO) {
        request("POST", "/api/todos", JSONObject().put("title", title).put("due_date", dueDate))
    }

    suspend fun toggleTodo(id: Int, done: Boolean): JSONObject = withContext(Dispatchers.IO) {
        request("PATCH", "/api/todos/$id", JSONObject().put("done", done))
    }

    suspend fun deleteTodo(id: Int): JSONObject = withContext(Dispatchers.IO) {
        request("DELETE", "/api/todos/$id")
    }

    suspend fun fetchPeriods(): Pair<List<PeriodItem>, PeriodSummary> = withContext(Dispatchers.IO) {
        val res = request("GET", "/api/periods")
        val arr = res.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PeriodItem(
                id = o.optInt("id"),
                startDate = o.optString("start_date"),
                endDate = o.optString("end_date"),
                flow = o.optString("flow", "normal"),
                note = o.optString("note")
            )
        }
        val sum = res.optJSONObject("summary")
        val summary = PeriodSummary(
            count = sum?.optInt("count", items.size) ?: items.size,
            avgCycleDays = if (sum == null || sum.isNull("avg_cycle_days")) "-" else sum.optString("avg_cycle_days"),
            predictedNextStart = sum?.optString("predicted_next_start").orEmpty()
        )
        items to summary
    }

    suspend fun addPeriod(startDate: String, endDate: String, flow: String, note: String): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                "POST",
                "/api/periods",
                JSONObject()
                    .put("start_date", startDate)
                    .put("end_date", endDate)
                    .put("flow", flow)
                    .put("note", note)
            )
        }

    suspend fun deletePeriod(id: Int): JSONObject = withContext(Dispatchers.IO) {
        request("DELETE", "/api/periods/$id")
    }

    suspend fun syncPeriods(ranges: List<Pair<String, String>>): JSONObject = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        ranges.forEach { (start, end) ->
            arr.put(
                JSONObject()
                    .put("start_date", start)
                    .put("end_date", end)
                    .put("flow", "normal")
                    .put("note", "Health Connect")
            )
        }
        request("POST", "/api/periods/sync", JSONObject().put("items", arr))
    }

    suspend fun fetchShifts(): List<ShiftItem> = withContext(Dispatchers.IO) {
        val res = request("GET", "/api/shifts")
        val arr = res.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ShiftItem(
                shiftDate = o.optString("shift_date"),
                rawLabel = o.optString("raw_label"),
                shortLabel = o.optString("short_label"),
                shiftType = o.optString("shift_type"),
                isRest = o.optBoolean("is_rest", false),
                note = o.optString("note")
            )
        }
    }

    suspend fun upsertShift(date: String, label: String, note: String): JSONObject = withContext(Dispatchers.IO) {
        request(
            "POST",
            "/api/shifts",
            JSONObject()
                .put("shift_date", date)
                .put("raw_label", label)
                .put("note", note)
                .put("source", "manual_android")
        )
    }

    suspend fun deleteShift(date: String): JSONObject = withContext(Dispatchers.IO) {
        request("DELETE", "/api/shifts/$date")
    }

    suspend fun fetchSleepStatus(): SleepStatus = withContext(Dispatchers.IO) {
        val it = request("GET", "/api/sleep/status")
        SleepStatus(
            state = it.optString("state", "awake"),
            isInferred = it.optBoolean("is_inferred_state", false),
            stateSinceHm = it.optString("state_since_hm"),
            silentMinutes = if (it.isNull("silent_minutes")) null else it.optInt("silent_minutes"),
            isCharging = it.optBoolean("is_charging", false),
            summaryLine = it.optString("summary_line")
        )
    }

    suspend fun fetchSmartHomeRooms(): SmartHomeRoomsState = withContext(Dispatchers.IO) {
        val res = request("GET", "/api/extensions/smarthome/rooms")
        val configured = res.optBoolean("configured", false)
        val arr = res.optJSONArray("rooms") ?: JSONArray()
        val rooms = (0 until arr.length()).map { i ->
            val ro = arr.getJSONObject(i)
            val lArr = ro.optJSONArray("lights") ?: JSONArray()
            val lights = (0 until lArr.length()).map { j ->
                val o = lArr.getJSONObject(j)
                SmartHomeDevice(
                    entityId = o.optString("entity_id"),
                    name = o.optString("name"),
                    state = o.optString("state"),
                    isOn = o.optBoolean("on", false),
                    available = o.optBoolean("available", false),
                    isLight = true
                )
            }
            val kArr = ro.optJSONArray("keys") ?: JSONArray()
            val switches = (0 until kArr.length()).map { j ->
                val o = kArr.getJSONObject(j)
                SmartHomeDevice(
                    entityId = o.optString("entity_id"),
                    name = o.optString("name"),
                    state = o.optString("state"),
                    isOn = o.optBoolean("on", false),
                    available = o.optBoolean("available", false),
                    isLight = o.optBoolean("is_light", false)
                )
            }
            SmartHomeRoom(name = ro.optString("name"), lights = lights, switches = switches)
        }
        SmartHomeRoomsState(configured = configured, rooms = rooms)
    }

    suspend fun toggleSmartHomeDevice(entityId: String, turnOn: Boolean): JSONObject =
        withContext(Dispatchers.IO) {
            request(
                "POST",
                "/api/extensions/smarthome/action",
                JSONObject()
                    .put("entity_id", entityId)
                    .put("service", if (turnOn) "turn_on" else "turn_off")
                    .put("data", JSONObject())
            )
        }

    suspend fun allLightsOff(): JSONObject = withContext(Dispatchers.IO) {
        request("POST", "/api/extensions/smarthome/all_lights_off", JSONObject().put("dry_run", false))
    }
}
