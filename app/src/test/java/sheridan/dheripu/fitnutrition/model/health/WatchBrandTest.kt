package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchBrandTest {

    @Test
    fun otherWatchPathsEndAtHealthConnect() {
        listOf(WatchBrand.SAMSUNG, WatchBrand.GARMIN, WatchBrand.OTHER).forEach { brand ->
            assertEquals(brand.name, "Health Connect", brand.menuPath.last())
        }
    }

    @Test
    fun fitbitFollowsTheGoogleHealthApp() {
        assertEquals("Google Health", WatchBrand.FITBIT.companionApp)
        assertEquals(
            "Devices and apps → Partner apps → Sync your favorite health apps → Set up",
            WatchBrand.FITBIT.pathText
        )
    }

    @Test
    fun pixelWatchSharesThroughTheSameApp() {
        assertEquals(WatchBrand.FITBIT.companionApp, WatchBrand.PIXEL_WATCH.companionApp)
        assertEquals(WatchBrand.FITBIT.packageName, WatchBrand.PIXEL_WATCH.packageName)
    }

    @Test
    fun samsungGoesThroughSamsungHealthSettings() {
        assertEquals(
            "Settings → Connected services → Health Connect",
            WatchBrand.SAMSUNG.pathText
        )
    }

    @Test
    fun anotherWatchHasNoAppToOpen() {
        assertNull(WatchBrand.OTHER.packageName)
    }
}
