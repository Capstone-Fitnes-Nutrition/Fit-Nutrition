package sheridan.dheripu.fitnutrition.data

import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.WatchSource

/**
 * Where the Health tab gets its daily numbers from. Health Connect and the mock both
 * implement this so we can swap them. Dates are `yyyy-MM-dd` strings.
 */
interface HealthDataSource {

    /** False if this source can't run on this device at all. */
    val isConfigured: Boolean

    /** Permissions the user has to grant first. Empty for the mock. */
    val requiredPermissions: Set<String>

    suspend fun isConnected(): Boolean

    suspend fun fetchDay(date: String): Result<HealthMetrics>

    /** Last [days] days, newest first. Days with no data are skipped, not zero. */
    suspend fun fetchRecentDays(days: Int): List<HealthMetrics>

    /** Apps and devices that wrote steps, heart rate or sleep on [date]. */
    suspend fun sourcesFor(date: String): List<WatchSource>

    /** Clears any local cache. Permissions get revoked in system settings. */
    fun disconnect()
}
