package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Sensitivity check for the one number in the readiness rule that the sources give as a
 * range: the fewest baseline days (Plews et al. 2014b, via Buchheit 2014: 3 to 4 a week).
 * Over a year of generated weeks, the decision is the same at 3, 4 and 5 days whenever the
 * user has a full week of history. The choice only matters for someone with exactly 3 days
 * saved, who is judged on heart rate at 3 and on sleep alone at 4.
 */
class RestingHrBaselineSensitivityTest {
    private val start = LocalDate.of(2026, 1, 1)

    @Test
    fun withAFullWeekTheMinimumDaysDoNotChangeAnyDecision() {
        var flagged = 0
        (0L until 365L).map { start.plusDays(it) }.forEach { today ->
            val week = MockHealthData.recentDays(today, 8)
            val at3 = ReadinessRule.evaluate(today.toString(), week, minBaselineDays = 3)
            val at4 = ReadinessRule.evaluate(today.toString(), week, minBaselineDays = 4)
            val at5 = ReadinessRule.evaluate(today.toString(), week, minBaselineDays = 5)
            assertEquals(at3, at4)
            assertEquals(at3, at5)
            if (at3.eases) flagged++
        }
        // the generated data does trip the rule, so the comparison is not trivially equal
        assertTrue(flagged > 0)
    }

    @Test
    fun withExactlyThreeDaysOnlyTheHeartRatePartDependsOnTheChoice() {
        val today = LocalDate.of(2026, 12, 14)
        val history = (1L..3L).map {
            MockHealthData.day(today.minusDays(it)).copy(heartRate = 60, sleepMinutes = 450)
        }
        val todayRecord = MockHealthData.day(today).copy(heartRate = 75, sleepMinutes = 450)
        val days = history + todayRecord

        assertTrue(ReadinessRule.evaluate(today.toString(), days, minBaselineDays = 3).eases)
        assertEquals(
            Readiness.AsPlanned(450, null),
            ReadinessRule.evaluate(today.toString(), days, minBaselineDays = 4)
        )
    }
}
