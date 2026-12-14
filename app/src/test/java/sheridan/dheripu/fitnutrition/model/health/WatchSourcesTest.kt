package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchSourcesTest {

    @Test
    fun knownCompanionAppsGetTheirBrandName() {
        assertEquals("Fitbit", WatchSources.appName("com.fitbit.FitbitMobile"))
        assertEquals("Samsung Health", WatchSources.appName("com.sec.android.app.shealth"))
        assertEquals("Pixel Watch", WatchSources.appName("com.google.android.apps.wear.companion"))
    }

    @Test
    fun unknownPackageFallsBackToItsLastSegment() {
        assertEquals("Healthconnectsample", WatchSources.appName("com.example.healthconnectsample"))
        assertEquals("Solo", WatchSources.appName("solo"))
    }

    @Test
    fun deviceNameJoinsMakerAndModelWithoutRepeatingTheMaker() {
        assertEquals("Google Pixel Watch 2", WatchSources.deviceName("Google", "Pixel Watch 2"))
        assertEquals("Fitbit Charge 6", WatchSources.deviceName("Fitbit", "Fitbit Charge 6"))
        assertEquals("Charge 6", WatchSources.deviceName(" ", "Charge 6"))
        assertEquals("Samsung", WatchSources.deviceName("Samsung", null))
        assertNull(WatchSources.deviceName(null, ""))
    }

    @Test
    fun mergeDropsDuplicatesAndPutsWatchesBeforePhones() {
        val phone = WatchSource("com.google.android.apps.fitness", "Google Fit",
            deviceKind = SourceDeviceKind.PHONE)
        val watch = WatchSource("com.fitbit.FitbitMobile", "Fitbit", "Fitbit Sense 2",
            SourceDeviceKind.WATCH)

        val merged = WatchSources.merge(listOf(phone, watch, watch.copy()))

        assertEquals(listOf(watch, phone), merged)
    }

    @Test
    fun labelReadsAppThenDevice() {
        assertEquals("Fitbit, Fitbit Sense 2",
            WatchSource("p", "Fitbit", "Fitbit Sense 2").label)
        assertEquals("Google Fit", WatchSource("p", "Google Fit").label)
    }
}
