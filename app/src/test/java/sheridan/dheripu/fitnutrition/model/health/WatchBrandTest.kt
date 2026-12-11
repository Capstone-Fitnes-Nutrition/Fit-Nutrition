package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBrandTest {

    @Test
    fun everyRealWatchNamesHealthConnectInItsSteps() {
        WatchBrand.entries.filterNot { it.isSample }.forEach { brand ->
            assertTrue(brand.name, brand.shareSteps.any { "Health Connect" in it })
            assertTrue(brand.name, brand.shareSteps.first().contains(brand.companionApp))
        }
    }

    @Test
    fun sampleWatchNeedsNoSetup() {
        assertTrue(WatchBrand.SAMPLE.isSample)
        assertEquals(1, WatchBrand.SAMPLE.shareSteps.size)
    }

    @Test
    fun savedNameRoundTripsAndUnknownIsNull() {
        assertEquals(WatchBrand.GALAXY_WATCH, WatchBrand.fromName("GALAXY_WATCH"))
        assertNull(WatchBrand.fromName("APPLE_WATCH"))
        assertNull(WatchBrand.fromName(null))
    }
}
