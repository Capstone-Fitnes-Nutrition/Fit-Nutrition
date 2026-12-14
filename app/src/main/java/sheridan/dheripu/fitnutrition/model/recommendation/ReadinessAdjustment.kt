package sheridan.dheripu.fitnutrition.model.recommendation

import sheridan.dheripu.fitnutrition.model.health.Readiness
import sheridan.dheripu.fitnutrition.model.recommendation.research.Acsm2026
import sheridan.dheripu.fitnutrition.model.recommendation.research.TrainingGoal

/**
 * Eases a workout when [Readiness] says so. The exercises stay the same; only the dose moves
 * to the easy end of the ranges in the ACSM 2026 position stand (Currier et al. 2026), so no
 * cut is a number we made up:
 * - every goal: stop 3 reps short instead of 2 (the stand's 2 to 3 reps in reserve)
 * - strength: 2 sets (its 2 to 3 sets)
 * - hypertrophy: 8 reps (its 8 to 12 reps)
 * - power: 30% of 1RM instead of 50% (its 30 to 70% 1RM)
 * Cardio has no resistance range to move within, so it is left as it is.
 */
object ReadinessAdjustment {

    fun apply(
        readiness: Readiness,
        goal: TrainingGoal,
        items: List<ScoredRecommendation<PrescribedExercise>>
    ): List<ScoredRecommendation<PrescribedExercise>> =
        if (!readiness.eases) items else items.map { it.copy(item = lighter(goal, it.item)) }

    fun lighter(goal: TrainingGoal, rx: PrescribedExercise): PrescribedExercise {
        if (rx.exercise.isCardio()) return rx
        val eased = rx.copy(targetRir = maxOf(rx.targetRir ?: Acsm2026.TARGET_RIR, Acsm2026.EASY_RIR))
        return when (goal) {
            TrainingGoal.STRENGTH -> eased.copy(sets = minOf(rx.sets, Acsm2026.STRENGTH_MIN_SETS))
            TrainingGoal.HYPERTROPHY ->
                eased.copy(reps = minOf(rx.reps, Acsm2026.HYPERTROPHY_MIN_REPS))
            TrainingGoal.POWER -> eased.copy(
                loadKg = rx.loadKg?.let {
                    Acsm2026.roundToPlate(it * Acsm2026.POWER_MIN_FRACTION / Acsm2026.POWER_FRACTION)
                }
            )
            TrainingGoal.GENERAL -> eased
        }
    }
}
