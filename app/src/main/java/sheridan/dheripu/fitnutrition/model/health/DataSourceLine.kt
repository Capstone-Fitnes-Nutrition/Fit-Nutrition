package sheridan.dheripu.fitnutrition.model.health

/**
 * The line under the watch card that says where the numbers come from. It never passes
 * sample data or the Demo Watch Sync app off as a real watch.
 */
object DataSourceLine {

    const val SIMULATED = "Simulated data (dev)"
    private const val REAL = "Data provided by Health Connect"

    /** True when anything on screen came from sample data or the demo watch app. */
    fun isSimulated(sampleData: Boolean, sources: List<WatchSource>): Boolean =
        sampleData || sources.any { it.packageName in SIMULATED_PACKAGES }

    fun text(sampleData: Boolean, sources: List<WatchSource>): String {
        val lead = sources.firstOrNull()
        val prefix = if (isSimulated(sampleData, sources)) SIMULATED else REAL
        return when {
            lead == null && prefix == SIMULATED -> prefix
            lead == null -> "$prefix · no watch data yet today"
            prefix == SIMULATED -> "$prefix · ${describe(lead, sources)}"
            else -> "$prefix · from ${describe(lead, sources)}"
        }
    }

    // the first source by name, and how many more there are; the devices list names them
    private fun describe(lead: WatchSource, sources: List<WatchSource>): String {
        val name = lead.deviceName?.let { "$it via ${lead.appName}" } ?: lead.appName
        val more = sources.distinctBy { it.packageName to it.deviceName }.size - 1
        return if (more > 0) "$name + $more more" else name
    }
}

const val DEMO_WATCH_PACKAGE = "sheridan.dheripu.fitnutrition.demowearable"

/** Packages whose records are made up for demos, not recorded by a watch. */
val SIMULATED_PACKAGES: Set<String> = setOf(WatchSources.SAMPLE_PACKAGE, DEMO_WATCH_PACKAGE)
