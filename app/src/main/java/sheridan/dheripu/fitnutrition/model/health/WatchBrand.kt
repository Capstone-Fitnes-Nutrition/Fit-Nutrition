package sheridan.dheripu.fitnutrition.model.health

/**
 * Watches the "not seeing your watch?" help covers. None of them talk to FitNutrition
 * directly: each one's companion app shares with Health Connect, and FitNutrition reads Health Connect.
 */
enum class WatchBrand(val displayName: String, val companionApp: String) {
    FITBIT("Fitbit", "Google Health (Fitbit)"),
    PIXEL_WATCH("Pixel Watch", "Google Health (Fitbit)"),
    GALAXY_WATCH("Galaxy Watch", "Samsung Health"),
    GARMIN("Garmin", "Garmin Connect"),
    OURA("Oura Ring", "Oura"),
    OTHER("Another watch", "your watch's app");

    /** What the user does in the companion app so its data lands in Health Connect. */
    val shareSteps: List<String>
        get() = listOf(
            "Open $companionApp on this phone and let it finish syncing your watch.",
            "In its settings, find Health Connect.",
            "Turn on sharing for steps, heart rate and sleep."
        )
}
