package sheridan.dheripu.fitnutrition.model.recommendation.research

import kotlin.math.roundToInt

/** A drop in one nutrient per 100 g, e.g. sat fat 40% lower. */
data class NutrientDrop(val label: String, val percent: Int)

/**
 * A similar but healthier recipe to offer next to a pick, and what it saves.
 * [likeDrop] is how much less similar it is than the pick's closest neighbour (0 = as close).
 */
data class HealthierSwap(
    val recipe: CatalogueRecipe,
    val fsaPointsSaved: Int,
    val likeDrop: Double,
    val drops: List<NutrientDrop>
) {
    /** "Similar, healthier: −78% sat fat, −44% sugar, −65% salt". */
    val line: String
        get() = if (drops.isEmpty()) {
            "Similar, healthier: $fsaPointsSaved fewer FSA points"
        } else {
            "Similar, healthier: " + drops.joinToString(", ") { "−${it.percent}% ${it.label}" }
        }
}

/**
 * The healthier swap rule (after Trattner & Elsweiler 2017): among the pick's [SIMILARITY_FLOOR_K]
 * most similar item-kNN neighbours that are real meals, the one with the fewest UK FSA points,
 * at least [MIN_FSA_GAIN] point fewer than the pick; ties go to the more similar recipe.
 *
 * [SIMILARITY_FLOOR_K] = 5 was picked by the pre-set rule in ml/results/rules_preregistration.md
 * §2 (largest k whose median like drop over the 2,000 most popular meals is at most 25%), see
 * ml/results/meal_swap_eval.json: median like drop .149, a swap for 72.8% of those meals.
 */
object HealthierSwaps {
    const val SIMILARITY_FLOOR_K = 5
    const val MIN_FSA_GAIN = 1

    /** Salt in grams per milligram of sodium (salt = sodium × 2.5). */
    private const val SALT_PER_SODIUM_MG = 2.5 / 1000.0

    fun find(
        pick: CatalogueRecipe,
        neighbours: List<Pair<CatalogueRecipe, Float>>,
        isMeal: (CatalogueRecipe) -> Boolean
    ): HealthierSwap? {
        val own = pick.fsaPoints ?: return null
        val sorted = neighbours.sortedByDescending { it.second }
        val closest = sorted.firstOrNull()?.second?.takeIf { it > 0f } ?: return null
        val best = sorted.take(SIMILARITY_FLOOR_K)
            .filter { (r, _) -> isMeal(r) && r.fsaPoints != null && r.fsaPoints <= own - MIN_FSA_GAIN }
            .minWithOrNull(compareBy<Pair<CatalogueRecipe, Float>> { it.first.fsaPoints }.thenByDescending { it.second })
            ?: return null
        val swap = best.first
        return HealthierSwap(
            recipe = swap,
            fsaPointsSaved = own - (swap.fsaPoints ?: own),
            likeDrop = 1.0 - best.second / closest,
            drops = drops(pick, swap)
        )
    }

    /** Sat fat, sugar and salt per 100 g that are lower in [to], biggest drop first. */
    fun drops(from: CatalogueRecipe, to: CatalogueRecipe): List<NutrientDrop> = listOfNotNull(
        drop("sat fat", per100(from, from.satFat), per100(to, to.satFat)),
        drop("sugar", per100(from, from.sugar), per100(to, to.sugar)),
        drop("salt", per100(from, from.sodiumMg?.times(SALT_PER_SODIUM_MG)), per100(to, to.sodiumMg?.times(SALT_PER_SODIUM_MG)))
    ).sortedByDescending { it.percent }

    private fun per100(r: CatalogueRecipe, perServing: Double?): Double? {
        val grams = r.servingGrams?.takeIf { it > 0.0 } ?: return null
        return perServing?.let { it * 100.0 / grams }
    }

    private fun drop(label: String, from: Double?, to: Double?): NutrientDrop? {
        if (from == null || to == null || from <= 0.0) return null
        val percent = ((from - to) / from * 100.0).roundToInt()
        return if (percent >= 1) NutrientDrop(label, percent) else null
    }
}
