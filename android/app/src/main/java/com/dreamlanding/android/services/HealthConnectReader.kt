package com.dreamlanding.android.services

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.MenstruationPeriodRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class PeriodRecordRange(
    val startDate: String,
    val endDate: String
)

data class HealthSnapshot(
    val steps: Int? = null,
    val heartRate: Int? = null,
    val sleepHours: Double? = null,
    val periods: List<PeriodRecordRange> = emptyList()
)

object HealthConnectReader {
    val permissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(MenstruationPeriodRecord::class)
    )

    fun isAvailable(context: Context): Boolean = try {
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    } catch (_: Exception) {
        false
    }

    fun openHealthConnectSettings(context: Context) {
        try {
            val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    suspend fun readLatest(context: Context): HealthSnapshot {
        if (!isAvailable(context)) return HealthSnapshot()
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant()

            var steps: Int? = null
            if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
                val agg = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                    )
                )
                steps = agg[StepsRecord.COUNT_TOTAL]?.toInt()
            }

            var bpm: Int? = null
            if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofHours(24)), now)
                    )
                )
                bpm = resp.records.maxByOrNull { it.endTime }?.samples?.maxByOrNull { it.time }?.beatsPerMinute?.toInt()
            }
            if (bpm == null && HealthPermission.getReadPermission(RestingHeartRateRecord::class) in granted) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = RestingHeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofHours(48)), now)
                    )
                )
                bpm = resp.records.maxByOrNull { it.time }?.beatsPerMinute?.toInt()
            }

            var sleepHours: Double? = null
            if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofHours(36)), now)
                    )
                )
                val latest = resp.records.maxByOrNull { it.endTime }
                if (latest != null) {
                    val mins = Duration.between(latest.startTime, latest.endTime).toMinutes()
                    if (mins >= 30) {
                        sleepHours = ((mins / 60.0) * 10.0).roundToInt() / 10.0
                    }
                }
            }

            val periods = mutableListOf<PeriodRecordRange>()
            if (HealthPermission.getReadPermission(MenstruationPeriodRecord::class) in granted) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = MenstruationPeriodRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minus(Duration.ofDays(365)), now)
                    )
                )
                resp.records.forEach { rec ->
                    val sd = rec.startTime.atZone(zone).toLocalDate().toString()
                    val ed = rec.endTime.atZone(zone).toLocalDate().toString()
                    periods.add(PeriodRecordRange(sd, ed))
                }
            }

            HealthSnapshot(steps = steps, heartRate = bpm, sleepHours = sleepHours, periods = periods)
        } catch (_: Exception) {
            HealthSnapshot()
        }
    }
}
