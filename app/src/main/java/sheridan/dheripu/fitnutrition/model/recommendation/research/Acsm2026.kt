package sheridan.dheripu.fitnutrition.model.recommendation.research

import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem
import kotlin.math.roundToInt

/** What the user is training for, in the terms of the ACSM position stand. */
enum class TrainingGoal { STRENGTH, HYPERTROPHY, POWER, GENERAL }

/** Sets, reps, effort and (when known) load for one exercise. */
data class Prescription(
    val sets: Int,
    val reps: Int,
    val targetRir: Int,
    val loadKg: Double?,
    /** Short source-backed note shown with the suggestion. */
    val note: String
)

/**
 * Resistance-training prescription from the ACSM 2026 position stand (Currier et al.,
 * Med Sci Sports Exerc 58(4):851-872, doi 10.1249/MSS.0000000000003897):
 * - strength: heavy loads, at least 80% of 1RM, 2 to 3 sets
 * - hypertrophy: at least 10 sets per muscle per week; any load from 30 to 100% 1RM works
 * - power: 30 to 70% 1RM, moved fast, no more than about 24 reps in total
 * - effort: stop about 2 to 3 reps short of failure; training to failure is not needed
 * Load increments (2 to 5% upper body, 5 to 10% lower body) are from ACSM 2009
 * (doi 10.1249/MSS.0b013e3181915670), which the 2026 stand does not replace on this point.
 */
object Acsm2026 {
    const val TARGET_RIR = 2

    /** Easy end of the 2 to 3 reps in reserve range, for a lighter day. */
    const val EASY_RIR = 3

    /** Low end of strength's 2 to 3 sets. */
    const val STRENGTH_MIN_SETS = 2

    /** Low end of hypertrophy's 8 to 12 reps. */
    const val HYPERTROPHY_MIN_REPS = 8

    /** Power's usual and lowest share of 1RM (range 30 to 70%). */
    const val POWER_FRACTION = 0.50
    const val POWER_MIN_FRACTION = 0.30

    fun goalOf(fitnessGoal: String?): TrainingGoal {
        val g = fitnessGoal.orEmpty().lowercase()
        return when {
            g.contains("power") || g.contains("athlet") -> TrainingGoal.POWER
            g.contains("strength") || g.contains("strong") -> TrainingGoal.STRENGTH
            g.contains("gain") || g.contains("muscle") || g.contains("hypertroph") ||
                g.contains("bulk") -> TrainingGoal.HYPERTROPHY
            else -> TrainingGoal.GENERAL
        }
    }

    /** Key into workout_model.json goal_popularity for this goal. */
    fun popularityKey(goal: TrainingGoal): String = when (goal) {
        TrainingGoal.STRENGTH, TrainingGoal.POWER -> "strength"
        TrainingGoal.HYPERTROPHY -> "hypertrophy"
        TrainingGoal.GENERAL -> "strength_and_hypertrophy"
    }

    /** Fraction of 1RM aimed at, and the reps that go with it at about 2 reps in reserve. */
    private fun scheme(goal: TrainingGoal, compound: Boolean): Triple<Int, Int, Double> = when (goal) {
        // sets, reps, %1RM
        TrainingGoal.STRENGTH -> if (compound) Triple(3, 5, 0.80) else Triple(2, 8, 0.70)
        TrainingGoal.HYPERTROPHY -> Triple(3, 10, 0.70)
        TrainingGoal.POWER -> Triple(3, 5, POWER_FRACTION)
        TrainingGoal.GENERAL -> Triple(2, 12, 0.65)
    }

    /**
     * Estimated one-rep max (Epley 1985): load × (1 + reps / 30). Only sets of 10 reps or
     * fewer are used, where the estimate is reasonable.
     */
    fun epley(loadKg: Double, reps: Int): Double? =
        if (loadKg > 0.0 && reps in 1..10) loadKg * (1.0 + reps / 30.0) else null

    fun prescribe(
        goal: TrainingGoal,
        compound: Boolean,
        lowerBody: Boolean,
        history: List<WorkoutHistoryItem>
    ): Prescription {
        val (sets, reps, fraction) = scheme(goal, compound)
        val last = history.maxByOrNull { it.completedAtEpochMillis }
        val e1rm = history.mapNotNull { epley(it.loadKg, it.repetitions) }.maxOrNull()
        var load = e1rm?.let { roundToPlate(it * fraction) }
        // Progression: every set felt easy (more than 3 reps in reserve) at the target reps.
        val progressed = last != null && last.loadKg > 0.0 && last.rir > 3 && last.repetitions >= reps
        if (progressed) {
            val step = if (lowerBody) 0.05 else 0.025
            load = roundToPlate(maxOf(load ?: 0.0, last!!.loadKg * (1.0 + step)))
        }
        val note = when (goal) {
            TrainingGoal.STRENGTH -> "ACSM 2026: heavy sets near 80% of max, 2 to 3 reps in reserve"
            TrainingGoal.HYPERTROPHY -> "ACSM 2026: 10+ sets per muscle a week, stop 2 to 3 reps short"
            TrainingGoal.POWER -> "ACSM 2026: moderate load, move it fast"
            TrainingGoal.GENERAL -> "ACSM 2026: 2+ sessions a week, stop 2 to 3 reps short"
        }
        return Prescription(
            sets = sets,
            reps = reps,
            targetRir = TARGET_RIR,
            loadKg = load,
            note = if (progressed) "Up ${if (lowerBody) "5" else "2.5"}%: last session felt easy" else note
        )
    }

    /** Rounds to the nearest 2.5 kg, the smallest common plate jump. */
    fun roundToPlate(kg: Double): Double = (kg / 2.5).roundToInt() * 2.5
}
