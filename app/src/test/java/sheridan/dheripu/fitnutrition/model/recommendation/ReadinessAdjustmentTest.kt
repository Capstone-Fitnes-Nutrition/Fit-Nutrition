package sheridan.dheripu.fitnutrition.model.recommendation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.health.Readiness
import sheridan.dheripu.fitnutrition.model.health.ReadinessSignal
import sheridan.dheripu.fitnutrition.model.recommendation.research.TrainingGoal

class ReadinessAdjustmentTest {
    private val squat = Exercise("1", "squat", "upper legs", "quads", emptyList(), "barbell")
    private val run = Exercise("2", "run", "cardio", "cardiovascular system", emptyList(), "body weight")

    private fun rx(sets: Int = 3, reps: Int = 5, load: Double? = 100.0, rir: Int? = 2) =
        PrescribedExercise(squat, sets, reps, 0, loadKg = load, targetRir = rir)

    private val lighter = Readiness.Lighter(ReadinessSignal.ShortSleep(336))

    private fun scored(item: PrescribedExercise) = ScoredRecommendation(
        recommendationId = "r", itemId = item.exercise.id, item = item,
        score = ScoreBreakdown(1.0, emptyMap()), reasons = emptyList(), tags = emptyList()
    )

    @Test
    fun strengthDropsToTwoSetsAndThreeInReserve() {
        val out = ReadinessAdjustment.lighter(TrainingGoal.STRENGTH, rx())
        assertEquals(2, out.sets)
        assertEquals(5, out.reps)
        assertEquals(100.0, out.loadKg!!, 1e-9)
        assertEquals(3, out.targetRir)
    }

    @Test
    fun strengthAlreadyAtTwoSetsStaysThere() {
        assertEquals(2, ReadinessAdjustment.lighter(TrainingGoal.STRENGTH, rx(sets = 2)).sets)
    }

    @Test
    fun hypertrophyDropsToEightReps() {
        val out = ReadinessAdjustment.lighter(TrainingGoal.HYPERTROPHY, rx(reps = 10))
        assertEquals(3, out.sets)
        assertEquals(8, out.reps)
        assertEquals(3, out.targetRir)
    }

    @Test
    fun powerDropsFromFiftyToThirtyPercentOfMax() {
        // 100 kg at 50% means a 200 kg max; 30% of that is 60 kg
        val out = ReadinessAdjustment.lighter(TrainingGoal.POWER, rx(load = 100.0))
        assertEquals(60.0, out.loadKg!!, 1e-9)
    }

    @Test
    fun powerWithoutAKnownLoadKeepsNoLoad() {
        assertEquals(null, ReadinessAdjustment.lighter(TrainingGoal.POWER, rx(load = null)).loadKg)
    }

    @Test
    fun generalOnlyEasesTheEffort() {
        val out = ReadinessAdjustment.lighter(TrainingGoal.GENERAL, rx(sets = 2, reps = 12))
        assertEquals(2, out.sets)
        assertEquals(12, out.reps)
        assertEquals(3, out.targetRir)
    }

    @Test
    fun missingRirBecomesThree() {
        assertEquals(3, ReadinessAdjustment.lighter(TrainingGoal.GENERAL, rx(rir = null)).targetRir)
    }

    @Test
    fun cardioIsLeftAlone() {
        val cardio = PrescribedExercise(run, 0, 0, 20)
        assertSame(cardio, ReadinessAdjustment.lighter(TrainingGoal.STRENGTH, cardio))
    }

    @Test
    fun noDataAndAsPlannedChangeNothing() {
        val items = listOf(scored(rx()))
        assertSame(items, ReadinessAdjustment.apply(Readiness.NoData, TrainingGoal.STRENGTH, items))
        assertSame(items, ReadinessAdjustment.apply(Readiness.AsPlanned(450, 60), TrainingGoal.STRENGTH, items))
    }

    @Test
    fun restOrMobilityEasesLikeLighter() {
        val rest = Readiness.RestOrMobility(listOf(ReadinessSignal.ShortSleep(300)))
        val out = ReadinessAdjustment.apply(rest, TrainingGoal.STRENGTH, listOf(scored(rx())))
        assertEquals(2, out.single().item.sets)
        assertEquals("1", out.single().item.exercise.id)
    }

    @Test
    fun lighterKeepsTheSameExercisesInTheSameOrder() {
        val items = listOf(scored(rx()), scored(rx().copy(exercise = run, sets = 0, reps = 0, durationMinutes = 20)))
        val out = ReadinessAdjustment.apply(lighter, TrainingGoal.STRENGTH, items)
        assertEquals(items.map { it.item.exercise.id }, out.map { it.item.exercise.id })
    }
}
