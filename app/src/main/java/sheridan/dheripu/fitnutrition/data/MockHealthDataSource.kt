package sheridan.dheripu.fitnutrition.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.DevPanelState
import sheridan.dheripu.fitnutrition.model.health.MockHealthData
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.repository.MockHealthOverrideStore
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * Fake health source for the emulator and the demo, since nothing writes real data to
 * Health Connect there. Uses a demo panel override for a day if there is one, otherwise
 * the generated day as the dev panel's scenario shapes it.
 */
class MockHealthDataSource(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val overrides: MockHealthOverrideStore? = null,
    private val devPanel: () -> DevPanelState = { DevPanelState() }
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
        return Result.success(readOverride(date) ?: generated(parsed))
    }

    override suspend fun fetchRecentDays(days: Int): List<HealthMetrics> {
        val today = LocalDate.now(zone)
        return (0 until days).map { offset ->
            val date = today.minusDays(offset.toLong())
            readOverride(date.toString()) ?: generated(date)
        }
    }

    private fun generated(date: LocalDate): HealthMetrics {
        val daysAgo = ChronoUnit.DAYS.between(date, LocalDate.now(zone)).toInt()
        return devPanel().scenario.apply(MockHealthData.day(date), daysAgo)
    }

    // reads a file, so do it on IO
    private suspend fun readOverride(date: String) = overrides?.let { store ->
        withContext(Dispatchers.IO) { store.overrideFor(date) }
    }

    // An empty day has no source, as with a real watch that sent nothing. Otherwise the
    // source is labelled as sample data, so the screen never passes it off as a real watch.
    override suspend fun sourcesFor(date: String): List<WatchSource> {
        val day = fetchDay(date).getOrNull() ?: return emptyList()
        val empty = day.steps == 0 && day.heartRate == 0 && day.sleepMinutes == 0
        return if (empty) emptyList() else listOf(devPanel().watch.sampleSource())
    }

    override fun disconnect() = Unit
}
