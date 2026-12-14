package sheridan.dheripu.fitnutrition.repository

import android.content.Context
import android.util.Log
import org.json.JSONObject
import sheridan.dheripu.fitnutrition.BuildConfig
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ActivityLevel
import java.io.File

/**
 * Reads the day overrides that the demo panel pushes with adb, one JSON file per day in
 * `files/mock_health/{yyyy-MM-dd}.json`. Only used in debug builds.
 */
class MockHealthOverrideStore(context: Context) {

    private val directory: File? =
        if (BuildConfig.DEBUG) context.getExternalFilesDir(DIRECTORY) else null

    fun overrideFor(date: String): HealthMetrics? {
        val file = directory?.resolve("$date.json")?.takeIf { it.isFile } ?: return null
        return try {
            file.readText().toMetrics(date)
        } catch (error: Exception) {
            Log.w(TAG, "Could not read the mock override for $date: ${error.message}")
            null
        }
    }

    /** Deletes every day the demo panel set, so sample data is generated again. */
    fun clearAll() {
        directory?.listFiles { file -> file.extension == "json" }?.forEach { it.delete() }
    }

    // date comes from the file name and activity level is worked out from the steps
    private fun String.toMetrics(date: String): HealthMetrics {
        val json = JSONObject(this)
        val steps = json.optInt("steps")
        val activeMinutes = json.optInt("activeMinutes")
        return HealthMetrics(
            date = date,
            steps = steps,
            distance = json.optDouble("distance", 0.0),
            calories = json.optInt("calories"),
            heartRate = json.optInt("heartRate"),
            activeMinutes = activeMinutes,
            sleepMinutes = json.optInt("sleepMinutes"),
            lastSyncTime = "Set from the demo panel",
            activityLevel = ActivityLevel.from(steps, activeMinutes),
            timestamp = System.currentTimeMillis()
        )
    }

    private companion object {
        const val TAG = "MockHealthOverride"
        const val DIRECTORY = "mock_health"
    }
}
