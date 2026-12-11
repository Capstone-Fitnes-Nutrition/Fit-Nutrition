package sheridan.dheripu.fitnutrition.demowearable

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Stands in for a watch's companion app (for a Fitbit, the Google Health app): "pairs" with a
 * demo watch and syncs a sample week into Health Connect. The pairing is a short staged
 * animation, said plainly on screen; the Health Connect write is real.
 */
class SyncActivity : ComponentActivity() {

    private lateinit var status: TextView
    private lateinit var pairButton: Button
    private lateinit var clearButton: Button
    private lateinit var backButton: Button
    private lateinit var permissionLauncher: ActivityResultLauncher<Set<String>>

    private val client: HealthConnectClient? by lazy {
        if (HealthConnectClient.getSdkStatus(this) != HealthConnectClient.SDK_AVAILABLE) null
        else HealthConnectClient.getOrCreate(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionLauncher = registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            if (granted.containsAll(HealthConnectWriter.PERMISSIONS)) startSync()
            else show("Health Connect access was not granted, so nothing was synced.")
        }
        setContentView(layout())
        if (client == null) {
            show("Health Connect is not available on this device.")
            pairButton.isEnabled = false
            clearButton.isEnabled = false
        }
    }

    private fun onPairClicked() {
        val client = client ?: return
        lifecycleScope.launch {
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.containsAll(HealthConnectWriter.PERMISSIONS)) startSync()
            else permissionLauncher.launch(HealthConnectWriter.PERMISSIONS)
        }
    }

    private fun startSync() {
        val client = client ?: return
        setBusy(true)
        lifecycleScope.launch {
            try {
                show("Looking for your watch…")
                delay(STAGE_MILLIS)
                show("Paired with ${HealthConnectWriter.DEVICE_NAME}.\nSyncing 7 days to Health Connect…")
                delay(STAGE_MILLIS)
                val week = HealthConnectWriter(client).sync(LocalDate.now())
                show(summary(week))
                backButton.visibility = View.VISIBLE
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                show("Sync failed: ${error.message}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun onClearClicked() {
        val client = client ?: return
        setBusy(true)
        lifecycleScope.launch {
            try {
                HealthConnectWriter(client).clear(LocalDate.now())
                show("Removed the demo week from Health Connect.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                show("Could not remove demo data: ${error.message}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun summary(week: List<DemoDay>): String {
        val today = week.last()
        return "Synced ${week.size} days to Health Connect.\n\n" +
            "Today: ${"%,d".format(today.steps)} steps, " +
            "resting heart rate ${today.restingHeartRate} bpm, " +
            "slept ${today.sleepMinutes / 60} h ${today.sleepMinutes % 60} min.\n\n" +
            "Head back to FitNutrition to see it."
    }

    /** Hands the user back, where FitNutrition's connect walkthrough checks again. */
    private fun returnToFitNutrition() {
        packageManager.getLaunchIntentForPackage(FITNUTRITION)?.let(::startActivity)
        finish()
    }

    private fun show(message: String) {
        status.text = message
    }

    private fun setBusy(busy: Boolean) {
        pairButton.isEnabled = !busy
        clearButton.isEnabled = !busy
    }

    private fun layout(): View {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        status = TextView(this).apply {
            text = "Not paired."
            textSize = 16f
            setTextColor(ON_SURFACE)
            setPadding(0, dp(24), 0, dp(24))
        }
        pairButton = filledButton("Pair watch and sync", dp(12)).apply {
            setOnClickListener { onPairClicked() }
        }
        backButton = filledButton("Back to FitNutrition", dp(12)).apply {
            visibility = View.GONE
            setOnClickListener { returnToFitNutrition() }
        }
        clearButton = Button(this).apply {
            text = "Remove demo data"
            isAllCaps = false
            setOnClickListener { onClearClicked() }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
            setPadding(dp(24), dp(56), dp(24), dp(24))
            addView(TextView(context).apply {
                text = "Demo Watch"
                textSize = 28f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(PRIMARY)
            })
            addView(TextView(context).apply {
                text = "Plays the part of your watch's companion app. It writes a sample " +
                    "week into Health Connect, the same place a Fitbit's data lands."
                textSize = 15f
                setTextColor(ON_SURFACE_VARIANT)
                setPadding(0, dp(8), 0, 0)
            })
            addView(status)
            addView(pairButton)
            addView(backButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) })
            addView(clearButton)
            addView(TextView(context).apply {
                text = "Demo only. Not part of FitNutrition and never shipped with it."
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(ON_SURFACE_VARIANT)
                setPadding(0, dp(32), 0, 0)
            })
        }
    }

    private fun filledButton(label: String, radius: Int) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(PRIMARY)
            cornerRadius = radius.toFloat()
        }
    }

    private companion object {
        const val STAGE_MILLIS = 1_400L
        const val FITNUTRITION = "sheridan.dheripu.fitnutrition"

        // FitNutrition's light palette (ui/theme/Color.kt), so the two apps read as one demo.
        val PRIMARY = Color.parseColor("#1B6E26")
        val BACKGROUND = Color.parseColor("#FAFAF5")
        val ON_SURFACE = Color.parseColor("#1A1C19")
        val ON_SURFACE_VARIANT = Color.parseColor("#42493F")
    }
}
