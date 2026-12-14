package sheridan.dheripu.fitnutrition.model.recommendation.research

import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.Recipe
import sheridan.dheripu.fitnutrition.model.RecommendationResponse
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.MealPick
import sheridan.dheripu.fitnutrition.model.recommendation.MealRules
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationEngine
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.ScoreBreakdown
import sheridan.dheripu.fitnutrition.model.recommendation.ScoredRecommendation
import sheridan.dheripu.fitnutrition.model.recommendation.SwapSuggestion
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import sheridan.dheripu.fitnutrition.model.recommendation.caloriesPerServing
import sheridan.dheripu.fitnutrition.model.recommendation.nutrientAmount
import sheridan.dheripu.fitnutrition.model.recommendation.pickVaried
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The trained meal recommender ("research engine").
 *
 * 1. Hard filters: diet preference and restrictions (existing rules), not a dessert/drink/sauce,
 *    not eaten in the last two days, and not over twice the calories left for this meal.
 * 2. Four features per recipe, the same as in ml/meals/train.py:
 *    - knn: item-based collaborative filtering (Sarwar et al. 2001) from the recipes the user
 *      liked, minus half for the ones they turned down
 *    - profile: the readable flavour profile (Pazzani & Billsus 2007)
 *    - log_pop: how many Food.com users liked it
 *    - health: minus the FSA traffic-light points (Trattner & Elsweiler 2017)
 * 3. Score = weights · features. The weights start at the values tuned on HUMMUS
 *    (validation NDCG@10) and are personalised per user by Bayesian linear regression
 *    (Liao et al. 2020), replayed from the user's likes and skips. Exploration is off
 *    ([EXPLORE_SCALE]), so the learner uses its best estimate and moves slowly from the
 *    trained model.
 * 4. Each pick carries a healthier swap when one exists ([HealthierSwaps]).
 */
class MealEngineV2(
    private val catalogue: MealCatalogue,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val exploreScale: Double = EXPLORE_SCALE,
    private val randomFor: (Long) -> Random = { Random(it) }
) : RecommendationEngine<MealRecommendationContext, Recipe, MealPick> {

    private val model = catalogue.model
    private val notMeal: BooleanArray = BooleanArray(catalogue.recipes.size) { i ->
        catalogue.tagsOf(catalogue.recipes[i]).any { it.removePrefix("tag:") in MealCatalogue.NOT_A_MEAL_TAGS }
    }

    /** The population model as a learner prior (see [FEATURES] for the order). */
    fun prior(): BayesianLinearLearner = BayesianLinearLearner.fromPrior(
        priorMean = doubleArrayOf(
            model.weight("knn") * PRIOR_SCALE,
            model.weight("profile") * PRIOR_SCALE,
            model.weight("log_pop") * PRIOR_SCALE,
            model.weight("health") * PRIOR_SCALE,
            WorkoutEngineV2.BIAS_PRIOR
        ),
        priorPrecision = doubleArrayOf(
            PRIOR_PRECISION, PRIOR_PRECISION * 4 / 25, PRIOR_PRECISION, PRIOR_PRECISION, 0.01
        )
    )

    /** The user's flavour profile, from what they liked, turned down and said in the quiz. */
    fun profileFor(context: MealRecommendationContext, preferences: UserPreferenceProfile): FlavourProfile {
        val (liked, disliked) = reactions(context, preferences)
        return FlavourProfile.build(
            catalogue.vocab,
            liked.map { catalogue.recipes[it].attrs },
            disliked.map { catalogue.recipes[it].attrs },
            context.likedFlavours.mapNotNull(catalogue.vocab::indexOf),
            context.dislikedFlavours.mapNotNull(catalogue.vocab::indexOf),
            model.profileSmoothing,
            model.dislikePenalty
        )
    }

    override fun recommend(
        context: MealRecommendationContext,
        candidates: List<Recipe>,
        preferences: UserPreferenceProfile,
        nowMillis: Long
    ): RecommendationResponse<ScoredRecommendation<MealPick>> {
        val targets = MealRules.targets(context, nowMillis, zone)
        val pool = (candidates.ifEmpty { catalogue.asRecipes })
            .distinctBy { it.id }
            .mapNotNull { recipe -> catalogue.indexOfAppId(recipe.id)?.let { it to recipe } }
            .filter { (i, _) -> !notMeal[i] }
        val offered = pool.filterNot { (_, r) -> r.id.toString() in preferences.dismissedItemIds }
        val recentlyEaten = context.recentMeals
            .filter { nowMillis - it.loggedAtEpochMillis < RECENT_MILLIS && it.recipeId != 0 }
            .map { it.recipeId }.toSet()
        val dietOk = offered.filter { (_, r) -> MealRules.all.all { it.keep(context, r) } }
        val eligible = dietOk.filter { (_, r) ->
            r.id !in recentlyEaten &&
                (r.caloriesPerServing() ?: 0.0) <= targets.calories * CALORIE_HEADROOM
        }
        val advisory = (offered.size - dietOk.size).takeIf { it > 0 && dietOk.size < offered.size / 2 }
            ?.let { MealRules.dietaryLockMessage(context, it) }
        if (eligible.isEmpty()) {
            return RecommendationResponse(
                recommendations = emptyList(),
                rationale = when {
                    pool.isEmpty() -> "The recipe catalogue is not loaded. Try again."
                    offered.isEmpty() -> "You've turned down everything for now. Try again in a few minutes."
                    else -> advisory ?: "No recipes matched your dietary needs and calorie target."
                }
            )
        }

        // --- features ---
        val (liked, disliked) = reactions(context, preferences)
        val n = catalogue.recipes.size
        val knnRaw = DoubleArray(n)
        val bestSource = IntArray(n) { -1 }
        val bestWeight = FloatArray(n)
        liked.forEach { l ->
            catalogue.neighbours.forEach(l) { j, w ->
                knnRaw[j] += w.toDouble()
                if (w > bestWeight[j]) { bestWeight[j] = w; bestSource[j] = l }
            }
        }
        disliked.forEach { d ->
            catalogue.neighbours.forEach(d) { j, w -> knnRaw[j] -= model.dislikePenalty * w }
        }
        val profile = profileFor(context, preferences)
        val idx = eligible.map { it.first }
        val knn = zScores(idx.map { ln(1.0 + max(0.0, knnRaw[it])) })
        val prof = zScores(idx.map { profile.score(catalogue.recipes[it].attrs) })
        val learner = LearnerReplay.replay(
            prior(), FEATURES, RecommendationType.MEAL,
            preferences.events.filter { it.createdAt > context.tasteResetAt }
        )
        val w = learner.sample(randomFor(nowMillis), exploreScale)

        val scored = eligible.mapIndexed { k, (i, recipe) ->
            val r = catalogue.recipes[i]
            val x = doubleArrayOf(
                knn[k], prof[k],
                (r.logPop - model.logPopMean) / model.logPopStd,
                -((r.fsaPoints?.toDouble() ?: model.fsaMean) - model.fsaMean) / model.fsaStd,
                1.0
            )
            Candidate(i, recipe, x, x.indices.sumOf { w[it] * x[it] })
        }.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.recipe.id })
            .take(TOP_CANDIDATES)

        // The swap must pass the same diet rules as the pick.
        val swapAllowed: (CatalogueRecipe) -> Boolean = { r ->
            MealRules.all.all { rule -> rule.keep(context, catalogue.toRecipe(r)) }
        }
        val ranked = scored.map { c -> c.toRecommendation(targets.calories, profile, bestSource, swapAllowed, nowMillis) }
        val picks = pickVaried(ranked, MAX_RESULTS, maxPerGroup = 2) {
            it.item.recipe.dishTypes.firstOrNull() ?: "untyped-${it.itemId}"
        }
        return RecommendationResponse(
            recommendations = picks,
            rationale = "Ranked ${eligible.size} Food.com recipes with the trained model.",
            advisory = advisory,
            reserves = (ranked - picks.toSet()).take(MAX_RESERVES)
        )
    }

    private class Candidate(val index: Int, val recipe: Recipe, val x: DoubleArray, val score: Double)

    private fun Candidate.toRecommendation(
        targetCalories: Int,
        profile: FlavourProfile,
        bestSource: IntArray,
        swapAllowed: (CatalogueRecipe) -> Boolean,
        nowMillis: Long
    ): ScoredRecommendation<MealPick> {
        val r = catalogue.recipes[index]
        val perServing = recipe.caloriesPerServing() ?: 0.0
        val servings = MealRules.servingsFor(perServing, targetCalories)
        val pick = MealPick(
            recipe = recipe,
            servings = servings,
            calories = (perServing * servings).toInt(),
            proteinGrams = (recipe.nutrientAmount("protein") ?: 0.0) * servings,
            carbohydratesGrams = (recipe.nutrientAmount("carbohydrates") ?: 0.0) * servings,
            fatGrams = (recipe.nutrientAmount("fat") ?: 0.0) * servings,
            swap = catalogue.healthierSwapAt(index, swapAllowed)?.let {
                SwapSuggestion(-it.recipe.id, it.recipe.title, it.line)
            }
        )
        val reasons = buildList {
            bestSource[index].takeIf { it >= 0 && x[0] > 0.5 }?.let {
                add("Similar to ${catalogue.recipes[it].title.shorten()} you liked")
            }
            if (!profile.isEmpty) profile.strongestLike(r.attrs)?.let {
                add("Matches your taste for ${catalogue.vocab.labels[it].lowercase()}")
            }
            FsaTrafficLights.of(r)?.takeIf { it.points <= HEALTHY_FSA_POINTS }?.let {
                add("FSA lights: ${it.describe()}")
            }
            if (abs(pick.calories - targetCalories) <= targetCalories * 0.2) add("Near your $targetCalories kcal target")
            // EU Reg. 1924/2006: "high protein" needs at least 20% of the energy from protein.
            // A user's own low protein target must not turn a side dish into "high protein".
            if (pick.calories > 0 && pick.proteinGrams * KCAL_PER_G_PROTEIN >= pick.calories * HIGH_PROTEIN_SHARE) {
                add("High in protein")
            }
            if (x[2] > 1.0) add("Popular on Food.com")
        }.take(MAX_REASONS)
        return ScoredRecommendation(
            recommendationId = "meal-${recipe.id}-$nowMillis",
            itemId = recipe.id.toString(),
            item = pick,
            score = ScoreBreakdown(score, FEATURES.zip(x.toList()).toMap()),
            reasons = reasons,
            tags = catalogue.tagsOf(r).map { it.removePrefix("tag:") }
        )
    }

    /** Liked and disliked catalogue indices, from meal logs and explicit feedback. */
    private fun reactions(
        context: MealRecommendationContext,
        preferences: UserPreferenceProfile
    ): Pair<List<Int>, List<Int>> {
        val mealEvents = preferences.events.filter {
            it.type == RecommendationType.MEAL && it.createdAt > context.tasteResetAt
        }
        val lastRestore = mealEvents.filter { it.action == FeedbackAction.RESTORED }
            .groupBy { it.itemId }.mapValues { (_, l) -> l.maxOf { it.createdAt } }
        val liked = (context.recentMeals.filter { it.loggedAtEpochMillis > context.tasteResetAt }.map { it.recipeId } +
            mealEvents.filter { it.action == FeedbackAction.ACCEPTED || it.action == FeedbackAction.COMPLETED }
                .mapNotNull { it.itemId.toIntOrNull() })
            .mapNotNull(catalogue::indexOfAppId).distinct()
        val disliked = mealEvents
            .filter { it.action == FeedbackAction.DISMISSED && (lastRestore[it.itemId] ?: Long.MIN_VALUE) < it.createdAt }
            .mapNotNull { it.itemId.toIntOrNull() }
            .mapNotNull(catalogue::indexOfAppId).distinct()
            .filterNot { it in liked }
        return liked to disliked
    }

    private fun String.shorten(): String = if (length <= 28) this else take(26).trimEnd() + "…"

    companion object {
        /** Learner feature order; also the keys stored in each suggestion's score snapshot. */
        val FEATURES = listOf("rx:knn", "rx:profile", "rx:pop", "rx:health", "rx:bias")

        private const val KCAL_PER_G_PROTEIN = 4.0
        private const val HIGH_PROTEIN_SHARE = 0.20

        /**
         * Offline weights rank; the learner predicts a 0..1 reward. This rescales the prior to
         * that range (same factor as the simulated-user test, ml/workouts/simulate_users.py).
         */
        const val PRIOR_SCALE = 0.15

        /**
         * How firmly the learner holds the trained weights. Tuned on 4,000 HUMMUS validation
         * users by a pre-set rule (ml/results/rules_preregistration.md §5): the largest of
         * 1 … 10,000 within one standard error of the best. 10,000 won outright; the earlier 25
         * halved held-out HR@10 (.0103 vs .0221). On test, 10,000 ties the trained model alone
         * (.0216 vs .0221). ml/results/meal_learner_tuning.json.
         */
        const val PRIOR_PRECISION = 10_000.0

        /**
         * No Thompson-sampling exploration. Tuned on HUMMUS validation users by the same pre-set
         * rule: exploration 0.1 and 0.3 did not beat 0 (NDCG@10 .01444 / .01438 vs .01459,
         * ml/results/meal_learner_tuning.json), as in the workout replay (.640 → .417,
         * workout_engine_eval.json).
         */
        const val EXPLORE_SCALE = 0.0
        private const val CALORIE_HEADROOM = 2
        private const val RECENT_MILLIS = 2 * 86_400_000L
        private const val TOP_CANDIDATES = 60
        private const val MAX_RESULTS = 3
        private const val MAX_RESERVES = 12
        private const val MAX_REASONS = 3
        private const val HEALTHY_FSA_POINTS = 6

        internal fun zScores(values: List<Double>): DoubleArray {
            if (values.isEmpty()) return DoubleArray(0)
            val mean = values.average()
            val sd = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
            return DoubleArray(values.size) { if (sd < 1e-9) 0.0 else (values[it] - mean) / sd }
        }
    }
}
