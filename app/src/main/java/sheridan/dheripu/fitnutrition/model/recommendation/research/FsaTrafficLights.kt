package sheridan.dheripu.fitnutrition.model.recommendation.research

/** One traffic light colour of the UK front-of-pack label. */
enum class Light(val points: Int) { GREEN(1), AMBER(2), RED(3) }

/**
 * UK FSA front-of-pack traffic lights for fat, saturates, sugars and salt, per 100 g, using the
 * thresholds in DH/FSA (2016) "Guide to creating a front of pack (FoP) nutrition label for
 * pre-packed products sold through retail outlets". A portion over 100 g also turns red when
 * it passes the per-portion red limits. The total of 1/2/3 points per light (4 best .. 12
 * worst) is the FSA score used by Trattner & Elsweiler (2017).
 */
data class FsaTrafficLights(val fat: Light, val saturates: Light, val sugars: Light, val salt: Light) {
    val points: Int get() = fat.points + saturates.points + sugars.points + salt.points
    val all: List<Light> get() = listOf(fat, saturates, sugars, salt)

    /** e.g. "2 green, 1 amber, 1 red". */
    fun describe(): String = Light.values()
        .map { light -> light to all.count { it == light } }
        .filter { it.second > 0 }
        .joinToString(", ") { (light, n) -> "$n ${light.name.lowercase()}" }

    companion object {
        /** Grams of salt per milligram of sodium: salt = sodium × 2.5. */
        private const val SALT_PER_SODIUM_MG = 2.5 / 1000.0

        /**
         * Lights for a serving of [servingGrams] g with the given nutrients per serving.
         * Null when the serving weight is unknown.
         */
        fun of(
            servingGrams: Double?,
            fatG: Double?,
            satFatG: Double?,
            sugarG: Double?,
            sodiumMg: Double?
        ): FsaTrafficLights? {
            if (servingGrams == null || servingGrams <= 0.0) return null
            val per100 = 100.0 / servingGrams
            val big = servingGrams > 100.0
            fun light(perServing: Double?, green: Double, red: Double, portionRed: Double): Light {
                // Unknown nutrient counts as amber, as in ml/meals/prepare.py.
                val amount = perServing ?: return Light.AMBER
                val per100g = amount * per100
                return when {
                    per100g > red || (big && amount > portionRed) -> Light.RED
                    per100g <= green -> Light.GREEN
                    else -> Light.AMBER
                }
            }
            return FsaTrafficLights(
                fat = light(fatG, green = 3.0, red = 17.5, portionRed = 21.0),
                saturates = light(satFatG, green = 1.5, red = 5.0, portionRed = 6.0),
                sugars = light(sugarG, green = 5.0, red = 22.5, portionRed = 27.0),
                salt = light(sodiumMg?.times(SALT_PER_SODIUM_MG), green = 0.3, red = 1.5, portionRed = 1.8)
            )
        }

        fun of(recipe: CatalogueRecipe): FsaTrafficLights? =
            of(recipe.servingGrams, recipe.fat, recipe.satFat, recipe.sugar, recipe.sodiumMg)
    }
}
