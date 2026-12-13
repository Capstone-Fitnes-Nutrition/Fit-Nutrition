package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DevPanelStateTest {

    private val today = LocalDate.of(2026, 12, 12)

    @Test
    fun startsWithNothingForced() {
        val state = DevPanelState()
        assertEquals(ForcedOutcome.AS_IT_HAPPENS, state.outcome)
        assertEquals(HealthScenario.NORMAL_WEEK, state.scenario)
        assertEquals(SimulatedWatch.PIXEL_WATCH, state.watch)
    }

    @Test
    fun aForcedOutcomeIsUsedOnce() {
        val (used, after) = DevPanelState(outcome = ForcedOutcome.DENIED).takeOutcome()
        assertEquals(ForcedOutcome.DENIED, used)
        assertEquals(ForcedOutcome.AS_IT_HAPPENS, after.outcome)
    }

    @Test
    fun clearingKeepsTheWatchButResetsScenarioAndOutcome() {
        val state = DevPanelState(
            SimulatedWatch.GARMIN, HealthScenario.EMPTY_DAY, ForcedOutcome.NO_WATCH
        ).cleared()
        assertEquals(DevPanelState(watch = SimulatedWatch.GARMIN), state)
    }

    @Test
    fun everyFailureScreenCanBeForced() {
        val forced = ForcedOutcome.entries.mapNotNull { it.failure }.toSet()
        assertEquals(ConnectFailure.entries.toSet(), forced)
    }

    @Test
    fun asItHappensKeepsTheRealOutcome() {
        val natural = ConnectOutcome.Failed(ConnectFailure.NO_WATCH_DATA)
        assertEquals(natural, ForcedOutcome.AS_IT_HAPPENS.resolve(natural))
        assertEquals(
            ConnectOutcome.Connected,
            ForcedOutcome.SUCCESS.resolve(natural)
        )
        assertEquals(
            ConnectOutcome.Failed(ConnectFailure.READ_FAILED),
            ForcedOutcome.NOT_RESPONDING.resolve(ConnectOutcome.Connected)
        )
    }

    @Test
    fun onlyDeniedAndMissingStopBeforeReading() {
        val early = ForcedOutcome.entries.filter { it.stopsBeforeReading }.toSet()
        assertEquals(setOf(ForcedOutcome.DENIED, ForcedOutcome.NO_HEALTH_CONNECT), early)
        assertFalse(ForcedOutcome.SUCCESS.failsTheRead)
        assertTrue(ForcedOutcome.NOT_RESPONDING.failsTheRead)
    }

    @Test
    fun normalWeekTripsNoAlert() {
        val week = HealthScenario.NORMAL_WEEK.week(today)
        assertEquals(7, week.size)
        assertTrue(HealthAlertEvaluator.evaluate(week.first(), week).isEmpty())
    }

    @Test
    fun highRestingHeartRateTripsOnlyBr5() {
        val week = HealthScenario.HIGH_RESTING_HR.week(today)
        val types = HealthAlertEvaluator.evaluate(week.first(), week).map { it.type }
        assertEquals(listOf(HealthAlertType.HIGH_RESTING_HEART_RATE), types)
    }

    @Test
    fun shortNightsTripOnlyBr4() {
        val week = HealthScenario.SHORT_NIGHTS.week(today)
        val types = HealthAlertEvaluator.evaluate(week.first(), week).map { it.type }
        assertEquals(listOf(HealthAlertType.POOR_SLEEP_STREAK), types)
    }

    @Test
    fun veryActiveDayIsHighActivityToday() {
        val day = HealthScenario.VERY_ACTIVE_DAY.week(today).first()
        assertEquals("HIGH", day.activityLevel)
        assertTrue(day.steps > 15_000)
    }

    @Test
    fun emptyDayHasNothingTodayButKeepsTheWeek() {
        val week = HealthScenario.EMPTY_DAY.week(today)
        assertEquals(0, week.first().steps)
        assertEquals(0, week.first().heartRate)
        assertEquals(today.toString(), week.first().date)
        assertTrue(week.drop(1).all { it.steps > 0 })
    }

    @Test
    fun sampleSourceUsesTheChosenWatchLabels() {
        val source = SimulatedWatch.GALAXY_WATCH.sampleSource()
        assertEquals("Galaxy Watch", source.deviceName)
        assertEquals("Samsung Health", source.appName)
        assertEquals(WatchSources.SAMPLE_PACKAGE, source.packageName)
    }

    @Test
    fun oneDeviceSendsEverything() {
        val state = DevPanelState()
        assertEquals(TrackedMetric.entries.toSet(), state.watchMetrics)
        assertTrue(state.secondDeviceMetrics.isEmpty())
        TrackedMetric.entries.forEach { assertEquals(state.watch, state.deviceFor(it)) }
    }

    @Test
    fun aSecondDeviceTakesTheNight() {
        val state = DevPanelState(secondDevice = SimulatedWatch.OURA)
        assertEquals(setOf(TrackedMetric.STEPS), state.watchMetrics)
        assertEquals(
            setOf(TrackedMetric.SLEEP, TrackedMetric.RESTING_HEART_RATE),
            state.secondDeviceMetrics
        )
        assertEquals(SimulatedWatch.PIXEL_WATCH, state.deviceFor(TrackedMetric.STEPS))
        assertEquals(SimulatedWatch.OURA, state.deviceFor(TrackedMetric.SLEEP))
    }

    @Test
    fun clearingKeepsTheSecondDevice() {
        val state = DevPanelState(secondDevice = SimulatedWatch.OURA).cleared()
        assertEquals(SimulatedWatch.OURA, state.secondDevice)
    }
}
