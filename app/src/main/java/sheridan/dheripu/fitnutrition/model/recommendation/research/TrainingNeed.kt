package sheridan.dheripu.fitnutrition.model.recommendation.research

import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem
import kotlin.math.max
import kotlin.math.min

/**
 * What the user should train this week, before what they will like: ACSM 2026's 10+ sets per
 * muscle group a week (Currier et al. 2026), and each major group on about 2 days a week
 * (Schoenfeld et al. 2016; Garber et al. 2011: 2–3 days a week per muscle group), counted per
 * ExerciseDB body part over the last 7 days. The workout engine adds this as a re-rank on top of the learned score, the way the
 * meal engine adds the FSA health term (ml/workouts/workout_need_eval.py chose its strength).
 */
object TrainingNeed {

    /** The major groups with a weekly target. Others (waist, calves, forearms) get no boost. */
    val MAJOR_GROUPS = listOf("chest", "back", "shoulders", "upper legs", "upper arms")
    const val WEEKLY_TARGET_SETS = 10

    /** Days a week each major group should be trained (Schoenfeld et al. 2016). */
    const val WEEKLY_TARGET_DAYS = 2
    private const val DAY_MILLIS = 24 * 3_600_000L

    /** Sets a planned exercise counts for while the session is being built. */
    const val PLANNED_SETS = 3
    private const val WEEK_MILLIS = 7 * 24 * 3_600_000L
    private const val REASON_NEED = 0.5

    /** Sets per body part in the 7 days before [nowMillis]. */
    fun weeklySets(history: List<WorkoutHistoryItem>, nowMillis: Long): Map<String, Int> =
        history.filter { it.bodyPart.isNotBlank() && nowMillis - it.completedAtEpochMillis in 0 until WEEK_MILLIS }
            .groupBy { it.bodyPart.lowercase() }
            .mapValues { (_, items) -> items.sumOf { it.sets.coerceAtLeast(0) } }

    /** Days (UTC calendar days) each body part was trained in the 7 days before [nowMillis]. */
    fun weeklyDays(history: List<WorkoutHistoryItem>, nowMillis: Long): Map<String, Int> =
        history.filter { it.bodyPart.isNotBlank() && nowMillis - it.completedAtEpochMillis in 0 until WEEK_MILLIS }
            .groupBy { it.bodyPart.lowercase() }
            .mapValues { (_, items) -> items.map { it.completedAtEpochMillis / DAY_MILLIS }.toSet().size }

    /**
     * 1 when a major group has had nothing this week, 0 once it reached both targets: the larger
     * of the volume need (sets / 10) and, when [days] is given, the frequency need (days / 2).
     */
    fun need(bodyPart: String, weekly: Map<String, Int>, days: Map<String, Int>? = null): Double {
        val group = bodyPart.lowercase()
        if (group !in MAJOR_GROUPS) return 0.0
        val volume = 1.0 - min(1.0, (weekly[group] ?: 0) / WEEKLY_TARGET_SETS.toDouble())
        val frequency = days?.let { 1.0 - min(1.0, (it[group] ?: 0) / WEEKLY_TARGET_DAYS.toDouble()) } ?: 0.0
        return max(volume, frequency)
    }

    /** [days] plus one day for each body part already picked for today's session. */
    fun withPlannedDay(days: Map<String, Int>, plannedBodyParts: List<String>): Map<String, Int> {
        val out = days.toMutableMap()
        plannedBodyParts.map { it.lowercase() }.toSet().forEach { out.merge(it, 1, Int::plus) }
        return out
    }

    /** [weekly] plus [PLANNED_SETS] for each body part already picked for this session. */
    fun withPlanned(weekly: Map<String, Int>, plannedBodyParts: List<String>): Map<String, Int> {
        val out = weekly.toMutableMap()
        plannedBodyParts.forEach { out.merge(it.lowercase(), PLANNED_SETS, Int::plus) }
        return out
    }

    /** "Chest: 3 of 10 sets this week" when the group is clearly short, else null. */
    fun reason(bodyPart: String, weekly: Map<String, Int>): String? {
        if (need(bodyPart, weekly) < REASON_NEED) return null
        val group = bodyPart.lowercase()
        return "${group.replaceFirstChar { it.uppercase() }}: ${weekly[group] ?: 0} of " +
            "$WEEKLY_TARGET_SETS sets this week (ACSM 2026)"
    }
}
