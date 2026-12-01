package io.github.bags156.dailyfacts.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.LocalDate
import java.time.Period

/**
 * Daily step totals from Health Connect: whatever your ring's app or the phone's pedometer
 * writes there. Read-only. Health Connect's own aggregation merges overlapping sources by your
 * app priority, so steps aren't counted twice.
 */
object StepsSource {
    val permission: String = HealthPermission.getReadPermission(StepsRecord::class)

    fun sdkStatus(context: Context): Int = HealthConnectClient.getSdkStatus(context)

    fun available(context: Context): Boolean = sdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(context: Context): Boolean = runCatching {
        available(context) &&
            permission in HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
    }.getOrDefault(false)

    /** Date (yyyy-MM-dd) to total steps, for the last [days] days including today. */
    suspend fun dailyTotals(context: Context, days: Int): Map<String, Int> {
        val client = HealthConnectClient.getOrCreate(context)
        val today = LocalDate.now()
        val start = today.minusDays((days - 1).toLong()).atStartOfDay()
        val end = today.plusDays(1).atStartOfDay()
        val groups = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end),
                timeRangeSlicer = Period.ofDays(1),
            ),
        )
        return groups.associate { g ->
            g.startTime.toLocalDate().toString() to (g.result[StepsRecord.COUNT_TOTAL] ?: 0L).toInt()
        }
    }
}

/**
 * Nightly sleep from Health Connect (your Oura app's sleep sessions, for example), used only for the
 * Health tab's suggestions. Read-only. Each night counts toward the day you woke up.
 */
object SleepSource {
    val permission: String = HealthPermission.getReadPermission(androidx.health.connect.client.records.SleepSessionRecord::class)

    suspend fun granted(context: Context): Boolean = runCatching {
        StepsSource.available(context) &&
            permission in HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
    }.getOrDefault(false)

    /** Date (yyyy-MM-dd, the wake-up day) to minutes asleep, for the last [days] days. */
    suspend fun minutesByDay(context: Context, days: Long): Map<String, Int> {
        val client = HealthConnectClient.getOrCreate(context)
        val end = java.time.Instant.now()
        val start = end.minus(java.time.Duration.ofDays(days))
        val zone = java.time.ZoneId.systemDefault()
        val out = HashMap<String, Int>()
        var token: String? = null
        do {
            val resp = client.readRecords(
                androidx.health.connect.client.request.ReadRecordsRequest(
                    androidx.health.connect.client.records.SleepSessionRecord::class,
                    TimeRangeFilter.between(start, end),
                    pageToken = token,
                ),
            )
            for (r in resp.records) {
                val total = java.time.Duration.between(r.startTime, r.endTime).toMinutes()
                val awake = r.stages.filter {
                    it.stage == androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_AWAKE ||
                        it.stage == androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED ||
                        it.stage == androidx.health.connect.client.records.SleepSessionRecord.STAGE_TYPE_OUT_OF_BED
                }.sumOf { java.time.Duration.between(it.startTime, it.endTime).toMinutes() }
                val asleep = (total - awake).coerceIn(0, 20 * 60).toInt()
                val day = r.endTime.atZone(zone).toLocalDate().toString()
                out[day] = (out[day] ?: 0) + asleep
            }
            token = resp.pageToken
        } while (token != null)
        return out
    }
}
