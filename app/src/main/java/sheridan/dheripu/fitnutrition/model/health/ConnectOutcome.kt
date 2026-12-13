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
