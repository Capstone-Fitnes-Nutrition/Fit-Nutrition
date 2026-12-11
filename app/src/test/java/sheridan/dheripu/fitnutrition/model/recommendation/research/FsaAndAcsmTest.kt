package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem

class FsaAndAcsmTest {
    @Test
    fun allGreenIsFourPoints() {
        val lights = FsaTrafficLights.of(100.0, fatG = 2.0, satFatG = 1.0, sugarG = 4.0, sodiumMg = 100.0)!!
        assertEquals(4, lights.points)
        assertEquals("4 green", lights.describe())
    }

    @Test
    fun per100gThresholdsGiveAmberAndRed() {
        // 200 g serving: fat 10 g/100 g amber, saturates 6 g/100 g red, sugar 2 g green, salt 0.75 g amber
        val lights = FsaTrafficLights.of(200.0, fatG = 20.0, satFatG = 12.0, sugarG = 4.0, sodiumMg = 600.0)!!
        assertEquals(Light.AMBER, lights.fat)
        assertEquals(Light.RED, lights.saturates)
        assertEquals(Light.GREEN, lights.sugars)
        assertEquals(Light.AMBER, lights.salt)
    }

    @Test
    fun aLargePortionOverThePortionLimitIsRed() {
        // 400 g: fat 6 g/100 g is amber per 100 g, but 24 g per portion is over 21 g
        assertEquals(Light.RED, FsaTrafficLights.of(400.0, 24.0, 0.0, 0.0, 0.0)!!.fat)
    }

    @Test
    fun unknownServingWeightHasNoLights() {
        assertNull(FsaTrafficLights.of(null, 1.0, 1.0, 1.0, 1.0))
    }

    @Test
    fun goalsMapToAcsmCategories() {
        assertEquals(TrainingGoal.HYPERTROPHY, Acsm2026.goalOf("Muscle Gain"))
        assertEquals(TrainingGoal.STRENGTH, Acsm2026.goalOf("Build strength"))
        assertEquals(TrainingGoal.GENERAL, Acsm2026.goalOf("Weight Loss"))
    }

    @Test
    fun epleyUsesOnlySetsOfTenOrFewer() {
        assertEquals(120.0, Acsm2026.epley(100.0, 6)!!, 1e-9)
        assertNull(Acsm2026.epley(100.0, 12))
    }

    @Test
    fun strengthCompoundIsHeavyWithTwoRepsInReserve() {
        val history = listOf(item(load = 100.0, reps = 6, rir = 2))
        val rx = Acsm2026.prescribe(TrainingGoal.STRENGTH, compound = true, lowerBody = false, history = history)
        assertEquals(3, rx.sets)
        assertEquals(5, rx.reps)
        assertEquals(2, rx.targetRir)
        assertEquals(95.0, rx.loadKg!!, 1e-9) // 80% of e1RM 120 = 96 -> nearest 2.5 kg
    }

    @Test
    fun noHistoryMeansNoLoadGuess() {
        assertNull(Acsm2026.prescribe(TrainingGoal.HYPERTROPHY, true, false, emptyList()).loadKg)
    }

    @Test
    fun easySetsProgressMoreForLowerBody() {
        val easy = listOf(item(load = 100.0, reps = 10, rir = 4))
        val upper = Acsm2026.prescribe(TrainingGoal.HYPERTROPHY, true, lowerBody = false, history = easy)
        val lower = Acsm2026.prescribe(TrainingGoal.HYPERTROPHY, true, lowerBody = true, history = easy)
        assertEquals(102.5, upper.loadKg!!, 1e-9)
        assertEquals(105.0, lower.loadKg!!, 1e-9)
    }

    private fun item(load: Double, reps: Int, rir: Int) = WorkoutHistoryItem(
        exerciseName = "bench press", sets = 3, repetitions = reps, durationMinutes = 0,
        completedAtEpochMillis = 1L, loadKg = load, rir = rir
    )
}
