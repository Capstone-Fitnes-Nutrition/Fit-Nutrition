package sheridan.dheripu.fitnutrition.model.health

import sheridan.dheripu.fitnutrition.model.HealthMetrics
import java.time.LocalDate

/**
 * The watch that simulated records claim to come from. Only the labels differ between
 * watches: the device and app names written on each record, so the source line reads like a
 * real one while still saying it is simulated.
 */
enum class SimulatedWatch(
    val manufacturer: String,
    val model: String,
    val appName: String,
    val kind: SourceDeviceKind = SourceDeviceKind.WATCH
) {
    PIXEL_WATCH("Google", "Pixel Watch 2", "Fitbit"),
    GALAXY_WATCH("Samsung", "Galaxy Watch", "Samsung Health"),
    GARMIN("Garmin", "Garmin Venu 3", "Garmin Connect"),
    OURA("Oura", "Oura Ring", "Oura", SourceDeviceKind.RING);

    /** "Pixel Watch 2 via Fitbit", for the dev panel's chips. */
    val label: String get() = "$model via $appName"

    /** How the in-app sample data names its source. */
    fun sampleSource(): WatchSource = WatchSource(
        packageName = WatchSources.SAMPLE_PACKAGE,
        appName = appName,
        deviceName = model,
        deviceKind = kind
    )
}

/**
 * A week to put in front of the panel. Each one starts from the ordinary generated week and
 * changes only what it is about, so a single rule fires at a time.
 */
enum class HealthScenario(val title: String) {
    NORMAL_WEEK("Normal week"),
    HIGH_RESTING_HR("High resting HR (BR5)"),
    SHORT_NIGHTS("3 short nights (BR4)"),
    VERY_ACTIVE_DAY("Very active day"),
    EMPTY_DAY("Empty day"),
    BAD_NIGHT("Bad night (lighter workout)"),
    RESTING_HR_ABOVE_USUAL("Resting HR above usual (lighter workout)"),
    BAD_NIGHT_AND_HIGH_RESTING_HR("Bad night + high resting HR (rest day)");

    /** [day] as this scenario has it, [daysAgo] days before today. */
    fun apply(day: HealthMetrics, daysAgo: Int): HealthMetrics = when (this) {
        NORMAL_WEEK -> calm(day)
        HIGH_RESTING_HR -> calm(day).let { if (daysAgo == 0) it.copy(heartRate = 108) else it }
        SHORT_NIGHTS -> calm(day).let {
            if (daysAgo < SHORT_NIGHT_MINUTES.size) it.copy(sleepMinutes = SHORT_NIGHT_MINUTES[daysAgo])
            else it
        }
        VERY_ACTIVE_DAY -> calm(day).let {
            if (daysAgo == 0) {
                it.copy(
                    steps = 18_420,
                    distance = 14.37,
                    activeMinutes = 96,
                    calories = 2_490,
                    activityLevel = ActivityLevel.from(18_420, 96)
                )
            } else {
                it
            }
        }
        EMPTY_DAY -> if (daysAgo == 0) HealthMetrics(date = day.date) else calm(day)
        BAD_NIGHT -> steady(day, daysAgo).let {
            if (daysAgo == 0) it.copy(sleepMinutes = BAD_NIGHT_MINUTES) else it
        }
        RESTING_HR_ABOVE_USUAL -> steady(day, daysAgo).let {
            if (daysAgo == 0) it.copy(heartRate = RAISED_RESTING_HR) else it
        }
        BAD_NIGHT_AND_HIGH_RESTING_HR -> steady(day, daysAgo).let {
            if (daysAgo == 0) {
                it.copy(sleepMinutes = BAD_NIGHT_MINUTES, heartRate = RAISED_RESTING_HR)
            } else {
                it
            }
        }
    }

    /** Seven days ending [today], newest first, the same shape a Health Connect read gives. */
    fun week(today: LocalDate): List<HealthMetrics> = (0 until WEEK_DAYS).map { daysAgo ->
        apply(MockHealthData.day(today.minusDays(daysAgo.toLong())), daysAgo)
    }

    private companion object {
        const val WEEK_DAYS = 7
        const val GOOD_NIGHT_MINUTES = 430
        val SHORT_NIGHT_MINUTES = listOf(305, 290, 320)

        // Demo values for the readiness rule. The week around them is steady (7.5 h nights,
        // resting HR 58 to 62, usual 60) so only the one change shows. 5.6 h is under the 7 h
        // line; 76 bpm is far over the user's usual but under 100, so the personal baseline
        // flags it while the fixed BR5 alert does not.
        const val BAD_NIGHT_MINUTES = 336
        const val RAISED_RESTING_HR = 76
        const val STEADY_SLEEP_MINUTES = 450
        val STEADY_RESTING_HR = listOf(60, 58, 62)

        fun steady(day: HealthMetrics, daysAgo: Int): HealthMetrics = day.copy(
            sleepMinutes = STEADY_SLEEP_MINUTES,
            heartRate = STEADY_RESTING_HR[daysAgo % STEADY_RESTING_HR.size]
        )

        // the generated week has an odd poor night; scenarios start from a week with none
        fun calm(day: HealthMetrics): HealthMetrics =
            if (day.sleepMinutes in 1 until GOOD_NIGHT_MINUTES - 60) {
                day.copy(sleepMinutes = GOOD_NIGHT_MINUTES, heartRate = minOf(day.heartRate, 68))
            } else {
                day
            }
    }
}

/** What the next "Connect your watch" run does, for showing each screen on purpose. */
enum class ForcedOutcome(val title: String, val failure: ConnectFailure?) {
    AS_IT_HAPPENS("As it happens", null),
    SUCCESS("Success", null),
    DENIED("Denied", ConnectFailure.ACCESS_DENIED),
    NO_WATCH("No watch found", ConnectFailure.NO_WATCH_DATA),
    NOT_RESPONDING("Not responding", ConnectFailure.READ_FAILED),
    NO_HEALTH_CONNECT("Health Connect missing", ConnectFailure.NO_HEALTH_CONNECT);

    /** The outcome to show once the real one, [natural], is known. */
    fun resolve(natural: ConnectOutcome): ConnectOutcome = when {
        this == AS_IT_HAPPENS -> natural
        failure != null -> ConnectOutcome.Failed(failure)
        else -> ConnectOutcome.Connected
    }

    /** Failures that end the run before any data is read. */
    val stopsBeforeReading: Boolean
        get() = this == DENIED || this == NO_HEALTH_CONNECT

    /** Failures that come from the read itself, so the read never touches data. */
    val failsTheRead: Boolean
        get() = this == NO_WATCH || this == NOT_RESPONDING
}

/** Everything the debug dev panel controls apart from the data source switch. */
data class DevPanelState(
    val watch: SimulatedWatch = SimulatedWatch.PIXEL_WATCH,
    val scenario: HealthScenario = HealthScenario.NORMAL_WEEK,
    val outcome: ForcedOutcome = ForcedOutcome.AS_IT_HAPPENS,
    /** A second device worn at night, such as a ring; null for one device only. */
    val secondDevice: SimulatedWatch? = null
) {
    /** What the main watch sends. With a second device on, that one takes the night. */
    val watchMetrics: Set<TrackedMetric>
        get() = if (secondDevice == null) TrackedMetric.entries.toSet() else setOf(TrackedMetric.STEPS)

    /** What the second device sends: sleep and the resting heart rate taken overnight. */
    val secondDeviceMetrics: Set<TrackedMetric>
        get() = if (secondDevice == null) emptySet() else NIGHT_METRICS

    /** Which simulated device sends [metric]. */
    fun deviceFor(metric: TrackedMetric): SimulatedWatch =
        secondDevice?.takeIf { metric in NIGHT_METRICS } ?: watch

    /** The outcome for the run that is starting, and the panel after it is used up. */
    fun takeOutcome(): Pair<ForcedOutcome, DevPanelState> =
        outcome to copy(outcome = ForcedOutcome.AS_IT_HAPPENS)

    /** After "Clear demo data": the ordinary week, and no forced outcome. The watch stays. */
    fun cleared(): DevPanelState =
        copy(scenario = HealthScenario.NORMAL_WEEK, outcome = ForcedOutcome.AS_IT_HAPPENS)
}

private val NIGHT_METRICS = setOf(TrackedMetric.SLEEP, TrackedMetric.RESTING_HEART_RATE)
