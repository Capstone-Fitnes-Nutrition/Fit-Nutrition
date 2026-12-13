package sheridan.dheripu.fitnutrition.model.health

/**
 * The line under the watch card that says where the numbers come from. It never passes
 * sample data or the Demo Watch Sync app off as a real watch.
 */
object DataSourceLine {

    const val SIMULATED = "Simulated data (dev)"
    private const val REAL = "Data provided by Health Connect"

    /** Packages whose records are made up for demos, not recorded by a watch. */
    private val SIMULATED_PACKAGES = setOf(WatchSources.SAMPLE_PACKAGE, DEMO_WATCH_PACKAGE)

    /** True when anything on screen came from sample data or the demo watch app. */
    fun isSimulated(sampleData: Boolean, sources: List<WatchSource>): Boolean =
        sampleData || sources.any { it.packageName in SIMULATED_PACKAGES }

    fun text(sampleData: Boolean, sources: List<WatchSource>): String {
        val lead = sources.firstOrNull()
        val prefix = if (isSimulated(sampleData, sources)) SIMULATED else REAL
        return when {
            lead == null && prefix == SIMULATED -> prefix
            lead == null -> "$prefix · no watch data yet today"
            prefix == SIMULATED -> "$prefix · ${describe(lead)}"
            else -> "$prefix · from ${describe(lead)}"
        }
    }

    private fun describe(source: WatchSource): String =
        source.deviceName?.let { "$it via ${source.appName}" } ?: source.appName
}

const val DEMO_WATCH_PACKAGE = "sheridan.dheripu.fitnutrition.demowearable"
