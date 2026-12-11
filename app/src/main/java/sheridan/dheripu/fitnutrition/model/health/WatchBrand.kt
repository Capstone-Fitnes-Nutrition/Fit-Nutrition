package sheridan.dheripu.fitnutrition.model.health

/**
 * Watches the connect walkthrough offers. None of them talk to FitNutrition directly: each
 * one's companion app shares with Health Connect, and FitNutrition reads Health Connect.
 */
enum class WatchBrand(val displayName: String, val companionApp: String) {
    FITBIT("Fitbit", "Google Health (Fitbit)"),
    PIXEL_WATCH("Pixel Watch", "Google Health (Fitbit)"),
    GALAXY_WATCH("Galaxy Watch", "Samsung Health"),
    GARMIN("Garmin", "Garmin Connect"),
    OURA("Oura Ring", "Oura"),
    OTHER("Another watch", "your watch's app"),

    /** Generated data inside FitNutrition, for demos with no watch at all. */
    SAMPLE("Sample watch", "FitNutrition");

    /** True when the walkthrough should skip Health Connect entirely. */
    val isSample: Boolean get() = this == SAMPLE

    /** What the user does in the companion app so its data lands in Health Connect. */
    val shareSteps: List<String>
        get() = if (isSample) {
            listOf("Nothing to set up. FitNutrition generates a week of watch data for you.")
        } else {
            listOf(
                "Open $companionApp on this phone and let it finish syncing your watch.",
                "In its settings, find Health Connect.",
                "Turn on sharing for steps, heart rate and sleep."
            )
        }

    companion object {
        /** Saved name back to a brand, null when nothing or something unknown was saved. */
        fun fromName(name: String?): WatchBrand? = entries.firstOrNull { it.name == name }
    }
}
