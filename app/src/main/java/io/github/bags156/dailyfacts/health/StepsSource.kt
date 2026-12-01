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
