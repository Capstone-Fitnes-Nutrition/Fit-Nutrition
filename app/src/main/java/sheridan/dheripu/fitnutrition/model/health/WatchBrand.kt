package sheridan.dheripu.fitnutrition.model.health

/**
 * Watches the connect walkthrough covers. None of them talk to FitNutrition directly: each
 * syncs to its own app, that app shares with Health Connect, and FitNutrition reads Health
 * Connect. [menuPath] is where the Health Connect switch sits in that app, as the makers'
 * help pages describe it; its last entry is the switch itself.
 */
enum class WatchBrand(
    val displayName: String,
    val companionApp: String,
    /** Play package of the companion app, or null when there isn't one app to point at. */
    val packageName: String?,
    val menuPath: List<String>
) {
    FITBIT(
        "Fitbit / Google", "Fitbit", "com.fitbit.FitbitMobile",
        listOf("You", "Settings", "Health Connect")
    ),
    // a Pixel Watch keeps its health data in the Fitbit app, so the steps are the same
    PIXEL_WATCH(
        "Pixel Watch", "Fitbit", "com.fitbit.FitbitMobile",
        listOf("You", "Settings", "Health Connect")
    ),
    SAMSUNG(
        "Samsung Health", "Samsung Health", "com.sec.android.app.shealth",
        listOf("Settings", "Connected services", "Health Connect")
    ),
    GARMIN(
        "Garmin", "Garmin Connect", "com.garmin.android.apps.connectmobile",
        listOf("More", "Settings", "Health Connect")
    ),
    OTHER(
        "Other", "your watch's app", null,
        listOf("Settings", "Connected apps", "Health Connect")
    );

    /** One line per tap, for the walkthrough's caption. */
    val pathText: String get() = menuPath.joinToString(" → ")
}
