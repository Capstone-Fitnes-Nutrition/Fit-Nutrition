package sheridan.dheripu.fitnutrition.demowearable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DemoWeekTest {

    private val today = LocalDate.of(2026, 12, 9)
    private val week = DemoWeek.endingOn(today)

    @Test
    fun weekIsSevenConsecutiveDaysEndingToday() {
        assertEquals(7, week.size)
        assertEquals(today, week.last().date)
        week.zipWithNext().forEach { (earlier, later) ->
            assertEquals(earlier.date.plusDays(1), later.date)
        }
    }

    @Test
    fun lastThreeNightsAreUnderSixHoursSoThePoorSleepAlertFires() {
        assertTrue(week.takeLast(3).all { it.sleepMinutes < 360 })
        assertTrue(week[week.size - 4].sleepMinutes >= 360)
    }

    @Test
    fun todaysRestingHeartRateIsAboveOneHundredSoTheHeartRateAlertFires() {
        assertTrue(week.last().restingHeartRate > 100)
        assertTrue(week.dropLast(1).all { it.restingHeartRate in 50..100 })
    }

    @Test
    fun distanceAndCaloriesFollowSteps() {
        val day = week.first()
        assertEquals(day.steps * 0.78, day.distanceMetres, 1e-9)
        assertTrue(day.caloriesKcal > 1_650.0)
    }
}
