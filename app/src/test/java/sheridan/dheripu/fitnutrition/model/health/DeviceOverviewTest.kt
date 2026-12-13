package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceOverviewTest {

    private val today = 1_000_000L
    private val watch = WatchSource(
        "com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2", SourceDeviceKind.WATCH
    )
    private val ring = WatchSource("com.ouraring.oura", "Oura", "Oura Ring", SourceDeviceKind.RING)
    private val phone = WatchSource(
        "com.google.android.apps.fitness", "Google Fit", "Pixel 9a", SourceDeviceKind.PHONE
    )

    private fun reading(source: WatchSource, metric: TrackedMetric, at: Long = today + 10) =
        DeviceReading(source, metric, at)

    @Test
    fun noReadingsMeansNoDevices() {
        val overview = DeviceOverview.build(emptyList(), today)
        assertTrue(overview.devices.isEmpty())
        assertTrue(overview.today.isEmpty())
        assertFalse(overview.hasMultipleDevices)
    }

    @Test
    fun oneDeviceListsEveryMetricItSent() {
        val overview = DeviceOverview.build(
            listOf(
                reading(watch, TrackedMetric.STEPS),
                reading(watch, TrackedMetric.SLEEP),
                reading(watch, TrackedMetric.STEPS, today + 50)
            ),
            today
        )
        val device = overview.devices.single()
        assertEquals(setOf(TrackedMetric.STEPS, TrackedMetric.SLEEP), device.metrics)
        assertEquals(today + 50, device.lastDataMillis)
    }

    @Test
    fun watchesComeBeforeRingsAndThePhone() {
        val overview = DeviceOverview.build(
            listOf(
                reading(phone, TrackedMetric.STEPS),
                reading(ring, TrackedMetric.SLEEP),
                reading(watch, TrackedMetric.STEPS)
            ),
            today
        )
        assertEquals(listOf(watch, ring, phone), overview.devices.map { it.source })
        assertTrue(overview.hasMultipleDevices)
    }

    @Test
    fun eachMetricNamesTheDevicesThatSentItToday() {
        val overview = DeviceOverview.build(
            listOf(
                reading(watch, TrackedMetric.STEPS),
                reading(ring, TrackedMetric.SLEEP),
                reading(ring, TrackedMetric.RESTING_HEART_RATE)
            ),
            today
        )
        val bySteps = overview.today.first { it.metric == TrackedMetric.STEPS }
        val bySleep = overview.today.first { it.metric == TrackedMetric.SLEEP }
        assertEquals(listOf(watch), bySteps.devices)
        assertEquals(listOf(ring), bySleep.devices)
        assertFalse(bySleep.hasOverlap)
    }

    @Test
    fun readingsBeforeMidnightCountForTheDeviceButNotForToday() {
        val overview = DeviceOverview.build(
            listOf(reading(watch, TrackedMetric.STEPS, today - 100)),
            today
        )
        assertTrue(overview.devices.single().quietToday(today))
        assertTrue(overview.today.isEmpty())
    }

    @Test
    fun overlapKeepsOnlyTheAppsHealthConnectCounted() {
        val overview = DeviceOverview.build(
            listOf(reading(watch, TrackedMetric.STEPS), reading(phone, TrackedMetric.STEPS)),
            today,
            countedApps = mapOf(TrackedMetric.STEPS to setOf(watch.packageName))
        )
        val steps = overview.today.single()
        assertTrue(steps.hasOverlap)
        assertEquals(listOf(watch, phone), steps.devices)
        assertEquals(listOf(watch), steps.counted)
    }

    @Test
    fun unknownCountedAppsFallBackToEveryDevice() {
        val overview = DeviceOverview.build(
            listOf(reading(watch, TrackedMetric.STEPS)),
            today,
            countedApps = mapOf(TrackedMetric.STEPS to setOf("some.other.app"))
        )
        assertEquals(listOf(watch), overview.today.single().counted)
    }

    @Test
    fun demoAndSampleDevicesAreMarkedSimulated() {
        val demo = WatchSource(DEMO_WATCH_PACKAGE, "Demo Watch Sync", "Pixel Watch 2")
        val sample = SimulatedWatch.OURA.sampleSource()
        val overview = DeviceOverview.build(
            listOf(
                reading(demo, TrackedMetric.STEPS),
                reading(sample, TrackedMetric.SLEEP),
                reading(watch, TrackedMetric.STEPS)
            ),
            today
        )
        val simulated = overview.devices.associate { it.source.deviceName to it.simulated }
        assertEquals(true, simulated["Pixel Watch 2"])
        assertEquals(true, simulated["Oura Ring"])
        assertEquals(false, simulated["Google Pixel Watch 2"])
    }
}
