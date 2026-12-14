package sheridan.dheripu.fitnutrition.model.health

import sheridan.dheripu.fitnutrition.model.HealthMetrics
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One thing from the watch that says today's workout should be easier. */
sealed interface ReadinessSignal {
    /** Last night's sleep was under the recommended minimum. */
    data class ShortSleep(val minutes: Int) : ReadinessSignal

    /** Today's resting heart rate is clearly above the user's own recent average. */
    data class RestingHrAboveUsual(val todayBpm: Int, val usualBpm: Int) : ReadinessSignal
}

/** How hard today's workout should be, judged from last night's sleep and resting heart rate. */
sealed interface Readiness {
    /** Neither sleep nor a usable resting heart rate is known, so nothing changes. */
    data object NoData : Readiness

    /** Data was there and nothing was flagged. */
    data class AsPlanned(val sleepMinutes: Int?, val restingBpm: Int?) : Readiness

    /** One signal flagged: same exercises at the easy end of the ACSM 2026 ranges. */
    data class Lighter(val signal: ReadinessSignal) : Readiness

    /** Both signals flagged: suggest rest or light mobility instead of a full session. */
    data class RestOrMobility(val signals: List<ReadinessSignal>) : Readiness

    /** True when the workout prescription should be eased. */
    val eases: Boolean get() = this is Lighter || this is RestOrMobility
}

/**
 * The readiness rule. Every threshold comes from a published source:
 *
 * - Short sleep is under 7 h. Adults should sleep 7 or more hours a night on a regular basis
 *   (Watson et al. 2015, AASM/SRS consensus, Sleep 38(6):843-844, doi 10.5665/sleep.4716).
 * - Resting heart rate counts as raised only against the user's own baseline, not a fixed
 *   number. Buchheit (2014, Front Physiol 5:73, doi 10.3389/fphys.2014.00073, section
 *   "Determining the smallest worthwhile change") recommends the individual's own day-to-day
 *   variation as the reference, with the smallest worthwhile change set at 0.5 or 1 x that
 *   variation; we take the stricter 1 x SD (Plews et al. 2012, cited there). Table 1 of the
 *   same paper gives about 2% as the smallest worthwhile change in resting HR, so a rise must
 *   also be over 2% of the baseline. That stops a flat week (SD near 0) flagging a 1 bpm rise.
 * - The baseline needs at least 3 days in the 7 before today. Buchheit (2014) cites Plews
 *   et al. (2014b): at least 3 to 4 recordings a week are needed to follow resting HR(V)
 *   trends. We use the lower bound, 3; RestingHrBaselineSensitivityTest checks 3 against 4.
 *
 * The record for a date holds the sleep that ended that morning and that day's resting HR,
 * as Health Connect's daily aggregate reports them.
 */
object ReadinessRule {
    /** Watson et al. 2015: 7 h or more. */
    const val MIN_SLEEP_MINUTES = 7 * 60

    /** Buchheit 2014 / Plews et al. 2012: smallest worthwhile change = 1 x the user's SD. */
    const val SWC_SD_MULTIPLIER = 1.0

    /** Buchheit 2014, Table 1: smallest worthwhile change in resting HR is about 2%. */
    const val SWC_MIN_FRACTION = 0.02

    /** Buchheit 2014 citing Plews et al. 2014b: at least 3 to 4 recordings a week. */
    const val DEFAULT_MIN_BASELINE_DAYS = 3

    /** The baseline window: the user's own last 7 days, as in the brief. */
    const val BASELINE_DAYS = 7

    /**
     * Readiness for [today] from [days] (any order, may include today and older days).
     * [minBaselineDays] is only changed by the sensitivity test.
     */
    fun evaluate(
        today: String,
        days: List<HealthMetrics>,
        minBaselineDays: Int = DEFAULT_MIN_BASELINE_DAYS
    ): Readiness {
        val todayRecord = days.firstOrNull { it.date == today }
        val sleep = todayRecord?.sleepMinutes?.takeIf { it > 0 }
        val resting = todayRecord?.heartRate?.takeIf { it > 0 }
        val baseline = restingBaseline(today, days, minBaselineDays)

        val signals = buildList {
            if (sleep != null && sleep < MIN_SLEEP_MINUTES) add(ReadinessSignal.ShortSleep(sleep))
            if (resting != null && baseline != null && baseline.isRaised(resting)) {
                add(ReadinessSignal.RestingHrAboveUsual(resting, baseline.mean.roundToInt()))
            }
        }
        val restingUsable = resting != null && baseline != null
        return when {
            signals.size >= 2 -> Readiness.RestOrMobility(signals)
            signals.size == 1 -> Readiness.Lighter(signals.single())
            sleep == null && !restingUsable -> Readiness.NoData
            else -> Readiness.AsPlanned(sleep, resting.takeIf { restingUsable })
        }
    }

    /** Mean and SD of resting HR over the [BASELINE_DAYS] days before [today]. */
    internal fun restingBaseline(
        today: String,
        days: List<HealthMetrics>,
        minBaselineDays: Int = DEFAULT_MIN_BASELINE_DAYS
    ): Baseline? {
        val values = days
            .filter { it.date < today && it.heartRate > 0 }
            .distinctBy { it.date }
            .sortedByDescending { it.date }
            .take(BASELINE_DAYS)
            .map { it.heartRate.toDouble() }
        if (values.size < minBaselineDays) return null
        val mean = values.average()
        val sd = if (values.size < 2) 0.0 else {
            sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
        }
        return Baseline(mean, sd)
    }

    internal data class Baseline(val mean: Double, val sd: Double) {
        /** Over the mean by more than 1 SD and by more than 2% of the mean. */
        fun isRaised(bpm: Int): Boolean {
            val rise = bpm - mean
            return rise > SWC_SD_MULTIPLIER * sd && rise > SWC_MIN_FRACTION * mean
        }
    }
}

/** The line the workout card shows for each readiness result. */
object ReadinessText {
    fun line(readiness: Readiness): String = when (readiness) {
        Readiness.NoData -> "No watch data today"
        is Readiness.AsPlanned -> "Ready as planned: " +
            listOfNotNull(
                readiness.sleepMinutes?.let { "${hours(it)} h sleep" },
                readiness.restingBpm?.let { "resting HR $it" }
            ).joinToString(", ")
        is Readiness.Lighter -> "Lighter today: ${describe(readiness.signal)}"
        is Readiness.RestOrMobility -> "Rest or light mobility today: " +
            readiness.signals.joinToString(" and ") { describe(it) }
    }

    private fun describe(signal: ReadinessSignal): String = when (signal) {
        is ReadinessSignal.ShortSleep -> "${hours(signal.minutes)} h sleep"
        is ReadinessSignal.RestingHrAboveUsual ->
            "resting HR ${signal.todayBpm} vs your usual ${signal.usualBpm}"
    }

    private fun hours(minutes: Int): String = String.format(Locale.US, "%.1f", minutes / 60.0)
}
