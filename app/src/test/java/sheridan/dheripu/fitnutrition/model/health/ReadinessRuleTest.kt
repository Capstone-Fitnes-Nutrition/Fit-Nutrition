package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import java.time.LocalDate

class ReadinessRuleTest {
    private val today = LocalDate.of(2026, 12, 14)

    /** A steady week: resting HR 58, 60, 62, 58, 60, 62, 60 (mean 60, SD ~1.6). */
    private val steadyWeek = listOf(58, 60, 62, 58, 60, 62, 60).mapIndexed { i, bpm ->
        HealthMetrics(date = today.minusDays(i + 1L).toString(), heartRate = bpm, sleepMinutes = 450)
    }

    private fun todayWith(sleep: Int = 0, bpm: Int = 0) =
        HealthMetrics(date = today.toString(), sleepMinutes = sleep, heartRate = bpm)

    private fun evaluate(vararg days: HealthMetrics, baseline: List<HealthMetrics> = steadyWeek) =
        ReadinessRule.evaluate(today.toString(), days.toList() + baseline)

    @Test
    fun noRecordForTodayMeansNoData() {
        assertEquals(Readiness.NoData, evaluate())
    }

    @Test
    fun emptyTodayRecordMeansNoData() {
        assertEquals(Readiness.NoData, evaluate(todayWith()))
    }

    @Test
    fun restingHrWithoutEnoughBaselineAndNoSleepIsNoData() {
        val r = evaluate(todayWith(bpm = 90), baseline = steadyWeek.take(2))
        assertEquals(Readiness.NoData, r)
    }

    @Test
    fun goodNightAndUsualHeartRateIsAsPlanned() {
        assertEquals(Readiness.AsPlanned(450, 61), evaluate(todayWith(sleep = 450, bpm = 61)))
    }

    @Test
    fun sevenHoursExactlyIsEnoughSleep() {
        val r = evaluate(todayWith(sleep = ReadinessRule.MIN_SLEEP_MINUTES))
        assertTrue(r is Readiness.AsPlanned)
    }

    @Test
    fun oneMinuteUnderSevenHoursIsShortSleep() {
        val r = evaluate(todayWith(sleep = ReadinessRule.MIN_SLEEP_MINUTES - 1))
        assertEquals(Readiness.Lighter(ReadinessSignal.ShortSleep(419)), r)
    }

    @Test
    fun shortSleepAloneGivesLighterWithTheHoursOnTheCard() {
        val r = evaluate(todayWith(sleep = 336, bpm = 60))
        assertEquals(Readiness.Lighter(ReadinessSignal.ShortSleep(336)), r)
        assertEquals("Lighter today: 5.6 h sleep", ReadinessText.line(r))
    }

    @Test
    fun restingHrClearlyAboveUsualGivesLighter() {
        val r = evaluate(todayWith(sleep = 450, bpm = 68))
        assertEquals(Readiness.Lighter(ReadinessSignal.RestingHrAboveUsual(68, 60)), r)
        assertEquals("Lighter today: resting HR 68 vs your usual 60", ReadinessText.line(r))
    }

    @Test
    fun aRiseWithinOneSdIsNotFlagged() {
        // mean 60, SD ~1.63: 61 is inside one SD
        assertTrue(evaluate(todayWith(sleep = 450, bpm = 61)) is Readiness.AsPlanned)
    }

    @Test
    fun theLineIsOneSdAboveTheMean() {
        val baseline = ReadinessRule.restingBaseline(today.toString(), steadyWeek)!!
        assertEquals(60.0, baseline.mean, 1e-9)
        assertEquals(1.633, baseline.sd, 1e-3)
        assertFalse(baseline.isRaised(61)) // +1.0 < 1 SD
        assertTrue(baseline.isRaised(62)) // +2.0 > 1 SD and > 2% of 60 (1.2)
    }

    @Test
    fun aFlatWeekStillNeedsMoreThanTwoPercent() {
        val flat = (1..7).map { HealthMetrics(date = today.minusDays(it.toLong()).toString(), heartRate = 60) }
        val baseline = ReadinessRule.restingBaseline(today.toString(), flat)!!
        assertEquals(0.0, baseline.sd, 1e-9)
        assertFalse(baseline.isRaised(61)) // +1 is under 2% of 60
        assertTrue(baseline.isRaised(62)) // +2 is over 1.2
    }

    @Test
    fun bothSignalsSuggestRestOrMobility() {
        val r = evaluate(todayWith(sleep = 336, bpm = 70))
        assertEquals(
            Readiness.RestOrMobility(
                listOf(ReadinessSignal.ShortSleep(336), ReadinessSignal.RestingHrAboveUsual(70, 60))
            ),
            r
        )
        assertEquals(
            "Rest or light mobility today: 5.6 h sleep and resting HR 70 vs your usual 60",
            ReadinessText.line(r)
        )
        assertTrue(r.eases)
    }

    @Test
    fun sleepMissingButHeartRateUsualIsAsPlanned() {
        assertEquals(Readiness.AsPlanned(null, 60), evaluate(todayWith(bpm = 60)))
    }

    @Test
    fun heartRateMissingButShortSleepIsStillLighter() {
        assertTrue(evaluate(todayWith(sleep = 300)) is Readiness.Lighter)
    }

    @Test
    fun baselineIgnoresTodayFutureDaysAndEmptyReadings() {
        val noisy = steadyWeek + listOf(
            HealthMetrics(date = today.plusDays(1).toString(), heartRate = 200),
            HealthMetrics(date = today.minusDays(2).toString(), heartRate = 0)
        )
        val baseline = ReadinessRule.restingBaseline(today.toString(), noisy + todayWith(bpm = 99))!!
        assertEquals(60.0, baseline.mean, 1e-9)
    }

    @Test
    fun baselineUsesOnlyTheSevenNewestDaysBeforeToday() {
        val old = HealthMetrics(date = today.minusDays(20).toString(), heartRate = 120)
        val baseline = ReadinessRule.restingBaseline(today.toString(), steadyWeek + old)!!
        assertEquals(60.0, baseline.mean, 1e-9)
    }

    @Test
    fun underAFullWeekTheTypicalTenPercentCvIsUsed() {
        // 4 days at 60: own SD would be 0, so the 10% typical CV (6 bpm) applies instead
        val short = (1..4).map { HealthMetrics(date = today.minusDays(it.toLong()).toString(), heartRate = 60) }
        val baseline = ReadinessRule.restingBaseline(today.toString(), short)!!
        assertEquals(6.0, baseline.sd, 1e-9)
        assertFalse(baseline.isRaised(66)) // +6 is not more than 1 x 6
        assertTrue(baseline.isRaised(67))
    }

    @Test
    fun withAFullWeekTheUsersOwnSdIsUsed() {
        val baseline = ReadinessRule.restingBaseline(today.toString(), steadyWeek)!!
        assertEquals(1.633, baseline.sd, 1e-3)
    }

    @Test
    fun fewerThanThreeBaselineDaysGivesNoBaseline() {
        assertNull(ReadinessRule.restingBaseline(today.toString(), steadyWeek.take(2)))
    }

    @Test
    fun noDataAndAsPlannedDoNotEase() {
        assertFalse(Readiness.NoData.eases)
        assertFalse(Readiness.AsPlanned(450, 60).eases)
        assertEquals("No watch data today", ReadinessText.line(Readiness.NoData))
        assertEquals("Ready as planned: 7.5 h sleep, resting HR 60", ReadinessText.line(Readiness.AsPlanned(450, 60)))
    }
}
