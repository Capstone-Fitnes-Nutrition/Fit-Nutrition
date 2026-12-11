package sheridan.dheripu.fitnutrition.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.MockHealthData
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.model.health.WatchSources
import sheridan.dheripu.fitnutrition.repository.MockHealthOverrideStore
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * Fake health source for the emulator and the demo, since nothing writes real data to
 * Health Connect there. Uses a demo panel override for a day if there is one, otherwise
 * the generated days from [MockHealthData].
 */
class MockHealthDataSource(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val overrides: MockHealthOverrideStore? = null
) : HealthDataSource {

    override val isConfigured: Boolean = true

    override val requiredPermissions: Set<String> = emptySet()

    override suspend fun isConnected(): Boolean = true

    override suspend fun fetchDay(date: String): Result<HealthMetrics> {
        val parsed = try {
            LocalDate.parse(date)
        } catch (_: DateTimeParseException) {
            return Result.failure(IllegalArgumentException("Not an ISO date: $date"))
        }
        val override = readOverride(date)
        return Result.success(override ?: MockHealthData.day(parsed))
    }

    override suspend fun fetchRecentDays(days: Int): List<HealthMetrics> {
        val today = LocalDate.now(zone)
        return (0 until days).map { offset ->
            val date = today.minusDays(offset.toLong())
            readOverride(date.toString()) ?: MockHealthData.day(date)
        }
    }

    // reads a file, so do it on IO
    private suspend fun readOverride(date: String) = overrides?.let { store ->
        withContext(Dispatchers.IO) { store.overrideFor(date) }
    }

    // Says plainly that it is generated, so the demo never passes it off as a real watch.
    override suspend fun sourcesFor(date: String): List<WatchSource> = listOf(
        WatchSource(
            packageName = WatchSources.SAMPLE_PACKAGE,
            appName = WatchSources.appName(WatchSources.SAMPLE_PACKAGE),
            deviceName = "Simulated Pixel Watch",
            deviceKind = SourceDeviceKind.WATCH
        )
    )

    override fun disconnect() = Unit
}
