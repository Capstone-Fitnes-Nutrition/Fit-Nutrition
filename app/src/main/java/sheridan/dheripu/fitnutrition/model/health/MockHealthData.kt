package sheridan.dheripu.fitnutrition.model.health

import sheridan.dheripu.fitnutrition.model.HealthMetrics
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random

/**
 * Generates fake but realistic health days. The same date always gives the same numbers,
 * so tests can check them. Weekends have more steps and every 7th night is poor sleep.
 */
object MockHealthData {

    fun recentDays(endDate: LocalDate, days: Int): List<HealthMetrics> =
        (0 until days).map { day(endDate.minusDays(it.toLong())) }

    fun day(date: LocalDate): HealthMetrics {
        // seed with the date so the same day always comes out the same
        val random = Random(date.toEpochDay())
        val weekend = date.dayOfWeek.value >= SATURDAY
        val baseSteps = if (weekend) WEEKEND_BASE_STEPS else WEEKDAY_BASE_STEPS
        val steps = baseSteps + random.nextInt(-STEP_SPREAD, STEP_SPREAD)
        val activeMinutes = (steps / STEPS_PER_ACTIVE_MINUTE) + random.nextInt(0, 12)
        val poorNight = abs(date.toEpochDay()) % POOR_SLEEP_EVERY == 0L
        val sleepMinutes = if (poorNight) {
            POOR_SLEEP_BASE_MINUTES + random.nextInt(0, 40)
        } else {
            GOOD_SLEEP_BASE_MINUTES + random.nextInt(0, 70)
        }
        return HealthMetrics(
            date = date.toString(),
            steps = steps,
            distance = (steps * METRES_PER_STEP / METRES_PER_KM).roundTo(2),
            calories = RESTING_CALORIES + (steps / STEPS_PER_CALORIE),
            heartRate = RESTING_HEART_RATE_BASE + random.nextInt(0, 12) +
                if (poorNight) POOR_SLEEP_HEART_RATE_PENALTY else 0,
            activeMinutes = activeMinutes,
            sleepMinutes = sleepMinutes,
            lastSyncTime = "Mock data for $date",
            activityLevel = ActivityLevel.from(steps, activeMinutes),
            timestamp = date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        )
    }

    private fun Double.roundTo(decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10 }
        return Math.round(this * factor) / factor
    }

    private const val SATURDAY = 6
    private const val WEEKDAY_BASE_STEPS = 7_200
    private const val WEEKEND_BASE_STEPS = 11_500
    private const val STEP_SPREAD = 2_600
    private const val STEPS_PER_ACTIVE_MINUTE = 420
    private const val STEPS_PER_CALORIE = 22
    private const val RESTING_CALORIES = 1_650
    private const val METRES_PER_STEP = 0.78
    private const val METRES_PER_KM = 1_000
    private const val RESTING_HEART_RATE_BASE = 58
    private const val POOR_SLEEP_HEART_RATE_PENALTY = 6
    private const val POOR_SLEEP_EVERY = 7L
    private const val POOR_SLEEP_BASE_MINUTES = 280
    private const val GOOD_SLEEP_BASE_MINUTES = 400
}
