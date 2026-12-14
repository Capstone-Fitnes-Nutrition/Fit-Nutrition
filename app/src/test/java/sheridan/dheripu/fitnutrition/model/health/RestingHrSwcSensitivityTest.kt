package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Sensitivity check for the smallest worthwhile change: Buchheit (2014) gives two published
 * options, 0.5 x CV and 1 x CV. The demo scenarios and clear cases decide the same way under
 * both; on a year of generated weeks the looser 0.5 x CV flags more days, which is why the
 * stricter 1 x CV is used (it eases a session only on a clear rise).
 */
class RestingHrSwcSensitivityTest {

    @Test
    fun demoScenariosDecideTheSameAtHalfAndOneCv() {
        val today = LocalDate.of(2026, 12, 14)
        HealthScenario.entries.forEach { scenario ->
            val week = scenario.week(today)
            val strict = ReadinessRule.evaluate(today.toString(), week, swcMultiplier = 1.0)
            val loose = ReadinessRule.evaluate(today.toString(), week, swcMultiplier = 0.5)
            if (scenario in DEMO) assertEquals(scenario.name, strict, loose)
        }
    }

    @Test
    fun halfCvFlagsAtLeastAsOftenAsOneCvAndTheGapIsReported() {
        val start = LocalDate.of(2026, 1, 1)
        var strictFlags = 0
        var looseFlags = 0
        (0L until 365L).map { start.plusDays(it) }.forEach { today ->
            val week = MockHealthData.recentDays(today, 8)
            val strict = ReadinessRule.evaluate(today.toString(), week, swcMultiplier = 1.0)
            val loose = ReadinessRule.evaluate(today.toString(), week, swcMultiplier = 0.5)
            if (strict.raisedHr()) strictFlags++
            if (loose.raisedHr()) looseFlags++
            // everything 1 x CV flags, 0.5 x CV flags too
            if (strict.raisedHr()) assertTrue(loose.raisedHr())
        }
        println("SWC sensitivity over 365 generated days: resting HR flagged on " +
            "$strictFlags days at 1 x CV, $looseFlags days at 0.5 x CV")
        assertTrue(looseFlags >= strictFlags)
    }

    private fun Readiness.raisedHr(): Boolean = when (this) {
        is Readiness.Lighter -> signal is ReadinessSignal.RestingHrAboveUsual
        is Readiness.RestOrMobility -> signals.any { it is ReadinessSignal.RestingHrAboveUsual }
        else -> false
    }

    private companion object {
        val DEMO = setOf(
            HealthScenario.BAD_NIGHT,
            HealthScenario.RESTING_HR_ABOVE_USUAL,
            HealthScenario.BAD_NIGHT_AND_HIGH_RESTING_HR,
            HealthScenario.HIGH_RESTING_HR,
            HealthScenario.EMPTY_DAY
        )
    }
}
