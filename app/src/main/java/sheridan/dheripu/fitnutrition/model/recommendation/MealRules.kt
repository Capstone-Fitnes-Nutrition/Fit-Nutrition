package sheridan.dheripu.fitnutrition.model.recommendation

import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.Recipe
import java.time.Instant
import java.time.ZoneId

/** Meal filters and per-meal targets (BR1, BR2, BR3). */
internal object MealRules {
    private val restrictionTerms = mapOf(
        "dairy" to listOf("milk", "cheese", "butter", "cream", "yogurt"),
        "gluten" to listOf("wheat", "flour", "bread", "pasta", "barley", "rye", "noodle"),
        "nut" to listOf("almond", "walnut", "cashew", "pecan", "pistachio", "hazelnut"),
        "tree nut" to listOf("almond", "walnut", "cashew", "pecan", "pistachio", "hazelnut"),
        "shellfish" to listOf("shrimp", "prawn", "crab", "lobster"),
        // Reason: "grain" used to match only the literal word, so quinoa and rice bowls came
        // through a grain avoid on both engines. "oats" not "oat", which would block goat cheese.
        "grain" to listOf(
            "grain", "quinoa", "rice", "oats", "oatmeal", "wheat", "flour", "bread", "pasta",
            "noodle", "barley", "rye", "couscous", "bulgur", "millet", "buckwheat", "farro",
            "spelt", "polenta", "cornmeal", "tortilla", "cereal"
        )
    )

    /** BR2: no ingredients the user is allergic to or avoids. */
    val respectsRestrictions = MealFilter { context, recipe ->
        val text = (listOf(recipe.title) + recipe.extendedIngredients.map { it.name })
            .joinToString(" ")
            .lowercase()
        context.dietaryRestrictions.filter(String::isNotBlank).none { restriction ->
            val key = singular(restriction)
            (restrictionTerms[key] ?: listOf(key)).any { term -> text.contains(term) }
        }
    }

    /** BR2: must match the diet preference. Unknown preferences let everything through. */
    val matchesPreference = MealFilter { context, recipe ->
        val diets = recipe.diets.map { it.lowercase() }
        fun hasAny(vararg labels: String) = diets.any { diet -> labels.any { diet.contains(it) } }
        when (context.dietaryPreference.orEmpty().lowercase().replace("-", " ").trim()) {
            "vegan" -> hasAny("vegan")
            "vegetarian" -> hasAny("vegetarian", "vegan")
            "pescatarian" -> hasAny("pescatarian", "vegetarian", "vegan")
            "gluten free" -> hasAny("gluten free")
            else -> true
        }
    }

    /** Skip recipes with no calorie data since we can't portion them. */
    val hasNutrition = MealFilter { _, recipe ->
        (recipe.caloriesPerServing() ?: 0.0) > 0.0
    }

    val all = listOf(hasNutrition, matchesPreference, respectsRestrictions)

    /**
     * Maps the user's restrictions to Spoonacular's `intolerances` values so the API filters
     * too. Anything it doesn't know is still caught by [respectsRestrictions].
     */
    fun spoonacularIntolerances(restrictions: List<String>): List<String> = restrictions
        .filter(String::isNotBlank)
        .mapNotNull { intoleranceVocabulary[singular(it)] }
        .distinct()

    private val intoleranceVocabulary = mapOf(
        "dairy" to "Dairy", "milk" to "Dairy", "lactose" to "Dairy",
        "egg" to "Egg",
        "gluten" to "Gluten",
        "grain" to "Grain",
        "peanut" to "Peanut",
        "seafood" to "Seafood", "fish" to "Seafood",
        "sesame" to "Sesame",
        "shellfish" to "Shellfish",
        "soy" to "Soy", "soya" to "Soy",
        "sulfite" to "Sulfite", "sulphite" to "Sulfite",
        "tree nut" to "Tree Nut", "nut" to "Tree Nut",
        "wheat" to "Wheat"
    )

    /** Message saying how many recipes the diet rules removed. */
    fun dietaryLockMessage(context: MealRecommendationContext, blockedCount: Int): String {
        val reasons = buildList {
            context.dietaryPreference
                ?.takeIf { it.isNotBlank() && !it.equals(NO_PREFERENCE, ignoreCase = true) }
                ?.let { add("your $it preference") }
            context.dietaryRestrictions.filter(String::isNotBlank)
                .takeIf { it.isNotEmpty() }
                ?.let { add("what you avoid (${it.joinToString(", ")})") }
        }
        val noun = if (blockedCount == 1) "recipe" else "recipes"
        return if (reasons.isEmpty()) {
            val verb = if (blockedCount == 1) "was" else "were"
            "$blockedCount $noun had no calorie data and $verb skipped."
        } else {
            "$blockedCount $noun did not fit ${reasons.joinToString(" or ")}."
        }
    }

    const val NO_PREFERENCE = "No preference"

    /**
     * BR1: calorie and protein target for the next meal, from the profile or the goal.
     * Never more than the calories left for today.
     */
    fun targets(context: MealRecommendationContext, nowMillis: Long, zone: ZoneId): MealTargets {
        val goal = context.fitnessGoal.orEmpty().lowercase()
        val dailyCalories = context.dailyCalorieTarget ?: when {
            goal.contains("loss") -> 1800
            goal.contains("gain") -> 2600
            else -> 2200
        }
        val dailyProtein = context.dailyProteinTarget ?: when {
            goal.contains("gain") -> 150
            goal.contains("loss") -> 120
            else -> 90
        }
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val eatenToday = context.recentMeals
            .filter {
                Instant.ofEpochMilli(it.loggedAtEpochMillis).atZone(zone).toLocalDate() == today
            }
            .sumOf { it.calories }
        val perMeal = dailyCalories / MEALS_PER_DAY
        val remaining = dailyCalories - eatenToday
        return MealTargets(
            calories = if (remaining >= perMeal) perMeal else maxOf(remaining, MIN_MEAL_CALORIES),
            proteinGrams = dailyProtein.toDouble() / MEALS_PER_DAY,
            dailyProteinGrams = dailyProtein
        )
    }

    /** BR3: servings closest to the target, in steps of half a serving. */
    fun servingsFor(caloriesPerServing: Double, targetCalories: Int): Double {
        val halves = Math.round(targetCalories / caloriesPerServing * 2)
        return (halves / 2.0).coerceIn(MIN_SERVINGS, MAX_SERVINGS)
    }

    private const val MEALS_PER_DAY = 3
    private const val MIN_MEAL_CALORIES = 200
    private const val MIN_SERVINGS = 0.5
    private const val MAX_SERVINGS = 2.0
}

private typealias MealFilter = CandidateFilter<MealRecommendationContext, Recipe>

internal data class MealTargets(
    val calories: Int,
    val proteinGrams: Double,
    val dailyProteinGrams: Int
)

internal fun Recipe.caloriesPerServing(): Double? = nutrientAmount("calories")

internal fun Recipe.nutrientAmount(name: String): Double? =
    nutrition?.nutrients?.firstOrNull { it.name.equals(name, ignoreCase = true) }?.amount
