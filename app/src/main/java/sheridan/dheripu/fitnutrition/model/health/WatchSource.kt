package sheridan.dheripu.fitnutrition.model.health

/** What kind of device wrote a Health Connect record, as far as the writer told us. */
enum class SourceDeviceKind { WATCH, BAND, RING, PHONE, OTHER, UNKNOWN }

/**
 * One app (and, when it says so, one device) that wrote today's health records. On the
 * Health tab this is the answer to "which watch is this coming from".
 */
data class WatchSource(
    val packageName: String,
    val appName: String,
    val deviceName: String? = null,
    val deviceKind: SourceDeviceKind = SourceDeviceKind.UNKNOWN
) {
    /** One line for the screen, such as "Fitbit, Google Pixel Watch 2". */
    val label: String get() = listOfNotNull(appName, deviceName).joinToString(", ")
}

/** Names and merging for [WatchSource], kept free of Android so it can be unit tested. */
object WatchSources {

    /** Package of the in-app sample data, which never reaches Health Connect. */
    const val SAMPLE_PACKAGE = "sample"

    /** Watches whose companion app writes to Health Connect, shown as examples on screen. */
    val SUPPORTED_WATCHES = listOf("Fitbit", "Pixel Watch", "Galaxy Watch", "Garmin", "Oura")

    private val KNOWN_APPS = mapOf(
        "com.fitbit.FitbitMobile" to "Fitbit",
        "com.google.android.apps.fitness" to "Google Fit",
        "com.google.android.apps.wear.companion" to "Pixel Watch",
        "com.google.android.wearable.app" to "Wear OS",
        "com.sec.android.app.shealth" to "Samsung Health",
        "com.garmin.android.apps.connectmobile" to "Garmin Connect",
        "com.ouraring.oura" to "Oura",
        "com.withings.wiscale2" to "Withings",
        "com.google.android.apps.healthdata" to "Health Connect",
        "com.google.android.healthconnect.controller" to "Health Connect",
        "sheridan.dheripu.fitnutrition.demowearable" to "Demo Watch Sync",
        SAMPLE_PACKAGE to "Demo mode"
    )

    /** A readable name for the app that wrote a record; falls back to the package. */
    fun appName(packageName: String): String =
        KNOWN_APPS[packageName] ?: packageName.substringAfterLast('.')
            .replaceFirstChar { it.uppercase() }
            .ifBlank { packageName }

    /** "Google Pixel Watch 2" from the record's device fields, or null when it gave none. */
    fun deviceName(manufacturer: String?, model: String?): String? {
        val maker = manufacturer?.trim().orEmpty()
        val name = model?.trim().orEmpty()
        return when {
            maker.isEmpty() && name.isEmpty() -> null
            maker.isEmpty() -> name
            name.isEmpty() -> maker
            name.startsWith(maker, ignoreCase = true) -> name
            else -> "$maker $name"
        }
    }

    /** One entry per app and device, watches first, so the screen leads with the watch. */
    fun merge(sources: List<WatchSource>): List<WatchSource> =
        sources.distinctBy { it.packageName to it.deviceName }
            .sortedWith(compareBy({ rank(it.deviceKind) }, { it.appName }))

    /** Sort order for devices on screen: watches first, the phone last. */
    fun rank(kind: SourceDeviceKind): Int = when (kind) {
        SourceDeviceKind.WATCH -> 0
        SourceDeviceKind.BAND -> 1
        SourceDeviceKind.RING -> 2
        SourceDeviceKind.OTHER -> 3
        SourceDeviceKind.UNKNOWN -> 4
        SourceDeviceKind.PHONE -> 5
    }
}
