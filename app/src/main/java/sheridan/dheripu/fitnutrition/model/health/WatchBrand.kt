package sheridan.dheripu.fitnutrition.model.health

/**
 * Watches the connect walkthrough covers. None of them talk to FitNutrition directly: each
 * syncs to its own app, that app shares with Health Connect, and FitNutrition reads Health
 * Connect. [menuPath] is where the Health Connect switch sits in that app, as the makers'
 * help pages or the app itself show it.
 */
enum class WatchBrand(
    val displayName: String,
    val companionApp: String,
    /** Play package of the companion app, or null when there isn't one app to point at. */
    val packageName: String?,
    val menuPath: List<String>
) {
    // the Fitbit app is called Google Health now; this is its path as of December 2026
    FITBIT(
        "Fitbit / Google", "Google Health", "com.fitbit.FitbitMobile", GOOGLE_HEALTH_PATH
    ),
    // a Pixel Watch keeps its health data in the same app, so the steps are the same
    PIXEL_WATCH(
        "Pixel Watch", "Google Health", "com.fitbit.FitbitMobile", GOOGLE_HEALTH_PATH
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

private val GOOGLE_HEALTH_PATH = listOf(
    "Devices and apps", "Partner apps", "Sync your favorite health apps", "Set up"
)
