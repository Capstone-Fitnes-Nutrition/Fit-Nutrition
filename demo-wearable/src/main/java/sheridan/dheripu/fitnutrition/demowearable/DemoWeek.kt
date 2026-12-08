package sheridan.dheripu.fitnutrition.demowearable

import java.time.LocalDate

/** One day of what the demo watch "recorded". */
data class DemoDay(
    val date: LocalDate,
    val steps: Int,
    val sleepMinutes: Int,
    val restingHeartRate: Int,
    val exerciseMinutes: Int
) {
    val distanceMetres: Double get() = steps * METRES_PER_STEP
    val caloriesKcal: Double get() = RESTING_KCAL + steps / STEPS_PER_KCAL

    private companion object {
        const val METRES_PER_STEP = 0.78
        const val RESTING_KCAL = 1_650.0
        const val STEPS_PER_KCAL = 22.0
    }
}

/**
 * The fixed sample week the demo watch writes, oldest first and ending today.
 *
 * It is written to tell a story on camera: four ordinary days, then three short nights in a row
 * with the resting heart rate climbing past 100 bpm today. That trips both FitNutrition alerts
 * (poor sleep streak and high resting heart rate) from data the app reads out of Health Connect.
 */
object DemoWeek {

    private val STEPS = listOf(9_420, 11_870, 8_150, 12_430, 6_980, 5_210, 4_380)
    private val SLEEP_MINUTES = listOf(452, 431, 468, 418, 322, 305, 288)
    private val RESTING_HEART_RATE = listOf(61, 59, 62, 63, 72, 84, 104)
    private val EXERCISE_MINUTES = listOf(35, 48, 0, 52, 30, 0, 20)

    val size: Int get() = STEPS.size

    fun endingOn(today: LocalDate): List<DemoDay> = STEPS.indices.map { index ->
        DemoDay(
            date = today.minusDays((size - 1 - index).toLong()),
            steps = STEPS[index],
            sleepMinutes = SLEEP_MINUTES[index],
            restingHeartRate = RESTING_HEART_RATE[index],
            exerciseMinutes = EXERCISE_MINUTES[index]
        )
    }
}
