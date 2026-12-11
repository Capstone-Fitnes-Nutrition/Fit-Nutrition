package sheridan.dheripu.fitnutrition.model.health

/** Why connecting a watch did not work. */
enum class ConnectFailure {
    /** Health Connect isn't installed or isn't supported on this phone. */
    NO_HEALTH_CONNECT,

    /** The user tapped "Don't allow" (or backed out) in Health Connect. */
    ACCESS_DENIED,

    /** Access was granted but reading Health Connect failed. */
    READ_FAILED,

    /** Health Connect works, but no app has written any watch data today. */
    NO_WATCH_DATA
}

/** How a connect attempt ended. */
sealed interface ConnectOutcome {
    data object Connected : ConnectOutcome
    data class Failed(val reason: ConnectFailure) : ConnectOutcome
}

/** The rules for turning what happened during a connect attempt into an outcome. */
object ConnectOutcomes {

    /** After Health Connect's permission screen closes. Null means go on and sync. */
    fun afterPermission(grantedCount: Int): ConnectOutcome? =
        if (grantedCount == 0) ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED) else null

    /** After the first read. A read error beats an empty day, since it explains it. */
    fun afterSync(
        readFailed: Boolean,
        sourceCount: Int,
        hasAccess: Boolean = true
    ): ConnectOutcome = when {
        // access switched off in Health Connect settings reads as empty, so check it first
        !hasAccess -> ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED)
        readFailed -> ConnectOutcome.Failed(ConnectFailure.READ_FAILED)
        sourceCount == 0 -> ConnectOutcome.Failed(ConnectFailure.NO_WATCH_DATA)
        else -> ConnectOutcome.Connected
    }
}

/**
 * Demo mode stands in for a real watch. Each scenario plays the same screens a real attempt
 * would, so a presentation can show both a working connection and the failures.
 */
enum class DemoScenario(val title: String, val detail: String, val outcome: ConnectOutcome) {
    CONNECTS(
        "Watch connects",
        "A simulated Pixel Watch syncs a week of data.",
        ConnectOutcome.Connected
    ),
    ACCESS_DENIED(
        "User denies access",
        "As if Don't allow was tapped in Health Connect.",
        ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED)
    ),
    NO_WATCH(
        "No watch found",
        "Health Connect works but no watch has sent data.",
        ConnectOutcome.Failed(ConnectFailure.NO_WATCH_DATA)
    ),
    NOT_RESPONDING(
        "Watch stops responding",
        "Reading the watch's data fails partway through.",
        ConnectOutcome.Failed(ConnectFailure.READ_FAILED)
    ),
    NO_HEALTH_CONNECT(
        "Health Connect missing",
        "As on a phone without Health Connect installed.",
        ConnectOutcome.Failed(ConnectFailure.NO_HEALTH_CONNECT)
    )
}
