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
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.TrackedMetric
import kotlin.coroutines.resume

/**
 * Asks the Demo Watch Sync app to write a week into Health Connect, the same broadcast the
 * localhost:8777 panel sends over adb. FitNutrition then reads it back through Health Connect
 * like any watch's data. Debug builds only: release builds have no dev panel to call this.
 */
class DemoWatchBridge(private val context: Context) {

    /**
     * Writes [week] (newest first) under [watch]'s device name, only the [metrics] that device
     * sends. [append] keeps what is already there, for a second device on top of the first.
     */
    suspend fun writeWeek(
        week: List<HealthMetrics>,
        watch: SimulatedWatch,
        metrics: Set<TrackedMetric>,
        append: Boolean
    ): Result<String> {
        val oldestFirst = week.reversed()
        fun sent(metric: TrackedMetric, value: (HealthMetrics) -> Int) =
            oldestFirst.map { if (metric in metrics) value(it) else 0 }.toIntArray()
        val intent = baseIntent()
            .putExtra("scenarioWeek", true)
            .putExtra("append", append)
            // steps go with the daytime records: distance, exercise and calories
            .putExtra("dayRecords", TrackedMetric.STEPS in metrics)
            .putExtra("steps", sent(TrackedMetric.STEPS) { it.steps })
            .putExtra("sleepMinutes", sent(TrackedMetric.SLEEP) { it.sleepMinutes })
            .putExtra("heartRate", sent(TrackedMetric.RESTING_HEART_RATE) { it.heartRate })
            .putExtra("activeMinutes", sent(TrackedMetric.STEPS) { it.activeMinutes })
            .putExtra("manufacturer", watch.manufacturer)
            .putExtra("model", watch.model)
            .putExtra("deviceType", if (watch.kind == SourceDeviceKind.RING) "ring" else "watch")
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
