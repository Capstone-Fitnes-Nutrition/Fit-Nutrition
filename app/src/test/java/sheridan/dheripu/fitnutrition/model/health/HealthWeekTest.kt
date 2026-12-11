package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.HealthMetrics

class HealthWeekTest {

    @Test
    fun freshDaysReplaceOldOnesWithTheSameDate() {
        val shown = listOf(day("2026-12-11", sleep = 480), day("2026-12-10", sleep = 470))
        val fresh = listOf(day("2026-12-11", sleep = 300), day("2026-12-10", sleep = 310))

        val week = HealthWeek.merge(fresh, shown, limit = 7)

        assertEquals(listOf(300, 310), week.map { it.sleepMinutes })
    }

    @Test
    fun keepsNewestFirstUpToTheLimit() {
        val shown = (1..5).map { day("2026-12-0$it", sleep = 400) }
        val fresh = listOf(day("2026-12-08", sleep = 400), day("2026-12-07", sleep = 400))

        val week = HealthWeek.merge(fresh, shown, limit = 3)

        assertEquals(listOf("2026-12-08", "2026-12-07", "2026-12-05"), week.map { it.date })
    }

    // the bug: switching on sample data updated Today, but the week and alerts kept old data
    @Test
    fun alertsFollowTheSampleWeekOnceItIsMerged() {
        val oldWeek = listOf(
            day("2026-12-11", sleep = 480), day("2026-12-10", sleep = 480),
            day("2026-12-09", sleep = 480)
        )
        val sampleWeek = listOf(
            day("2026-12-11", sleep = 300), day("2026-12-10", sleep = 320),
            day("2026-12-09", sleep = 340)
        )
        assertTrue(HealthAlertEvaluator.evaluate(null, oldWeek).isEmpty())

        val week = HealthWeek.merge(sampleWeek, oldWeek, limit = 7)

        assertEquals(
            listOf(HealthAlertType.POOR_SLEEP_STREAK),
            HealthAlertEvaluator.evaluate(sampleWeek.first(), week).map { it.type }
        )
    }

    @Test
    fun daysWithoutADateAreDropped() {
        val week = HealthWeek.merge(listOf(HealthMetrics(sleepMinutes = 300)), emptyList(), 7)

        assertTrue(week.isEmpty())
    }

    private fun day(date: String, sleep: Int) = HealthMetrics(date = date, sleepMinutes = sleep)
}
