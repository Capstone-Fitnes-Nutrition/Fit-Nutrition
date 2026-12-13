package sheridan.dheripu.fitnutrition.data

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ActivityLevel
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.model.health.DeviceReading
import sheridan.dheripu.fitnutrition.model.health.TrackedMetric
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.model.health.WatchSources
import kotlin.reflect.KClass
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Reads daily totals from Health Connect. Any watch or app that syncs into Health Connect
 * shows up here. Days are calendar days in the phone's time zone.
 */
class HealthConnectDataSource(
    private val context: Context,
    private val zone: ZoneId = ZoneId.systemDefault()
) : HealthDataSource {

    // getOrCreate throws if Health Connect isn't installed, so only make it when it is.
    private val client: HealthConnectClient? by lazy {
        if (!isConfigured) null else runCatching { HealthConnectClient.getOrCreate(context) }
            .onFailure { Log.w(TAG, "Health Connect unavailable: ${it.message}") }
            .getOrNull()
    }

    override val isConfigured: Boolean
        get() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    override val requiredPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    )

    // Steps permission is enough to count as connected, the rest just read as 0.
    override suspend fun isConnected(): Boolean {
        val granted = grantedPermissions() ?: return false
        return HealthPermission.getReadPermission(StepsRecord::class) in granted
    }

    override suspend fun fetchDay(date: String): Result<HealthMetrics> {
        val day = try {
            LocalDate.parse(date, dateFormatter)
        } catch (_: DateTimeParseException) {
            return Result.failure(IllegalArgumentException("Not an ISO date: $date"))
        }
        val client = client
            ?: return Result.failure(Exception(NOT_AVAILABLE))
        if (!isConnected()) return Result.failure(Exception(NOT_PERMITTED))

        val range = TimeRangeFilter.between(day.atStartOfDay(), day.plusDays(1).atStartOfDay())
        val totals = try {
            client.aggregate(AggregateRequest(metrics = AGGREGATES, timeRangeFilter = range))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Health Connect read failed for $date", error)
            return Result.failure(Exception("Could not read Health Connect data.", error))
        }

        return Result.success(metricsFrom(day, totals))
    }

    // Skip empty days so the sleep alert doesn't treat a gap as zero sleep.
    override suspend fun fetchRecentDays(days: Int): List<HealthMetrics> {
        val today = LocalDate.now(zone)
        return (0 until days).mapNotNull { offset ->
            fetchDay(dateFormatter.format(today.minusDays(offset.toLong()))).getOrNull()
                ?.takeIf { it.steps > 0 || it.sleepMinutes > 0 || it.heartRate > 0 }
        }
    }

    // Every record carries the app that wrote it (dataOrigin) and, if that app filled it in,
    // the device. That is how the screen can name the watch instead of just "Health Connect".
    override suspend fun sourcesFor(date: String): List<WatchSource> {
        val day = runCatching { LocalDate.parse(date, dateFormatter) }.getOrNull()
            ?: return emptyList()
        val client = client ?: return emptyList()
        if (!isConnected()) return emptyList()
        val range = TimeRangeFilter.between(day.atStartOfDay(), day.plusDays(1).atStartOfDay())
        return WatchSources.merge(readReadings(client, range).map { it.source })
    }

    // Devices from the last [days] days, so a watch that sent nothing today still shows,
    // plus which apps Health Connect counted in each of today's totals.
    override suspend fun deviceOverview(days: Int): DeviceOverview {
        val client = client ?: return DeviceOverview.EMPTY
        if (!isConnected()) return DeviceOverview.EMPTY
        val today = LocalDate.now(zone)
        val since = today.minusDays((days - 1).toLong()).atStartOfDay()
        val readings = readReadings(client, TimeRangeFilter.after(since))
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val todayRange = TimeRangeFilter.between(today.atStartOfDay(), today.plusDays(1).atStartOfDay())
        return DeviceOverview.build(readings, todayStart, countedApps(client, todayRange))
    }

    private suspend fun readReadings(
        client: HealthConnectClient,
        range: TimeRangeFilter
    ): List<DeviceReading> = SOURCE_TYPES.flatMap { (type, metric) ->
        try {
            client.readRecords(ReadRecordsRequest(type, range)).records.map { record ->
                DeviceReading(sourceOf(record), metric, endOf(record).toEpochMilli())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // a missing permission for one type shouldn't hide the others
            Log.w(TAG, "Could not read sources for ${type.simpleName}: ${error.message}")
            emptyList()
        }
    }

    // Health Connect drops the lower-priority app when two record the same thing; the apps it
    // kept are the aggregate's data origins.
    private suspend fun countedApps(
        client: HealthConnectClient,
        range: TimeRangeFilter
    ): Map<TrackedMetric, Set<String>> = COUNTED_BY.mapNotNull { (metric, aggregate) ->
        try {
            val result = client.aggregate(AggregateRequest(setOf(aggregate), range))
            metric to result.dataOrigins.map { it.packageName }.toSet()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Could not read counted apps for $metric: ${error.message}")
            null
        }
    }.toMap()

    private fun sourceOf(record: Record): WatchSource {
        val device = record.metadata.device
        val origin = record.metadata.dataOrigin.packageName
        return WatchSource(
            packageName = origin,
            appName = WatchSources.appName(origin),
            deviceName = WatchSources.deviceName(device?.manufacturer, device?.model),
            deviceKind = kindOf(device)
        )
    }

    private fun endOf(record: Record): Instant = when (record) {
        is StepsRecord -> record.endTime
        is SleepSessionRecord -> record.endTime
        is RestingHeartRateRecord -> record.time
        else -> Instant.EPOCH
    }

    private fun kindOf(device: Device?): SourceDeviceKind = when (device?.type) {
        null -> SourceDeviceKind.UNKNOWN
        Device.TYPE_WATCH -> SourceDeviceKind.WATCH
        Device.TYPE_FITNESS_BAND -> SourceDeviceKind.BAND
        Device.TYPE_RING -> SourceDeviceKind.RING
        Device.TYPE_PHONE -> SourceDeviceKind.PHONE
        Device.TYPE_UNKNOWN -> SourceDeviceKind.UNKNOWN
        else -> SourceDeviceKind.OTHER
    }

    // Nothing cached here.
    override fun disconnect() = Unit

    /** Takes back every Health Connect grant, for the dev panel's reset. */
    suspend fun revokeAccess(): Result<Unit> = try {
        client?.permissionController?.revokeAllPermissions()
        Result.success(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private suspend fun grantedPermissions(): Set<String>? = try {
        client?.permissionController?.getGrantedPermissions()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w(TAG, "Could not read Health Connect permissions: ${error.message}")
        null
    }

    private fun metricsFrom(day: LocalDate, totals: AggregationResult): HealthMetrics {
        val steps = (totals[StepsRecord.COUNT_TOTAL] ?: 0L).toInt()
        val activeMinutes =
            (totals[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.toMinutes() ?: 0L).toInt()
        return HealthMetrics(
            date = dateFormatter.format(day),
            steps = steps,
            distance = totals[DistanceRecord.DISTANCE_TOTAL]?.inKilometers ?: 0.0,
            calories = (totals[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0)
                .toInt(),
            heartRate = (totals[RestingHeartRateRecord.BPM_AVG] ?: 0L).toInt(),
            activeMinutes = activeMinutes,
            sleepMinutes =
                (totals[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.toMinutes() ?: 0L).toInt(),
            lastSyncTime = syncFormatter.format(LocalDate.now(zone)),
            activityLevel = ActivityLevel.from(steps, activeMinutes),
            timestamp = System.currentTimeMillis()
        )
    }

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    private val syncFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

    companion object {
        private const val TAG = "HealthConnectSource"

        const val NOT_AVAILABLE =
            "Health Connect is not available on this device. Install it from Play, or switch " +
                "on sample data."
        const val NOT_PERMITTED = "Grant Health Connect access to read your daily metrics."

        private val SOURCE_TYPES: List<Pair<KClass<out Record>, TrackedMetric>> = listOf(
            StepsRecord::class to TrackedMetric.STEPS,
            RestingHeartRateRecord::class to TrackedMetric.RESTING_HEART_RATE,
            SleepSessionRecord::class to TrackedMetric.SLEEP
        )

        private val COUNTED_BY = listOf(
            TrackedMetric.STEPS to StepsRecord.COUNT_TOTAL,
            TrackedMetric.RESTING_HEART_RATE to RestingHeartRateRecord.BPM_AVG,
            TrackedMetric.SLEEP to SleepSessionRecord.SLEEP_DURATION_TOTAL
        )

        private val AGGREGATES = setOf(
            StepsRecord.COUNT_TOTAL,
            DistanceRecord.DISTANCE_TOTAL,
            TotalCaloriesBurnedRecord.ENERGY_TOTAL,
            RestingHeartRateRecord.BPM_AVG,
            SleepSessionRecord.SLEEP_DURATION_TOTAL,
            ExerciseSessionRecord.EXERCISE_DURATION_TOTAL
        )
    }
}
