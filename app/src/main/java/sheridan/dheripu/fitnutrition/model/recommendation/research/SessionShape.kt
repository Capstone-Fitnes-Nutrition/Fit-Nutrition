package sheridan.dheripu.fitnutrition.model.recommendation.research

/**
 * Two session-shape rules, tested on held-out lifters in ml/workouts/workout_rules_eval.py
 * (ml/results/workout_rules_eval.json). Both are **on by default** ([ENFORCED]) by Florian's
 * decision (13 Dec 2026), although as hard filters they failed their pre-set pass rules: top-10
 * drops .144 against a .05 limit
 * (with the coach values below; .225 with the earlier cap 2 and ratio 1.977). Users can switch them off on the Profile screen
 * ("Strict split rules"), which is stored on the phone only. The twice-a-week rule
 * ([TrainingNeed]) and the 48 h rest rule are always on.
 *
 * - At most [GROUP_CAP] muscle groups per session. Ratamess et al. 2009 (ACSM, p. 695): split
 *   routines train one to three muscle groups per workout. 3 is **learned** from the 68 Liftosaur
 *   coach programs: the median distinct body parts per program day (535 days with 2+ exercises,
 *   p25–p75 2–3; ml/results/coach_session_shape.json), by the pre-set rule in
 *   rules_preregistration.md §6. The 66 tuning lifters' median is 3 too (p25–p75 2–3).
 * - Push/pull: this week's push sets (chest, shoulders) stay within [PUSH_PULL_RATIO] × pull
 *   sets (back) plus [SLACK_SETS], and the other way round. 3.293 is the coach programs' pooled
 *   push:pull **set** ratio (2,944 vs 894 sets, same file), again by the §6 rule. Caveat: one
 *   powerlifting program (Sheiko) brings 762 push sets against 8 pull; the median program ratio
 *   is 1.615 and the 133 lifters' own ratio is 2.029. [SLACK_SETS] (one exercise) is a design
 *   choice; slack 0 and 6 were tested too (ml/results/workout_rules_eval_coach.json).
 */
object SessionShape {
    const val ENFORCED = true
    const val GROUP_CAP = 3
    const val PUSH_PULL_RATIO = 3.293
    const val SLACK_SETS = 3

    val PUSH = setOf("chest", "shoulders")
    val PULL = setOf("back")

    /** True when [bodyPart] can join a session that already trains [pickedBodyParts]. */
    fun withinGroupCap(bodyPart: String, pickedBodyParts: List<String>): Boolean {
        val have = pickedBodyParts.map { it.lowercase() }.toSet()
        val group = bodyPart.lowercase()
        return group in have || have.size < GROUP_CAP
    }

    /**
     * True when one more exercise ([setsPerExercise] sets) on [bodyPart] keeps push and pull
     * within the ratio, given this week's sets per body part including today's plan.
     */
    fun keepsPushPullBalance(bodyPart: String, weekSets: Map<String, Int>, setsPerExercise: Int): Boolean {
        val group = bodyPart.lowercase()
        val push = PUSH.sumOf { weekSets[it] ?: 0 }.toDouble()
        val pull = PULL.sumOf { weekSets[it] ?: 0 }.toDouble()
        return when (group) {
            in PUSH -> push + setsPerExercise <= PUSH_PULL_RATIO * pull + SLACK_SETS
            in PULL -> pull + setsPerExercise <= push / PUSH_PULL_RATIO + SLACK_SETS
            else -> true
        }
    }
}
