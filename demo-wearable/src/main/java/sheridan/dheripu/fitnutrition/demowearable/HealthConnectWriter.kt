package sheridan.dheripu.fitnutrition.demowearable

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Writes [DemoWeek] into Health Connect as records from a "Demo watch".
 *
 * Health Connect only lets an app delete what it wrote itself, so [clear] removes this app's
 * sample data and nothing else. Every sync clears first, so syncing twice does not double up.
 */
class HealthConnectWriter(
    private val client: HealthConnectClient,
    private val zone: ZoneId = ZoneId.systemDefault(),
    // FitNutrition shows this name as the watch the data came from.
    private val device: Device = Device(type = Device.TYPE_WATCH, model = DEVICE_NAME)
) {

    suspend fun sync(today: LocalDate, now: Instant = Instant.now()): List<DemoDay> {
        clear(today)
        val week = DemoWeek.endingOn(today)
        client.insertRecords(week.flatMap { recordsFor(it, now) })
        return week
    }

    /**
     * Replaces the last week with [days] (oldest first, ending today), for the dev panel.
     * [append] keeps what is there, for a second device; [dayRecords] false leaves out
     * calories, distance and exercise, for a device worn only at night.
     */
    suspend fun writeWeek(
        days: List<DemoDay>,
        now: Instant = Instant.now(),
        append: Boolean = false,
        dayRecords: Boolean = true
    ) {
        val today = days.lastOrNull()?.date ?: return
        if (!append) clear(today)
        client.insertRecords(days.flatMap { recordsFor(it, now, dayRecords) })
    }

    /** Replaces one day, for the demo panel. Only this app's records for that day go. */
    suspend fun writeDay(day: DemoDay, now: Instant = Instant.now()) {
        clearDay(day.date)
        client.insertRecords(recordsFor(day, now))
    }

    suspend fun clearDay(date: LocalDate) {
        val range = TimeRangeFilter.between(
            date.atStartOfDay(zone).toInstant(),
            date.plusDays(1).atStartOfDay(zone).toInstant()
        )
        RECORD_TYPES.forEach { client.deleteRecords(it, range) }
    }

    suspend fun clear(today: LocalDate) {
        val range = TimeRangeFilter.between(
            today.minusDays(DemoWeek.size.toLong()).atStartOfDay(zone).toInstant(),
            today.plusDays(1).atStartOfDay(zone).toInstant()
        )
        RECORD_TYPES.forEach { client.deleteRecords(it, range) }
    }

    /**
     * Times are picked inside the day and never after [now], since a watch cannot have recorded
     * the future. Sleep sits in the early hours so that it counts toward its own calendar day,
     * which is how FitNutrition groups it.
     */
    private fun recordsFor(day: DemoDay, now: Instant, dayRecords: Boolean = true): List<Record> {
        val midnight = day.date.atStartOfDay(zone).toInstant()
        val endOfDay = day.date.plusDays(1).atStartOfDay(zone).toInstant()
        val latest = minOf(now.minusSeconds(60), endOfDay)
        val sleepStart = clamp(midnight.plus(Duration.ofMinutes(40)), midnight, latest)
        val asleep = Duration.ofMinutes(day.sleepMinutes.toLong())
        val sleepEnd = clamp(sleepStart.plus(asleep), sleepStart, latest)
        val dayStart = maxOf(sleepEnd, at(day.date, LocalTime.of(7, 0)))
            .let { if (it >= latest) sleepEnd else it }
        val dayEnd = clamp(at(day.date, LocalTime.of(21, 30)), dayStart, latest)

        return buildList {
            if (sleepEnd > sleepStart) add(sleep(sleepStart, sleepEnd))
            // Health Connect rejects zero counts, so a zeroed field from the panel is left out
            if (day.restingHeartRate > 0) {
                add(
                    RestingHeartRateRecord(
                        sleepEnd, offset(sleepEnd), day.restingHeartRate.toLong(), meta()
                    )
                )
            }
            if (!dayRecords) return@buildList
            if (dayEnd > dayStart && day.steps >= STEP_BLOCKS) {
                addAll(steps(day, dayStart, dayEnd))
                add(distance(day, dayStart, dayEnd))
            }
            if (dayEnd > dayStart) {
                exercise(day, dayStart, dayEnd)?.let(::add)
            }
            val caloriesEnd = maxOf(dayEnd, midnight.plusSeconds(60))
            add(
                TotalCaloriesBurnedRecord(
                    midnight, offset(midnight), caloriesEnd, offset(caloriesEnd),
                    Energy.kilocalories(day.caloriesKcal), meta()
                )
            )
        }
    }

    private fun sleep(start: Instant, end: Instant) = SleepSessionRecord(
        startTime = start, startZoneOffset = offset(start),
        endTime = end, endZoneOffset = offset(end),
        metadata = meta(), title = "Sleep"
    )

    /** The day's steps in four even blocks, the way a watch reports them in batches. */
    private fun steps(day: DemoDay, start: Instant, end: Instant): List<StepsRecord> {
        val slice = Duration.between(start, end).dividedBy(STEP_BLOCKS.toLong())
        return (0 until STEP_BLOCKS).map { block ->
            val blockStart = start.plus(slice.multipliedBy(block.toLong()))
            val blockEnd = if (block == STEP_BLOCKS - 1) end else blockStart.plus(slice)
            val count = day.steps / STEP_BLOCKS + if (block == 0) day.steps % STEP_BLOCKS else 0
            StepsRecord(
                blockStart, offset(blockStart), blockEnd, offset(blockEnd), count.toLong(), meta()
            )
        }
    }

    private fun distance(day: DemoDay, start: Instant, end: Instant) = DistanceRecord(
        start, offset(start), end, offset(end), Length.meters(day.distanceMetres), meta()
    )

    private fun exercise(day: DemoDay, start: Instant, end: Instant): ExerciseSessionRecord? {
        if (day.exerciseMinutes == 0) return null
        val sessionEnd = minOf(start.plus(Duration.ofMinutes(day.exerciseMinutes.toLong())), end)
        if (sessionEnd <= start) return null
        return ExerciseSessionRecord(
            startTime = start, startZoneOffset = offset(start),
            endTime = sessionEnd, endZoneOffset = offset(sessionEnd),
            metadata = meta(),
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            title = "Morning run"
        )
    }

    private fun meta(): Metadata = Metadata.autoRecorded(device)

    private fun offset(instant: Instant) = zone.rules.getOffset(instant)

    private fun at(date: LocalDate, time: LocalTime): Instant =
        date.atTime(time).atZone(zone).toInstant()

    private fun clamp(value: Instant, low: Instant, high: Instant): Instant =
        if (high < low) low else minOf(maxOf(value, low), high)

    companion object {
        private const val STEP_BLOCKS = 4
        const val DEVICE_NAME = "Simulated Pixel Watch"

        private val RECORD_TYPES: List<KClass<out Record>> = listOf(
            StepsRecord::class,
            DistanceRecord::class,
            TotalCaloriesBurnedRecord::class,
            RestingHeartRateRecord::class,
            SleepSessionRecord::class,
            ExerciseSessionRecord::class
        )

        val PERMISSIONS: Set<String> =
            RECORD_TYPES.map { HealthPermission.getWritePermission(it) }.toSet()
    }
}
