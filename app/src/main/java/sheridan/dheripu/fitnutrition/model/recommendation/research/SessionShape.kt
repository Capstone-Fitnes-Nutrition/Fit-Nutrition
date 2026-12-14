package sheridan.dheripu.fitnutrition.model.recommendation.research

/**
 * Two session-shape rules, tested on held-out lifters in ml/workouts/workout_rules_eval.py
 * (ml/results/workout_rules_eval.json). Both are **off by default** ([ENFORCED]) because, as
 * hard filters, they cost more top-10 accuracy than the pre-set limit (.05) without making the
 * week more balanced. The twice-a-week rule ([TrainingNeed]) and the 48 h rest rule are on.
 *
 * - At most [GROUP_CAP] muscle groups per session. Ratamess et al. 2009 (ACSM, p. 695): split
 *   routines train one to three muscle groups per workout. 2 is learned: the median distinct
 *   body parts per session of 66 tuning lifters (3,522 sessions). The engine already builds a
 *   median of 2 groups without the cap.
 * - Push/pull balance: this week's push sets (chest, shoulders) stay within [PUSH_PULL_RATIO]
 *   × pull sets (back) plus [SLACK_SETS], and the other way round. 1.977 is learned from the
 *   coach programs (423 push vs 214 pull exercise slots); the 133 lifters' own ratio is 2.029.
 *   [SLACK_SETS] (one exercise) is a design choice; slack 0 and 6 were tested too.
 */
object SessionShape {
    const val ENFORCED = false
    const val GROUP_CAP = 2
    const val PUSH_PULL_RATIO = 1.977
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
