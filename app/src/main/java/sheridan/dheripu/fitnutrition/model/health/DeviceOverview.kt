package sheridan.dheripu.fitnutrition.model.health

/** The numbers the Health tab shows a source for. */
enum class TrackedMetric(val label: String) {
    STEPS("Steps"),
    RESTING_HEART_RATE("Resting heart rate"),
    SLEEP("Sleep")
}

/** One record's worth of "this device sent this metric at this time". */
data class DeviceReading(
    val source: WatchSource,
    val metric: TrackedMetric,
    val atMillis: Long
)

/** A device that sent data in the last days, and what it sent. */
data class TrackedDevice(
    val source: WatchSource,
    val metrics: Set<TrackedMetric>,
    val lastDataMillis: Long,
    val simulated: Boolean
) {
    /** True when the device sent nothing since midnight. */
    fun quietToday(todayStartMillis: Long): Boolean = lastDataMillis < todayStartMillis
}

/**
 * Where one of today's numbers comes from. [devices] all recorded it today; [counted] are the
 * ones Health Connect used for the total. When two apps record the same thing, Health Connect
 * keeps the one higher in its data priority list, so [counted] can be shorter than [devices].
 */
data class MetricSource(
    val metric: TrackedMetric,
    val devices: List<WatchSource>,
    val counted: List<WatchSource>
) {
    val hasOverlap: Boolean get() = devices.size > 1
}

/**
 * Every device Health Connect has data from, and which of them each of today's numbers comes
 * from. Built from plain readings so it can be unit tested without Health Connect.
 */
data class DeviceOverview(
    val devices: List<TrackedDevice>,
    val today: List<MetricSource>,
    val todayStartMillis: Long
) {
    val hasMultipleDevices: Boolean get() = devices.size > 1

    companion object {
        val EMPTY = DeviceOverview(emptyList(), emptyList(), 0L)

        /**
         * [countedApps] maps a metric to the packages Health Connect counted in today's total;
         * a metric left out of it counts every device that recorded it.
         */
        fun build(
            readings: List<DeviceReading>,
            todayStartMillis: Long,
            countedApps: Map<TrackedMetric, Set<String>> = emptyMap()
        ): DeviceOverview {
            val devices = readings.groupBy { it.source.key() }.values.map { group ->
                TrackedDevice(
                    source = group.first().source,
                    metrics = group.map { it.metric }.toSortedSet(),
                    lastDataMillis = group.maxOf { it.atMillis },
                    simulated = group.first().source.packageName in SIMULATED_PACKAGES
                )
            }.sortedWith(compareBy({ WatchSources.rank(it.source.deviceKind) }, { it.source.label }))
            val todays = readings.filter { it.atMillis >= todayStartMillis }
            val today = TrackedMetric.entries.mapNotNull { metric ->
                val recorded = devices.map { it.source }.filter { source ->
                    todays.any { it.metric == metric && it.source.key() == source.key() }
                }
                if (recorded.isEmpty()) return@mapNotNull null
                val counting = countedApps[metric]
                val counted = if (counting == null) recorded
                else recorded.filter { it.packageName in counting }.ifEmpty { recorded }
                MetricSource(metric, recorded, counted)
            }
            return DeviceOverview(devices, today, todayStartMillis)
        }

        private fun WatchSource.key() = packageName to deviceName
    }
}
