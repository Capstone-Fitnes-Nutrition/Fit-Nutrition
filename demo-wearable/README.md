# Demo Watch Sync (demo only)

A separate debug app that plays the part of a watch's companion app. It "pairs" with a demo
watch (a short staged message, nothing over Bluetooth) and then writes a real sample week into
Health Connect: steps, distance, total calories, resting heart rate, sleep and exercise. The
records carry the device "Simulated Pixel Watch".

FitNutrition itself is unchanged. It reads Health Connect exactly as it would for a Fitbit
synced through the Google Health app, so the Health tab, the BR4/BR5 alerts and the
health-driven recommendations all run on data read from the platform store.

The week is fixed (`DemoWeek.kt`): four ordinary days, then three nights under six hours and
a resting heart rate of 104 bpm today, which trips both alerts.

## Use

Any Android 14+ emulator has Health Connect built in, so no phone is needed.

```bash
./gradlew :demo-wearable:installDebug :app:installDebug
```

Open **Demo Watch Sync**, tap **Pair watch and sync**, allow the write permissions. Syncing
again replaces the week; **Remove demo data** deletes only what this app wrote.

## Editing the watch from the demo panel

`python3 tools/health-demo-panel/serve.py`, then open <http://localhost:8777> and leave
**Send to** on **Simulated watch**. Each save replaces that day's records in Health Connect
through `SetDayReceiver`, so FitNutrition reads the new numbers with demo mode off, like a
real watch. Pair once in the app first, so it holds its write permissions.

## The connect walkthrough

With no watch data in Health Connect, FitNutrition's connect flow ends at "Connected, but no
watch found" and offers **Show me how**: screenshots of this app and Health Connect with the
place to tap spotlighted, and a button that opens this app. Coming back to FitNutrition checks
again on its own. Tap **Remove demo data** first to rehearse that path.

To show FitNutrition's own permission sheet again, revoke its reads:

```bash
for p in STEPS DISTANCE TOTAL_CALORIES_BURNED RESTING_HEART_RATE SLEEP EXERCISE; do
  adb shell pm revoke sheridan.dheripu.fitnutrition android.permission.health.READ_$p
done
```
