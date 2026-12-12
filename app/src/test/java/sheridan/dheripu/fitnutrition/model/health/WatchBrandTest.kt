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
    fun galaxyWatchGoesThroughSamsungHealthSettings() {
        assertEquals("Samsung Health", WatchBrand.GALAXY_WATCH.companionApp)
        assertEquals(
            "Settings → Health Connect → App permissions",
            WatchBrand.GALAXY_WATCH.pathText
        )
    }

    @Test
    fun anotherWatchHasNoAppToOpen() {
        assertNull(WatchBrand.OTHER.packageName)
    }
}
