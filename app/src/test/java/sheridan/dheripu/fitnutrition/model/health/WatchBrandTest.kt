package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBrandTest {

    @Test
    fun everyWatchNamesItsAppAndHealthConnectInItsSteps() {
        WatchBrand.entries.forEach { brand ->
            assertTrue(brand.name, brand.shareSteps.any { "Health Connect" in it })
            assertTrue(brand.name, brand.shareSteps.first().contains(brand.companionApp))
        }
    }

    @Test
    fun galaxyWatchPointsAtSamsungHealth() {
        assertEquals("Samsung Health", WatchBrand.GALAXY_WATCH.companionApp)
    }
}
