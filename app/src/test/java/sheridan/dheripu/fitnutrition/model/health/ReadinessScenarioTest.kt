package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The dev-panel scenarios give the readiness result they are named for. */
class ReadinessScenarioTest {
    private val today = LocalDate.of(2026, 12, 14)

    private fun readiness(scenario: HealthScenario, on: LocalDate = today) =
        ReadinessRule.evaluate(on.toString(), scenario.week(on))

    @Test
    fun badNightGivesALighterSessionForTheSleep() {
        assertEquals(Readiness.Lighter(ReadinessSignal.ShortSleep(336)), readiness(HealthScenario.BAD_NIGHT))
    }

    @Test
    fun restingHrAboveUsualGivesALighterSessionForTheHeartRate() {
        assertEquals(
            Readiness.Lighter(ReadinessSignal.RestingHrAboveUsual(76, 60)),
            readiness(HealthScenario.RESTING_HR_ABOVE_USUAL)
        )
    }

    @Test
    fun bothTogetherSuggestRestOrMobility() {
        assertTrue(readiness(HealthScenario.BAD_NIGHT_AND_HIGH_RESTING_HR) is Readiness.RestOrMobility)
    }

    @Test
    fun theOldBr5ScenarioAlsoEasesTheWorkout() {
        val r = readiness(HealthScenario.HIGH_RESTING_HR)
        assertTrue(r.eases)
    }

    @Test
    fun anEmptyDayChangesNothingAndSaysSo() {
        assertEquals(Readiness.NoData, readiness(HealthScenario.EMPTY_DAY))
    }

    @Test
    fun scenariosGiveTheSameResultOnAnyDate() {
        (0L until 60L).map { today.minusDays(it) }.forEach { date ->
            assertEquals(Readiness.Lighter(ReadinessSignal.ShortSleep(336)), readiness(HealthScenario.BAD_NIGHT, date))
            assertEquals(
                Readiness.Lighter(ReadinessSignal.RestingHrAboveUsual(76, 60)),
                readiness(HealthScenario.RESTING_HR_ABOVE_USUAL, date)
            )
        }
    }
}
