package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataSourceLineTest {

    private val pixel = WatchSource(
        "com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2", SourceDeviceKind.WATCH
    )
    private val demoWatch = WatchSource(
        DEMO_WATCH_PACKAGE, "Demo Watch Sync", "Pixel Watch 2", SourceDeviceKind.WATCH
    )

    @Test
    fun realWatchNamesHealthConnectAndTheWatch() {
        assertEquals(
            "Data provided by Health Connect · from Google Pixel Watch 2 via Fitbit",
            DataSourceLine.text(sampleData = false, sources = listOf(pixel))
        )
    }

    @Test
    fun realSourceWithoutDeviceNamesTheApp() {
        val app = pixel.copy(deviceName = null)
        assertEquals(
            "Data provided by Health Connect · from Fitbit",
            DataSourceLine.text(false, listOf(app))
        )
    }

    @Test
    fun realButEmptySaysSo() {
        assertEquals(
            "Data provided by Health Connect · no watch data yet today",
            DataSourceLine.text(false, emptyList())
        )
    }

    @Test
    fun sampleDataIsAlwaysSimulated() {
        val sample = SimulatedWatch.PIXEL_WATCH.sampleSource()
        assertEquals(
            "Simulated data (dev) · Pixel Watch 2 via Fitbit",
            DataSourceLine.text(sampleData = true, sources = listOf(sample))
        )
        assertEquals("Simulated data (dev)", DataSourceLine.text(true, emptyList()))
    }

    @Test
    fun demoWatchAppThroughHealthConnectIsSimulated() {
        assertTrue(DataSourceLine.text(false, listOf(demoWatch)).startsWith("Simulated data (dev)"))
        assertTrue(DataSourceLine.isSimulated(false, listOf(pixel, demoWatch)))
    }

    @Test
    fun realWatchAloneIsNotSimulated() {
        assertFalse(DataSourceLine.isSimulated(false, listOf(pixel)))
    }

    @Test
    fun sampleModeWinsEvenWithARealLookingSource() {
        assertTrue(DataSourceLine.text(true, listOf(pixel)).startsWith("Simulated data (dev)"))
    }

    @Test
    fun moreThanOneDeviceIsCounted() {
        val watch = WatchSource("com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2")
        val ring = WatchSource("com.ouraring.oura", "Oura", "Oura Ring")
        assertEquals(
            "Data provided by Health Connect · from Google Pixel Watch 2 via Fitbit + 1 more",
            DataSourceLine.text(sampleData = false, sources = listOf(watch, ring))
        )
    }
}
