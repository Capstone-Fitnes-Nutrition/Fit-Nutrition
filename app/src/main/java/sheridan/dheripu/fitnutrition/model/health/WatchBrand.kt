package sheridan.dheripu.fitnutrition.model.health

/**
 * Watches the connect walkthrough covers. None of them talk to FitNutrition directly: each
 * syncs to its own app, that app shares with Health Connect, and FitNutrition reads Health
 * Connect. [menuPath] is where the Health Connect switch sits in that app, as the makers'
 * help pages describe it.
 */
enum class WatchBrand(
    val displayName: String,
    val companionApp: String,
    /** Play package of the companion app, or null when there isn't one app to point at. */
    val packageName: String?,
    val menuPath: List<String>
) {
    FITBIT(
        "Fitbit or Pixel Watch", "Fitbit", "com.fitbit.FitbitMobile",
        listOf("You", "Health Connect", "Allow all")
    ),
    GALAXY_WATCH(
        "Galaxy Watch", "Samsung Health", "com.sec.android.app.shealth",
        listOf("Settings", "Health Connect", "App permissions")
    ),
    OURA(
        "Oura Ring", "Oura", "com.ouraring.oura",
        listOf("Settings", "Data sharing", "Health Connect")
    ),
    OTHER(
        "Another watch", "your watch's app", null,
        listOf("Settings", "Connected apps", "Health Connect")
    );

    /** One line per tap, for the walkthrough's caption. */
    val pathText: String get() = menuPath.joinToString(" → ")
}
