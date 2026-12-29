package com.dreamlanding.android.data

data class CompanionNote(
    val message: String,
    val updatedAt: String,
    val agentId: String = "sylus"
)

data class DutyState(
    val today: String,
    val onDuty: String,
    val scheduled: String,
    val isOverride: Boolean
)

data class MailboxNote(
    val id: Int,
    val message: String,
    val agentId: String,
    val isRead: Boolean,
    val createdAt: String
)

data class WeatherInfo(
    val city: String,
    val tempC: String,
    val condition: String,
    val summaryLine: String
)

data class SleepStatus(
    val state: String,
    val isInferred: Boolean,
    val stateSinceHm: String,
    val silentMinutes: Int?,
    val isCharging: Boolean,
    val summaryLine: String
) {
    fun displayLabel(): String = when (state) {
        "asleep" -> "睡着了"
        "probably_asleep" -> "可能睡了"
        else -> "清醒"
    }
}

data class ParcelItem(
    val id: String,
    val pickupCode: String,
    val stationName: String,
    val courier: String,
    val status: String,
    val source: String,
    val createdAt: String
)

data class TodoItem(
    val id: Int,
    val title: String,
    val done: Boolean,
    val dueDate: String,
    val priority: Int
)

data class PeriodItem(
    val id: Int,
    val startDate: String,
    val endDate: String,
    val flow: String,
    val note: String
)

data class PeriodSummary(
    val count: Int,
    val avgCycleDays: String,
    val predictedNextStart: String
)

data class ShiftItem(
    val shiftDate: String,
    val rawLabel: String,
    val shortLabel: String,
    val shiftType: String,
    val isRest: Boolean,
    val note: String
)

data class SmartHomeDevice(
    val entityId: String,
    val name: String,
    val state: String,
    val isOn: Boolean,
    val available: Boolean,
    val isLight: Boolean
)

data class SmartHomeRoom(
    val name: String,
    val lights: List<SmartHomeDevice>,
    val switches: List<SmartHomeDevice>
)

data class SmartHomeRoomsState(
    val configured: Boolean,
    val rooms: List<SmartHomeRoom>
)

data class HeartRateSample(
    val timeHm: String,
    val bpm: Int
)

data class MiActivity(
    val date: String,
    val steps: Int,
    val distanceMeters: Double?,
    val activeKcal: Double?
)

data class MiHeartRate(
    val latestBpm: Int,
    val latestHm: String,
    val restingBpm: Int?,
    val minBpm: Int?,
    val maxBpm: Int?,
    val samples: List<HeartRateSample>
)

data class MiSleepMain(
    val startHm: String,
    val endHm: String,
    val durationMinutes: Int,
    val hours: Double,
    val deepMinutes: Int,
    val lightMinutes: Int,
    val remMinutes: Int,
    val awakeMinutes: Int
)

data class MiSleepNap(
    val startHm: String,
    val endHm: String,
    val durationMinutes: Int
)

data class MiHealth(
    val device: String,
    val syncedAt: String,
    val activity: MiActivity?,
    val heartRate: MiHeartRate?,
    val sleepMain: MiSleepMain?,
    val sleepNap: MiSleepNap?
)

data class SummaryState(
    val updatedAt: String,
    val chibiPose: String,
    val pendingParcelsCount: Int,
    val pendingTodosCount: Int,
    val note: CompanionNote?,
    val weather: WeatherInfo?,
    val sleepStatus: SleepStatus?,
    val placeName: String,
    val summaryText: String,
    val latestMood: String,
    val todayShift: String,
    val tomorrowShift: String,
    val predictedNextPeriod: String,
    val latestPeriodDate: String,
    val batteryPercent: Int?,
    val steps: Int?,
    val heartRate: Int?,
    val sleepHours: Double?,
    val homeLine: String,
    val duty: DutyState? = null,
    val mailboxUnreadCount: Int = 0,
    val mailboxPreview: List<MailboxNote> = emptyList(),
    val miHealth: MiHealth? = null
)
