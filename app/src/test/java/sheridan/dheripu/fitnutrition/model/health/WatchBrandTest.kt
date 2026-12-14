package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBrandTest {

    @Test
    fun everyPathEndsAtHealthConnect() {
        WatchBrand.entries.forEach { brand ->
            assertTrue(brand.name, brand.menuPath.any { "Health Connect" in it })
        }
    }

    @Test
    fun everyPathEndsOnTheHealthConnectSwitch() {
        WatchBrand.entries.forEach { brand ->
            assertEquals(brand.name, "Health Connect", brand.menuPath.last())
        }
    }

    @Test
    fun pixelWatchSharesThroughFitbit() {
        assertEquals("Fitbit", WatchBrand.PIXEL_WATCH.companionApp)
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
