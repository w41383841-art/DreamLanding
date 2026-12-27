package com.dreamlanding.android.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

class ConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("dreamlanding_prefs", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server_url", "http://100.127.149.116:8795")?.trim()?.trimEnd('/') ?: ""
        set(value) = prefs.edit().putString("server_url", value.trim().trimEnd('/')).apply()

    var bearerToken: String
        get() = prefs.getString("bearer_token", "")?.trim() ?: ""
        set(value) = prefs.edit().putString("bearer_token", value.trim()).apply()

    var companionName: String
        get() = prefs.getString("companion_name", "秦彻") ?: "秦彻"
        set(value) = prefs.edit().putString("companion_name", value.ifBlank { "秦彻" }).apply()

    var userName: String
        get() = prefs.getString("user_name", "宁儿") ?: "宁儿"
        set(value) = prefs.edit().putString("user_name", value.ifBlank { "宁儿" }).apply()

    var deviceId: String
        get() {
            val existing = prefs.getString("device_id", null)
            if (!existing.isNullOrBlank()) return existing
            val created = "xiaomi-17-${UUID.randomUUID().toString().take(8)}"
            prefs.edit().putString("device_id", created).apply()
            return created
        }
        set(value) = prefs.edit().putString("device_id", value).apply()

    var smsAutoCapture: Boolean
        get() = prefs.getBoolean("sms_auto_capture", true)
        set(value) = prefs.edit().putBoolean("sms_auto_capture", value).apply()

    var notifAutoCapture: Boolean
        get() = prefs.getBoolean("notif_auto_capture", true)
        set(value) = prefs.edit().putBoolean("notif_auto_capture", value).apply()

    var sleepAutoSignal: Boolean
        get() = prefs.getBoolean("sleep_auto_signal", true)
        set(value) = prefs.edit().putBoolean("sleep_auto_signal", value).apply()

    var defaultPlaceName: String
        get() = prefs.getString("default_place_name", "家") ?: "家"
        set(value) = prefs.edit().putString("default_place_name", value.ifBlank { "家" }).apply()

    var defaultCycleDays: Int
        get() = prefs.getInt("default_cycle_days", 26).coerceIn(15, 60)
        set(value) = prefs.edit().putInt("default_cycle_days", value.coerceIn(15, 60)).apply()

    var defaultPeriodDays: Int
        get() = prefs.getInt("default_period_days", 4).coerceIn(1, 14)
        set(value) = prefs.edit().putInt("default_period_days", value.coerceIn(1, 14)).apply()

    var showOvulation: Boolean
        get() = prefs.getBoolean("show_ovulation", true)
        set(value) = prefs.edit().putBoolean("show_ovulation", value).apply()

    var homeLat: Double?
        get() = if (prefs.contains("home_lat")) prefs.getFloat("home_lat", 0f).toDouble() else null
        set(value) {
            if (value == null) prefs.edit().remove("home_lat").apply()
            else prefs.edit().putFloat("home_lat", value.toFloat()).apply()
        }

    var homeLon: Double?
        get() = if (prefs.contains("home_lon")) prefs.getFloat("home_lon", 0f).toDouble() else null
        set(value) {
            if (value == null) prefs.edit().remove("home_lon").apply()
            else prefs.edit().putFloat("home_lon", value.toFloat()).apply()
        }

    var homeRadiusMeters: Double
        get() = prefs.getFloat("home_radius_m", 250f).toDouble()
        set(value) = prefs.edit().putFloat("home_radius_m", value.toFloat().coerceIn(80f, 1500f)).apply()

    var lastReportAtMs: Long
        get() = prefs.getLong("last_report_at_ms", 0L)
        set(value) = prefs.edit().putLong("last_report_at_ms", value).apply()

    var lastSmsCaptureStatus: String
        get() = prefs.getString("last_sms_capture_status", "") ?: ""
        set(value) = prefs.edit().putString("last_sms_capture_status", value).apply()

    fun getScannedSmsIds(): Set<String> {
        return prefs.getStringSet("scanned_sms_ids", emptySet())?.toSet() ?: emptySet()
    }

    fun addScannedSmsIds(newIds: Set<String>) {
        val merged = (getScannedSmsIds() + newIds).toList().takeLast(300).toSet()
        prefs.edit().putStringSet("scanned_sms_ids", merged).apply()
    }

    // Cached values for offline display & home screen widget
    var cachedNote: String
        get() = prefs.getString("cached_note", "还没有新小纸条，打开 App 点刷新看看") ?: ""
        set(value) = prefs.edit().putString("cached_note", value).apply()

    var cachedParcelsCount: Int
        get() = prefs.getInt("cached_parcels", 0)
        set(value) = prefs.edit().putInt("cached_parcels", value).apply()

    var cachedTodosCount: Int
        get() = prefs.getInt("cached_todos", 0)
        set(value) = prefs.edit().putInt("cached_todos", value).apply()

    var cachedSleepLabel: String
        get() = prefs.getString("cached_sleep", "清醒") ?: "清醒"
        set(value) = prefs.edit().putString("cached_sleep", value).apply()

    var lastUpdatedText: String
        get() = prefs.getString("last_updated_text", "") ?: ""
        set(value) = prefs.edit().putString("last_updated_text", value).apply()

    var lastNotifiedNoteKey: String
        get() = prefs.getString("last_notified_note_key", "") ?: ""
        set(value) = prefs.edit().putString("last_notified_note_key", value).apply()

    var noteNotificationsEnabled: Boolean
        get() = prefs.getBoolean("note_notifications_enabled", true)
        set(value) = prefs.edit().putBoolean("note_notifications_enabled", value).apply()

    fun isConfigured(): Boolean = serverUrl.isNotBlank() && bearerToken.isNotBlank()
}
