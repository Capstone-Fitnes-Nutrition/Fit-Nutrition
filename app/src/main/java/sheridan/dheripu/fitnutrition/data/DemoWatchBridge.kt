package sheridan.dheripu.fitnutrition.data

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.DEMO_WATCH_PACKAGE
import sheridan.dheripu.fitnutrition.model.health.SimulatedWatch
import kotlin.coroutines.resume

/**
 * Asks the Demo Watch Sync app to write a week into Health Connect, the same broadcast the
 * localhost:8777 panel sends over adb. FitNutrition then reads it back through Health Connect
 * like any watch's data. Debug builds only: release builds have no dev panel to call this.
 */
class DemoWatchBridge(private val context: Context) {

    /** Writes [week] (newest first) under [watch]'s device name. */
    suspend fun writeWeek(week: List<HealthMetrics>, watch: SimulatedWatch): Result<String> {
        val oldestFirst = week.reversed()
        val intent = baseIntent()
            .putExtra("scenarioWeek", true)
            .putExtra("steps", oldestFirst.map { it.steps }.toIntArray())
            .putExtra("sleepMinutes", oldestFirst.map { it.sleepMinutes }.toIntArray())
            .putExtra("heartRate", oldestFirst.map { it.heartRate }.toIntArray())
            .putExtra("activeMinutes", oldestFirst.map { it.activeMinutes }.toIntArray())
            .putExtra("manufacturer", watch.manufacturer)
            .putExtra("model", watch.model)
        return send(intent)
    }

    /** Removes the demo watch's last week from Health Connect. */
    suspend fun clearWeek(): Result<String> = send(baseIntent().putExtra("clearWeek", true))

    private fun baseIntent() = Intent(ACTION)
        .setClassName(DEMO_WATCH_PACKAGE, "$DEMO_WATCH_PACKAGE.SetDayReceiver")
        .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)

    private suspend fun send(intent: Intent): Result<String> {
        if (context.packageManager.getLaunchIntentForPackage(DEMO_WATCH_PACKAGE) == null) {
            return Result.failure(IllegalStateException("Install Demo Watch Sync first."))
        }
        val answer = withTimeoutOrNull(TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<Pair<Int, String?>> { done ->
                val reply = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (done.isActive) done.resume(resultCode to resultData)
                    }
                }
                // the receiver's own code stays if it never answers, so it reads as no reply
                context.sendOrderedBroadcast(
                    intent, null, reply, null, Activity.RESULT_CANCELED, null, null
                )
            }
        } ?: return Result.failure(IllegalStateException("Demo Watch Sync did not answer."))
        val (code, message) = answer
        return if (code == OK) {
            Result.success(message.orEmpty())
        } else {
            Result.failure(IllegalStateException(message ?: "Demo Watch Sync did not answer."))
        }
    }

    private companion object {
        const val ACTION = "$DEMO_WATCH_PACKAGE.SET_DAY"
        const val OK = 1
        const val TIMEOUT_MILLIS = 10_000L
    }
}
