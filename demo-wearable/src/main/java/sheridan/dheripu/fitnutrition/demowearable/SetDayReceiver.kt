package sheridan.dheripu.fitnutrition.demowearable

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.metadata.Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Lets the demo panel edit what the simulated watch has "recorded", over adb. Each broadcast
 * replaces one day of this app's records in Health Connect, so FitNutrition then reads the new
 * numbers through Health Connect exactly as it would a real watch's.
 *
 *     adb shell am broadcast -n sheridan.dheripu.fitnutrition.demowearable/.SetDayReceiver \
 *       -a sheridan.dheripu.fitnutrition.demowearable.SET_DAY \
 *       --es date 2026-12-11 --ei steps 9000 --ei heartRate 62 --ei sleepMinutes 420
 *
 * `--ez clear true` removes the day instead, and `--ez week true` writes the sample week.
 * FitNutrition's dev panel sends `scenarioWeek` with one int array per field (oldest first,
 * ending today) plus `manufacturer` and `model`, and `clearWeek` to remove the last week.
 */
class SetDayReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        scope.launch {
            val (code, message) = try {
                handle(context, intent)
            } catch (error: Exception) {
                Log.w(TAG, "Write failed", error)
                FAILED to (error.message ?: error.javaClass.simpleName)
            }
            pending.resultCode = code
            pending.resultData = message
            pending.finish()
        }
    }

    private suspend fun handle(context: Context, intent: Intent): Pair<Int, String> {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return FAILED to "Health Connect is not available on this device."
        }
        val client = HealthConnectClient.getOrCreate(context)
        val granted = client.permissionController.getGrantedPermissions()
        if (!granted.containsAll(HealthConnectWriter.PERMISSIONS)) {
            return FAILED to "Open Demo Watch Sync and tap Pair watch and sync once first."
        }
        val writer = HealthConnectWriter(client, device = deviceFrom(intent))
        if (intent.getBooleanExtra("clearWeek", false)) {
            writer.clear(LocalDate.now())
            return OK to "Cleared the demo week."
        }
        if (intent.getBooleanExtra("scenarioWeek", false)) {
            val days = weekFrom(intent) ?: return FAILED to "The week's arrays don't match."
            writer.writeWeek(
                days,
                append = intent.getBooleanExtra("append", false),
                dayRecords = intent.getBooleanExtra("dayRecords", true)
            )
            return OK to "Wrote the week."
        }
        if (intent.getBooleanExtra("week", false)) {
            writer.sync(LocalDate.now())
            return OK to "Wrote the sample week."
        }
        val date = try {
            LocalDate.parse(intent.getStringExtra("date").orEmpty())
        } catch (_: DateTimeParseException) {
            return FAILED to "Not an ISO date."
        }
        if (intent.getBooleanExtra("clear", false)) {
            writer.clearDay(date)
            return OK to "Cleared $date."
        }
        writer.writeDay(
            DemoDay(
                date = date,
                steps = intent.getIntExtra("steps", 0),
                sleepMinutes = intent.getIntExtra("sleepMinutes", 0),
                restingHeartRate = intent.getIntExtra("heartRate", 0),
                exerciseMinutes = intent.getIntExtra("activeMinutes", 0)
            )
        )
        return OK to "Wrote $date."
    }

    private fun deviceFrom(intent: Intent): Device = Device(
        type = if (intent.getStringExtra("deviceType") == "ring") Device.TYPE_RING
        else Device.TYPE_WATCH,
        manufacturer = intent.getStringExtra("manufacturer"),
        model = intent.getStringExtra("model") ?: HealthConnectWriter.DEVICE_NAME
    )

    private fun weekFrom(intent: Intent): List<DemoDay>? {
        val steps = intent.getIntArrayExtra("steps") ?: return null
        val sleep = intent.getIntArrayExtra("sleepMinutes") ?: return null
        val heart = intent.getIntArrayExtra("heartRate") ?: return null
        val active = intent.getIntArrayExtra("activeMinutes") ?: return null
        if (setOf(steps.size, sleep.size, heart.size, active.size).size != 1) return null
        val today = LocalDate.now()
        return steps.indices.map { index ->
            DemoDay(
                date = today.minusDays((steps.size - 1 - index).toLong()),
                steps = steps[index],
                sleepMinutes = sleep[index],
                restingHeartRate = heart[index],
                exerciseMinutes = active[index]
            )
        }
    }

    private companion object {
        const val TAG = "SetDayReceiver"
        const val ACTION = "sheridan.dheripu.fitnutrition.demowearable.SET_DAY"
        const val OK = 1
        const val FAILED = 2
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
