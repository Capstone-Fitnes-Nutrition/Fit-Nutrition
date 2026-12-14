package sheridan.dheripu.fitnutrition.model.recommendation.research

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import sheridan.dheripu.fitnutrition.model.Ingredient
import sheridan.dheripu.fitnutrition.model.Nutrient
import sheridan.dheripu.fitnutrition.model.Nutrition
import sheridan.dheripu.fitnutrition.model.Recipe
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One recipe of the offline catalogue (assets/recsys/recipes.json.gzip), from HUMMUS
 * (Bölz et al., RecSys 2023), a re-crawl of Food.com (Majumder et al. 2019).
 * Nutrition is per serving. [fsaPoints] is the UK FSA traffic-light total (4 best, 12 worst).
 */
data class CatalogueRecipe(
    val id: Int,
    val title: String,
    val minutes: Double?,
    val servings: Double?,
    val ingredients: List<String>,
    val steps: List<String>,
    val kcal: Double?,
    val protein: Double?,
    val carbs: Double?,
    val fat: Double?,
    val satFat: Double?,
    val sugar: Double?,
    val sodiumMg: Double?,
    val fiber: Double?,
    val servingGrams: Double?,
    val fsaPoints: Int?,
    val whoScore: Double?,
    val nutriScore: Double?,
    val logPop: Double,
    val attrs: IntArray,
    val url: String
) {
    override fun equals(other: Any?): Boolean = other is CatalogueRecipe && other.id == id
    override fun hashCode(): Int = id
}

/** Flavour attributes (Food.com tags and ingredients) and how common each is among liked recipes. */
data class FlavourVocab(
    val keys: List<String>,
    val kinds: List<String>,
    val labels: List<String>,
    val baseRates: DoubleArray
) {
    val size: Int get() = keys.size
    private val indexByKey = keys.withIndex().associate { (i, k) -> k to i }
    fun indexOf(key: String): Int? = indexByKey[key]
}

/** Weights and scaling exported by ml/meals/export_assets.py. */
data class MealModel(
    val weights: Map<String, Double>,
    val logPopMean: Double,
    val logPopStd: Double,
    val fsaMean: Double,
    val fsaStd: Double,
    val quizWeight: Double,
    val profileSmoothing: Double,
    val dislikePenalty: Double
) {
    fun weight(name: String): Double = weights[name] ?: 0.0
}

/**
 * Item-item neighbours (assets/recsys/recipe_neighbours.bin): item-based collaborative
 * filtering after Sarwar et al. 2001, cosine with shrinkage, top 30 per recipe.
 * Format: "NBR1", uint32 count, uint32 maxK, then per recipe uint16 n and n × (uint32, float32).
 */
class NeighbourTable(
    private val offsets: IntArray,
    private val indices: IntArray,
    private val weights: FloatArray
) {
    val size: Int get() = offsets.size - 1

    inline fun forEach(item: Int, action: (neighbour: Int, weight: Float) -> Unit) {
        for (k in start(item) until end(item)) action(neighbourAt(k), weightAt(k))
    }

    fun neighbours(item: Int): List<Pair<Int, Float>> =
        (start(item) until end(item)).map { neighbourAt(it) to weightAt(it) }

    @PublishedApi internal fun start(item: Int) = offsets[item]
    @PublishedApi internal fun end(item: Int) = offsets[item + 1]
    @PublishedApi internal fun neighbourAt(k: Int) = indices[k]
    @PublishedApi internal fun weightAt(k: Int) = weights[k]

    companion object {
        fun parse(bytes: ByteArray): NeighbourTable {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { buffer.get(it) }
            require(String(magic, Charsets.US_ASCII) == "NBR1") { "Not a neighbour table" }
            val count = buffer.int
            buffer.int // maxK, informational
            val offsets = IntArray(count + 1)
            val idx = ArrayList<Int>(count * 24)
            val w = ArrayList<Float>(count * 24)
            for (i in 0 until count) {
                val n = buffer.short.toInt() and 0xFFFF
                offsets[i] = idx.size
                repeat(n) {
                    idx += buffer.int
                    w += buffer.float
                }
            }
            offsets[count] = idx.size
            return NeighbourTable(offsets, idx.toIntArray(), w.toFloatArray())
        }
    }
}

/** Everything the research meal engine reads, loaded once from the app's assets. */
class MealCatalogue(
    val recipes: List<CatalogueRecipe>,
    val neighbours: NeighbourTable,
    val vocab: FlavourVocab,
    val model: MealModel
) {
    private val indexById: Map<Int, Int> = recipes.withIndex().associate { (i, r) -> r.id to i }

    /** Catalogue position of a Food.com recipe id. */
    fun indexOf(recipeId: Int): Int? = indexById[recipeId]

    /**
     * Catalogue position of an app recipe id. Catalogue recipes carry their Food.com id
     * negated in the app ([toRecipe]) so they can never collide with a Spoonacular id.
     */
    fun indexOfAppId(appId: Int): Int? = if (appId < 0) indexById[-appId] else null

    fun byAppId(appId: Int): CatalogueRecipe? = indexOfAppId(appId)?.let(recipes::get)

    /** Recipes as the app's [Recipe], built once, in catalogue order. */
    val asRecipes: List<Recipe> by lazy { recipes.map { toRecipe(it) } }

    /** Tag keys of a recipe, e.g. "tag:indian". */
    fun tagsOf(recipe: CatalogueRecipe): List<String> =
        recipe.attrs.map { vocab.keys[it] }.filter { it.startsWith("tag:") }

    /** True unless the recipe is tagged as a dessert, drink, sauce or bread. */
    fun isMeal(recipe: CatalogueRecipe): Boolean =
        tagsOf(recipe).none { it.removePrefix("tag:") in NOT_A_MEAL_TAGS }

    /** The healthier swap for a catalogue recipe ([HealthierSwaps]), or null when none qualifies. */
    fun healthierSwap(appId: Int): HealthierSwap? {
        val index = indexOfAppId(appId) ?: return null
        return healthierSwapAt(index)
    }

    /** [allowed] narrows the swap further, e.g. to the user's diet. */
    fun healthierSwapAt(index: Int, allowed: (CatalogueRecipe) -> Boolean = { true }): HealthierSwap? =
        HealthierSwaps.find(
            recipes[index],
            neighbours.neighbours(index).map { (j, w) -> recipes[j] to w }
        ) { isMeal(it) && allowed(it) }

    /** Converts a catalogue recipe to the app's [Recipe], so existing screens can show it. */
    fun toRecipe(r: CatalogueRecipe): Recipe {
        val tags = tagsOf(r).map { it.removePrefix("tag:") }.toSet()
        val diets = buildList {
            if ("vegan" in tags) add("vegan")
            if ("vegan" in tags || "vegetarian" in tags) add("vegetarian")
            val meat = tags.any { it in MEAT_TAGS }
            val seafood = tags.any { it in SEAFOOD_TAGS }
            if (!meat && (seafood || "vegetarian" in tags || "vegan" in tags)) add("pescatarian")
            if ("gluten-free" in tags) add("gluten free")
        }
        val dishTypes = DISH_TYPES.filterKeys { it in tags }.values.toList()
        val lights = FsaTrafficLights.of(r)
        return Recipe(
            id = appIdOf(r),
            title = r.title,
            image = "",
            readyInMinutes = r.minutes?.toInt() ?: 0,
            servings = r.servings?.toInt()?.coerceAtLeast(1) ?: 1,
            sourceUrl = r.url,
            summary = buildString {
                append("From Food.com (HUMMUS dataset).")
                lights?.let { append(" UK FSA traffic lights per 100 g: ${it.describe()}.") }
            },
            extendedIngredients = r.ingredients.mapIndexed { i, text ->
                Ingredient(id = i, name = text, amount = 0.0, unit = "", image = null)
            },
            nutrition = Nutrition(
                listOfNotNull(
                    r.kcal?.let { Nutrient("Calories", it, "kcal") },
                    r.protein?.let { Nutrient("Protein", it, "g") },
                    r.carbs?.let { Nutrient("Carbohydrates", it, "g") },
                    r.fat?.let { Nutrient("Fat", it, "g") },
                    r.satFat?.let { Nutrient("Saturated Fat", it, "g") },
                    r.sugar?.let { Nutrient("Sugar", it, "g") },
                    r.sodiumMg?.let { Nutrient("Sodium", it, "mg") },
                    r.fiber?.let { Nutrient("Fiber", it, "g") }
                )
            ),
            diets = diets,
            dishTypes = dishTypes
        )
    }

    companion object {
        /** The id a catalogue recipe has in the app: its Food.com id, negated. */
        fun appIdOf(r: CatalogueRecipe): Int = -r.id

        private val MEAT_TAGS = setOf(
            "meat", "poultry", "chicken", "beef", "pork", "turkey", "chicken-breasts",
            "ground-beef", "pork-sausage"
        )
        private val SEAFOOD_TAGS = setOf(
            "seafood", "fish", "shellfish", "saltwater-fish", "shrimp", "salmon"
        )
        private val DISH_TYPES = linkedMapOf(
            "main-dish" to "main course", "breakfast" to "breakfast", "brunch" to "brunch",
            "lunch" to "lunch", "salads" to "salad", "soups-stews" to "soup",
            "side-dishes" to "side dish", "appetizers" to "appetizer", "snacks" to "snack",
            "sandwiches" to "sandwich", "one-dish-meal" to "one-dish meal"
        )

        /** Tags that are not a meal (sweets, drinks, sauces); left out of meal suggestions. */
        val NOT_A_MEAL_TAGS = setOf(
            "desserts", "cookies-and-brownies", "condiments-etc", "beverages", "cakes",
            "sauces", "dips", "cocktails", "salad-dressings", "candy", "spreads",
            "savory-sauces", "frozen-desserts", "puddings-and-mousses", "bar-cookies",
            "drop-cookies", "muffins", "breads", "quick-breads", "yeast", "pies-and-tarts", "pies"
        )

        private val gson = Gson()

        fun parseRecipes(reader: Reader): List<CatalogueRecipe> {
            val type = object : TypeToken<List<RecipeDto>>() {}.type
            val raw: List<RecipeDto> = gson.fromJson(reader, type)
            return raw.map { it.toModel() }
        }

        fun parseVocab(reader: Reader): FlavourVocab {
            val dto = gson.fromJson(reader, VocabDto::class.java)
            val attrs = dto.attributes.orEmpty()
            return FlavourVocab(
                keys = attrs.map { it.key.orEmpty() },
                kinds = attrs.map { it.kind.orEmpty() },
                labels = attrs.map { it.label.orEmpty() },
                baseRates = dto.baseRates.orEmpty().toDoubleArray()
            )
        }

        fun parseModel(reader: Reader): MealModel {
            val dto = gson.fromJson(reader, MealModelDto::class.java)
            val s = dto.scaling ?: ScalingDto()
            return MealModel(
                weights = dto.weights.orEmpty(),
                logPopMean = s.logPopMean ?: 0.0,
                logPopStd = s.logPopStd?.takeIf { it > 0 } ?: 1.0,
                fsaMean = s.fsaMean ?: 8.0,
                fsaStd = s.fsaStd?.takeIf { it > 0 } ?: 1.0,
                quizWeight = dto.quizWeight ?: 0.0,
                profileSmoothing = dto.profileSmoothing ?: 5.0,
                dislikePenalty = dto.dislikePenalty ?: 0.5
            )
        }
    }

    private class RecipeDto(
        val id: Int? = null, val title: String? = null, val minutes: Double? = null,
        val servings: Double? = null, val ingredients: List<String>? = null,
        val steps: List<String>? = null, val kcal: Double? = null, val protein: Double? = null,
        val carbs: Double? = null, val fat: Double? = null, val satFat: Double? = null,
        val sugar: Double? = null, val sodiumMg: Double? = null, val fiber: Double? = null,
        val servingGrams: Double? = null, val fsaPoints: Int? = null, val whoScore: Double? = null,
        val nutriScore: Double? = null, val logPop: Double? = null, val attrs: List<Int>? = null,
        val url: String? = null
    ) {
        fun toModel() = CatalogueRecipe(
            id = id ?: 0, title = title.orEmpty(), minutes = minutes, servings = servings,
            ingredients = ingredients.orEmpty(), steps = steps.orEmpty(), kcal = kcal,
            protein = protein, carbs = carbs, fat = fat, satFat = satFat, sugar = sugar,
            sodiumMg = sodiumMg, fiber = fiber, servingGrams = servingGrams, fsaPoints = fsaPoints,
            whoScore = whoScore, nutriScore = nutriScore, logPop = logPop ?: 0.0,
            attrs = attrs.orEmpty().toIntArray(), url = url.orEmpty()
        )
    }

    private class AttributeDto(val key: String? = null, val kind: String? = null, val label: String? = null)
    private class VocabDto(val attributes: List<AttributeDto>? = null, val baseRates: List<Double>? = null)
    private class ScalingDto(
        val logPopMean: Double? = null, val logPopStd: Double? = null,
        val fsaMean: Double? = null, val fsaStd: Double? = null
    )
    private class MealModelDto(
        val weights: Map<String, Double>? = null, val scaling: ScalingDto? = null,
        val quizWeight: Double? = null, val profileSmoothing: Double? = null,
        val dislikePenalty: Double? = null
    )
}
