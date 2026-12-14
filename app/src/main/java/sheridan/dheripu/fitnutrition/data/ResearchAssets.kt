package sheridan.dheripu.fitnutrition.data

import android.content.Context
import android.util.Log
import sheridan.dheripu.fitnutrition.BuildConfig
import sheridan.dheripu.fitnutrition.model.recommendation.research.MealCatalogue
import sheridan.dheripu.fitnutrition.model.recommendation.research.MealEngineV2
import sheridan.dheripu.fitnutrition.model.recommendation.research.NeighbourTable
import sheridan.dheripu.fitnutrition.model.recommendation.research.WorkoutEngineV2
import sheridan.dheripu.fitnutrition.model.recommendation.research.WorkoutModel
import java.util.zip.GZIPInputStream

/**
 * The trained recommender files in assets/recsys/, loaded once on first use.
 *
 * Loading the 25K-recipe catalogue takes a second or two, so callers must touch [meals] and
 * [workouts] off the main thread. Both are null when the research engine is switched off
 * (USE_RESEARCH_ENGINE=false in local.properties), when [init] was never called (unit tests),
 * or when a file fails to load; the app then falls back to the rule-based engines.
 */
object ResearchAssets {
    private const val TAG = "ResearchAssets"
    private const val DIR = "recsys"

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val enabled: Boolean get() = BuildConfig.USE_RESEARCH_ENGINE && appContext != null

    val meals: MealCatalogue? by lazy {
        load("meal catalogue") { context ->
            val assets = context.assets
            MealCatalogue(
                GZIPInputStream(assets.open("$DIR/recipes.json.gzip")).reader().use(MealCatalogue::parseRecipes),
                NeighbourTable.parse(assets.open("$DIR/recipe_neighbours.bin").use { it.readBytes() }),
                assets.open("$DIR/flavour_vocab.json").reader().use(MealCatalogue::parseVocab),
                assets.open("$DIR/meal_model.json").reader().use(MealCatalogue::parseModel)
            )
        }
    }

    val workouts: WorkoutModel? by lazy {
        load("workout model") { context ->
            context.assets.open("$DIR/workout_model.json").reader().use { model ->
                context.assets.open("$DIR/exercise_attributes.json").reader().use { attributes ->
                    WorkoutModel.parse(model, attributes)
                }
            }
        }
    }

    val mealEngine: MealEngineV2? by lazy { meals?.let { MealEngineV2(it) } }
    private val strictWorkoutEngine: WorkoutEngineV2? by lazy {
        workouts?.let { WorkoutEngineV2(it, enforceSessionShape = true) }
    }
    private val looseWorkoutEngine: WorkoutEngineV2? by lazy {
        workouts?.let { WorkoutEngineV2(it, enforceSessionShape = false) }
    }

    /** The workout engine with or without the strict split rules (Profile switch). */
    fun workoutEngine(strictSplit: Boolean): WorkoutEngineV2? =
        if (strictSplit) strictWorkoutEngine else looseWorkoutEngine

    private fun <T> load(what: String, block: (Context) -> T): T? {
        if (!BuildConfig.USE_RESEARCH_ENGINE) return null
        val context = appContext ?: return null
        return try {
            block(context)
        } catch (error: Exception) {
            Log.e(TAG, "Couldn't load the $what; using the rule-based engine", error)
            null
        }
    }
}
