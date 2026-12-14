package sheridan.dheripu.fitnutrition.model.recommendation

import org.junit.Assert.assertEquals
import org.junit.Test

/** Synced steps may raise the workout level above the profile setting but never lower it. */
class ActivityLevelChoiceTest {

    @Test
    fun syncedLevelRaisesALowerProfileSetting() {
        assertEquals("HIGH", WorkoutRules.higherActivityLevel("Sedentary", "HIGH"))
    }

    @Test
    fun lowSyncedStepsDoNotPullAnActiveProfileDown() {
        assertEquals("Very Active", WorkoutRules.higherActivityLevel("Very Active", "SEDENTARY"))
    }

    @Test
    fun equalLevelsKeepTheProfileWording() {
        val level = WorkoutRules.higherActivityLevel("Moderately Active", "MODERATE")
        assertEquals("Moderately Active", level)
    }

    @Test
    fun missingSyncedLevelFallsBackToProfile() {
        assertEquals("Lightly Active", WorkoutRules.higherActivityLevel("Lightly Active", null))
    }

    @Test
    fun blankProfileUsesSyncedLevel() {
        assertEquals("LOW", WorkoutRules.higherActivityLevel("", "LOW"))
    }
}
