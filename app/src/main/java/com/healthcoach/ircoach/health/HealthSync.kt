package com.healthcoach.ircoach.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.healthcoach.ircoach.data.Activity
import com.healthcoach.ircoach.data.Db
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads steps, active calories, sleep, resting heart rate, workouts and weight from Health Connect.
 * Health Connect is the Android hub that Fitbit, Garmin, Samsung Health, Oura, Withings, Google Fit and
 * most other wearables write into, so one integration covers them all. Read-only; data never leaves the phone.
 */
class HealthSync(private val ctx: Context) {

    enum class Status { UNAVAILABLE, NEEDS_INSTALL, READY }

    data class Result(val activity: Activity?, val weightKg: Double?)

    fun status(): Status = when (HealthConnectClient.getSdkStatus(ctx)) {
        HealthConnectClient.SDK_AVAILABLE -> Status.READY
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.NEEDS_INSTALL
        else -> Status.UNAVAILABLE
    }

    private fun client() = HealthConnectClient.getOrCreate(ctx)

    suspend fun hasPermissions(): Boolean =
        status() == Status.READY && client().permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    /** Reads today's data and stores the activity summary. Returns the latest same-day weight if one exists. */
    suspend fun syncToday(): Result {
        if (!hasPermissions()) return Result(null, null)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        val start = today.atStartOfDay(zone).toInstant()
        val now = java.time.Instant.now()
        val c = client()

        val agg = c.aggregate(
            AggregateRequest(
                metrics = setOf(
                    StepsRecord.COUNT_TOTAL,
                    ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                    ExerciseSessionRecord.EXERCISE_DURATION_TOTAL,
                    RestingHeartRateRecord.BPM_AVG,
                ),
                timeRangeFilter = TimeRangeFilter.between(start, now),
            )
        )
        // Last night's sleep ends this morning, so look back to yesterday evening.
        val sleepFrom = today.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
        val sleep = c.aggregate(
            AggregateRequest(setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL), TimeRangeFilter.between(sleepFrom, now))
        )

        val activity = Activity(
            day = today,
            steps = agg[StepsRecord.COUNT_TOTAL] ?: 0L,
            activeKcal = agg[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.toInt() ?: 0,
            sleepMinutes = sleep[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.toMinutes()?.toInt() ?: 0,
            restingHr = agg[RestingHeartRateRecord.BPM_AVG]?.toInt(),
            workoutMinutes = agg[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.toMinutes()?.toInt() ?: 0,
        )
        Db.get(ctx).upsertActivity(activity)

        val w = c.readRecords(
            ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.between(start, now), ascendingOrder = false, pageSize = 1)
        ).records.firstOrNull()?.weight?.inKilograms
        return Result(activity, w)
    }

    companion object {
        val PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
        )

        fun permissionContract() = PermissionController.createRequestPermissionResultContract()
    }
}
