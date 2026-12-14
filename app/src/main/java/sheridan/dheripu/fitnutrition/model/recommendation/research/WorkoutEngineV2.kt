package sheridan.dheripu.fitnutrition.model.recommendation.research

import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.RecommendationResponse
import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.PrescribedExercise
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationEngine
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.ScoreBreakdown
import sheridan.dheripu.fitnutrition.model.recommendation.ScoredRecommendation
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import sheridan.dheripu.fitnutrition.model.recommendation.WorkoutRules
import sheridan.dheripu.fitnutrition.model.recommendation.isCardio
import kotlin.math.ln
import kotlin.random.Random

/**
 * The trained workout recommender ("research engine").
 *
 * 1. Hard filters (ACSM 2026 safety rules): equipment the user owns, level within theirs,
 *    no muscle group trained in the last 48 hours (Garber et al. 2011), injured areas out.
 * 2. Session size from the split templates learned from coach programs (days per week),
 *    capped by the minutes the user has.
 * 3. Greedy session building, compound lift first: each next exercise is scored on how often
 *    coaches and real lifters pair it with what is already picked (item-based CF over 68
 *    Liftosaur programs plus 133 lifters' public Strong and Hevy logs),
 *    how common it is in programs for the user's goal, whether the user has done it before,
 *    and the user's own training style (equipment and body-part weights).
 * 4. The weights were refit on real lifters (ml/workouts/evaluate_workout_engine.py): next
 *    exercise in the top 10 for .677 of held-out lifters' picks vs .526 for the coach-only
 *    weights. They are personalised with Bayesian linear regression (Liao et al. 2020),
 *    replayed from the user's feedback. Replaying real logs showed a weak prior and Thompson
 *    sampling made picks worse, so the prior is strong and exploration is off by default.
 * 5. A training-need re-rank ([TrainingNeed]) boosts muscle groups short of ACSM's 10 weekly
 *    sets or trained on fewer than 2 days this week (Schoenfeld et al. 2016), so the week stays
 *    balanced: on 48 held-out lifters, push/pull imbalance fell from 1.15 to 0.85 and guideline
 *    coverage rose from .507 to .524, for .049 of top-10 accuracy. Adding the 2-days rule cost
 *    nothing (+.001) and raised the share of groups trained twice a week from .385 to .394
 *    (ml/results/workout_rules_eval.json). The [SessionShape] rules are tested but off.
 * 6. Sets, reps, effort and load from the ACSM 2026 position stand ([Acsm2026]).
 */
class WorkoutEngineV2(
    private val model: WorkoutModel,
    private val exploreScale: Double = EXPLORE_SCALE,
    private val randomFor: (Long) -> Random = { Random(it) },
    private val enforceSessionShape: Boolean = SessionShape.ENFORCED
) : RecommendationEngine<WorkoutRecommendationContext, Exercise, PrescribedExercise> {

    val featureKeys: List<String> =
        listOf(PAIR, POP, DONE) + EQUIPMENT.map { "rx:eq:$it" } + BODY_PARTS.map { "rx:bp:$it" } + BIAS

    /** The population model as a learner prior; quiz favourites nudge their equipment up. */
    fun prior(favouriteEquipment: List<String> = emptyList()): BayesianLinearLearner {
        val favourites = favouriteEquipment.map { it.trim().lowercase() }.toSet()
        val mean = DoubleArray(featureKeys.size)
        val precision = DoubleArray(featureKeys.size) { ATTRIBUTE_PRECISION }
        mean[0] = model.weight("pairing") * PRIOR_SCALE
        mean[1] = model.weight("goal_popularity") * PRIOR_SCALE
        mean[2] = model.weight("done_before") * PRIOR_SCALE
        for (k in 0..2) precision[k] = GENERAL_PRECISION
        EQUIPMENT.forEachIndexed { i, e -> if (e in favourites) mean[3 + i] = FAVOURITE_PRIOR }
        mean[featureKeys.lastIndex] = BIAS_PRIOR
        precision[featureKeys.lastIndex] = BIAS_PRECISION
        return BayesianLinearLearner.fromPrior(mean, precision)
    }

    /** The learned training-style weights per equipment and body part, strongest first. */
    fun styleOf(context: WorkoutRecommendationContext, preferences: UserPreferenceProfile): List<Pair<String, Double>> {
        val mean = learnerFor(context, preferences).mean()
        return featureKeys.indices
            .filter { featureKeys[it].startsWith("rx:eq:") || featureKeys[it].startsWith("rx:bp:") }
            .map { featureKeys[it].substringAfterLast(':') to mean[it] }
            .sortedByDescending { it.second }
    }

    override fun recommend(
        context: WorkoutRecommendationContext,
        candidates: List<Exercise>,
        preferences: UserPreferenceProfile,
        nowMillis: Long
    ): RecommendationResponse<ScoredRecommendation<PrescribedExercise>> {
        val offered = candidates.distinctBy { it.id }.filterNot { it.id in preferences.dismissedItemIds }
        val owned = offered.filter { WorkoutRules.hasEquipment.keep(context, it) }
        val levelOk = owned.filter { levelOf(it) <= WorkoutRules.maxDifficulty(context) }
        val injuries = context.injuries.map { it.trim().lowercase() }.filter(String::isNotBlank)
        val safe = levelOk.filterNot { ex ->
            injuries.any { ex.bodyPart.lowercase().contains(it) || ex.target.lowercase().contains(it) }
        }
        val eligible = safe.filter { ex -> ex.isCardio() || rested(context, ex.bodyPart, nowMillis) }
        val advisory = listOfNotNull(
            (offered.size - owned.size).takeIf { it > 0 }?.let {
                WorkoutRules.equipmentLockMessage(it, offered.filterNot { e -> e in owned }.map { e -> e.equipment })
            },
            (owned.size - levelOk.size).takeIf { it > 0 }?.let { WorkoutRules.levelLockMessage(context, it) },
            (safe.size - eligible.size).takeIf { it > 0 }?.let {
                "$it exercises skipped: that muscle group was trained in the last 48 hours."
            }
        ).joinToString(" ").ifBlank { null }
        if (eligible.isEmpty()) {
            return RecommendationResponse(
                recommendations = emptyList(),
                rationale = when {
                    candidates.isEmpty() -> "Couldn't load any exercises to rank. Try again."
                    offered.isEmpty() -> "You've turned down everything for now. Try again in a few minutes."
                    safe.isNotEmpty() -> "Everything here works muscles trained in the last 48 hours. Rest or pick cardio."
                    else -> advisory ?: "No exercises matched your equipment, level and injuries."
                }
            )
        }

        val goal = Acsm2026.goalOf(context.fitnessGoal)
        val popularity = model.goalPopularity[Acsm2026.popularityKey(goal)].orEmpty()
        val doneIds = context.recentWorkouts.map { it.exerciseId }.filter(String::isNotBlank).toSet() +
            preferences.events.filter { it.type == RecommendationType.WORKOUT && it.action == FeedbackAction.COMPLETED }
                .map { it.itemId }
        val doneNames = context.recentWorkouts.map { it.exerciseName.lowercase() }.toSet()
        fun done(ex: Exercise) = ex.id in doneIds || ex.name.lowercase() in doneNames
        val popZ = MealEngineV2.zScores(eligible.map { popularity[it.id] ?: 0.0 })
        val doneZ = MealEngineV2.zScores(eligible.map { if (done(it)) 1.0 else 0.0 })
        val zIndex = eligible.withIndex().associate { (i, e) -> e.id to i }

        val w = learnerFor(context, preferences).sample(randomFor(nowMillis), exploreScale)
        val weekly = TrainingNeed.weeklySets(context.recentWorkouts, nowMillis)
        val weeklyDays = TrainingNeed.weeklyDays(context.recentWorkouts, nowMillis)

        val template = model.template(context.daysPerWeek)
        val byMinutes = context.sessionMinutes?.let { it / MINUTES_PER_EXERCISE }
        val count = minOf(template?.exercisesPerDay ?: DEFAULT_COUNT, byMinutes ?: MAX_COUNT)
            .coerceIn(MIN_COUNT, MAX_COUNT)

        val picked = mutableListOf<Step>()
        val perBodyPart = mutableMapOf<String, Int>()
        var remaining = eligible
        var lastScores: List<Step> = emptyList()
        while (picked.size < count) {
            val pairRaw = remaining.map { c -> picked.sumOf { model.pairWeight(c.id, it.exercise.id) } }
            val pairZ = MealEngineV2.zScores(pairRaw.map { ln(1.0 + 10.0 * it) })
            val pickedParts = picked.map { it.exercise.bodyPart }
            val planned = TrainingNeed.withPlanned(weekly, pickedParts)
            val plannedDays = TrainingNeed.withPlannedDay(weeklyDays, pickedParts)
            val needZ = MealEngineV2.zScores(remaining.map { TrainingNeed.need(it.bodyPart, planned, plannedDays) })
            val steps = remaining.mapIndexed { k, c ->
                val z = zIndex.getValue(c.id)
                val x = DoubleArray(featureKeys.size)
                x[0] = pairZ[k]; x[1] = popZ[z]; x[2] = doneZ[z]
                EQUIPMENT.indexOf(c.equipment.lowercase()).takeIf { it >= 0 }?.let { x[3 + it] = 1.0 }
                BODY_PARTS.indexOf(c.bodyPart.lowercase()).takeIf { it >= 0 }?.let { x[3 + EQUIPMENT.size + it] = 1.0 }
                x[featureKeys.lastIndex] = 1.0
                // What you should do first (ACSM weekly volume), what you'll do second (learned).
                val score = x.indices.sumOf { w[it] * x[it] } + NEED_WEIGHT * PRIOR_SCALE * needZ[k]
                Step(c, x, score, pairRaw[k], needZ[k], TrainingNeed.reason(c.bodyPart, planned))
            }.sortedWith(compareByDescending<Step> { it.score }.thenBy { it.exercise.id })
            lastScores = steps
            val underCap = steps.filter { (perBodyPart[it.exercise.bodyPart.lowercase()] ?: 0) < MAX_PER_BODY_PART }
            val allowed = if (enforceSessionShape) {
                underCap.filter {
                    SessionShape.withinGroupCap(it.exercise.bodyPart, pickedParts) &&
                        SessionShape.keepsPushPullBalance(it.exercise.bodyPart, planned, TrainingNeed.PLANNED_SETS)
                }.ifEmpty { underCap }
            } else {
                underCap
            }
            // Compound lift first (91% of coach program days open with one).
            val next = (if (picked.isEmpty()) allowed.firstOrNull { isCompound(it.exercise) } else null)
                ?: allowed.firstOrNull() ?: break
            picked += next
            perBodyPart.merge(next.exercise.bodyPart.lowercase(), 1, Int::plus)
            remaining = remaining.filterNot { it.id == next.exercise.id }
        }

        val recommendations = picked.mapIndexed { i, step -> step.toRecommendation(context, goal, picked.take(i), w, nowMillis) }
        val reserves = lastScores.filter { s -> picked.none { it.exercise.id == s.exercise.id } }
            .take(MAX_RESERVES)
            .map { it.toRecommendation(context, goal, picked, w, nowMillis) }
        return RecommendationResponse(
            recommendations = recommendations,
            rationale = "Built a $count-exercise session from ${eligible.size} safe options with the trained model.",
            advisory = advisory,
            reserves = reserves
        )
    }

    private fun learnerFor(context: WorkoutRecommendationContext, preferences: UserPreferenceProfile) =
        LearnerReplay.replay(
            prior(context.favouriteEquipment), featureKeys, RecommendationType.WORKOUT,
            preferences.events.filter { it.createdAt > context.tasteResetAt }
        )

    private class Step(
        val exercise: Exercise,
        val x: DoubleArray,
        val score: Double,
        val pairRaw: Double,
        val needZ: Double = 0.0,
        val needReason: String? = null
    )

    private fun Step.toRecommendation(
        context: WorkoutRecommendationContext,
        goal: TrainingGoal,
        before: List<Step>,
        w: DoubleArray,
        nowMillis: Long
    ): ScoredRecommendation<PrescribedExercise> {
        val ex = exercise
        val history = context.recentWorkouts.filter {
            (it.exerciseId.isNotBlank() && it.exerciseId == ex.id) || it.exerciseName.equals(ex.name, ignoreCase = true)
        }
        val prescription = if (ex.isCardio()) {
            WorkoutRules.prescribe(context, ex)
        } else {
            val rx = Acsm2026.prescribe(goal, isCompound(ex), isLowerBody(ex), history)
            PrescribedExercise(
                exercise = ex, sets = rx.sets, reps = rx.reps, durationMinutes = 0,
                previous = history.maxByOrNull(WorkoutHistoryItem::completedAtEpochMillis),
                loadKg = rx.loadKg, targetRir = rx.targetRir
            )
        }
        val reasons = buildList {
            needReason?.let { add(it) }
            before.maxByOrNull { model.pairWeight(ex.id, it.exercise.id) }
                ?.takeIf { model.pairWeight(ex.id, it.exercise.id) >= PAIR_REASON }
                ?.let { add("Often paired with ${it.exercise.name} by coaches and lifters") }
            EQUIPMENT.indexOf(ex.equipment.lowercase()).takeIf { it >= 0 && w[3 + it] >= STYLE_REASON }
                ?.let { add("You like ${ex.equipment}") }
            if (x[1] > 0.5) add("Common in ${Acsm2026.popularityKey(goal).replace('_', ' ')} programs")
            if (context.recentWorkouts.isNotEmpty() && !ex.isCardio()) {
                add("${ex.bodyPart.replaceFirstChar(Char::uppercase)} rested, last trained over 48 h ago")
            }
            if (!ex.isCardio()) add(Acsm2026.prescribe(goal, isCompound(ex), isLowerBody(ex), history).note)
        }.take(MAX_REASONS)
        return ScoredRecommendation(
            recommendationId = "workout-${ex.id}-$nowMillis",
            itemId = ex.id,
            item = prescription,
            score = ScoreBreakdown(
                score,
                featureKeys.zip(x.toList()).filter { it.second != 0.0 || it.first in GENERAL }.toMap() +
                    (NEED to needZ)
            ),
            reasons = reasons,
            tags = listOf(ex.bodyPart, ex.target, ex.equipment).filter(String::isNotBlank).map { it.lowercase() }
        )
    }

    private fun levelOf(ex: Exercise): Int = when (model.facts[ex.id]?.level) {
        "beginner" -> 1
        "intermediate" -> 2
        "expert" -> 3
        else -> WorkoutRules.difficultyOf(ex)
    }

    private fun isCompound(ex: Exercise): Boolean = model.facts[ex.id]?.mechanic == "compound"

    private fun isLowerBody(ex: Exercise): Boolean =
        ex.bodyPart.lowercase().let { it == "upper legs" || it == "lower legs" }

    private fun rested(context: WorkoutRecommendationContext, bodyPart: String, nowMillis: Long): Boolean {
        val last = WorkoutRules.lastTrained(context, bodyPart) ?: return true
        return nowMillis - last >= RECOVERY_MILLIS
    }

    companion object {
        const val PAIR = "rx:pair"
        const val POP = "rx:pop"
        const val DONE = "rx:done"
        const val BIAS = "rx:bias"
        const val NEED = "rx:need"

        /** Strength of the training-need re-rank, chosen in ml/workouts/workout_need_eval.py. */
        const val NEED_WEIGHT = 0.5
        private val GENERAL = setOf(PAIR, POP, DONE, BIAS)

        /** ExerciseDB equipment values. */
        val EQUIPMENT = listOf(
            "assisted", "band", "barbell", "body weight", "bosu ball", "cable", "dumbbell",
            "elliptical machine", "ez barbell", "hammer", "kettlebell", "leverage machine",
            "medicine ball", "olympic barbell", "resistance band", "roller", "rope",
            "skierg machine", "sled machine", "smith machine", "stability ball",
            "stationary bike", "stepmill machine", "tire", "trap bar", "upper body ergometer",
            "weighted", "wheel roller"
        )

        /** ExerciseDB body parts. */
        val BODY_PARTS = listOf(
            "back", "cardio", "chest", "lower arms", "lower legs", "neck", "shoulders",
            "upper arms", "upper legs", "waist"
        )

        /** Same prior set-up as the simulated-user test (ml/workouts/simulate_users.py). */
        const val PRIOR_SCALE = 0.15
        // Reason: chosen on half of the real lifters and checked on the other half
        // (ml/results/workout_engine_eval.json); weaker priors and exploration lowered top-10 hits.
        private const val GENERAL_PRECISION = 10_000.0
        private const val ATTRIBUTE_PRECISION = 1_000.0
        const val EXPLORE_SCALE = 0.0
        private const val BIAS_PRECISION = 0.01

        /** Expected reward before any feedback: neutral, so a dismissal reads as below par. */
        const val BIAS_PRIOR = 0.5
        private const val FAVOURITE_PRIOR = 0.05

        private const val RECOVERY_MILLIS = 48 * 3_600_000L
        private const val MINUTES_PER_EXERCISE = 8
        private const val DEFAULT_COUNT = 4
        private const val MIN_COUNT = 3
        private const val MAX_COUNT = 6
        private const val MAX_PER_BODY_PART = 2
        private const val MAX_RESERVES = 12
        private const val MAX_REASONS = 3
        private const val PAIR_REASON = 0.15
        private const val STYLE_REASON = 0.03
    }
}
