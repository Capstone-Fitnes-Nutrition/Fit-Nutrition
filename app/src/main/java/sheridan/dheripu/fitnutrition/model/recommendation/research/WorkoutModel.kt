package sheridan.dheripu.fitnutrition.model.recommendation.research

import com.google.gson.JsonParser
import java.io.Reader

/** Facts about one ExerciseDB exercise from free-exercise-db (public domain) and MoveKit (CC BY 4.0). */
data class ExerciseFacts(val level: String?, val mechanic: String?, val force: String?)

/** A split template learned from the coach programs for a given number of days per week. */
data class SplitTemplate(val dayTypes: Map<String, Double>, val exercisesPerDay: Int)

/**
 * The trained workout model (assets/recsys/workout_model.json + exercise_attributes.json):
 * which exercises coaches put in the same session (pairs), how often each appears in programs
 * for a goal, the learned feature weights, and split templates. Learned from 68 published
 * programs in the Liftosaur library (AGPL-3.0) by ml/workouts/train_workouts.py, then pairs and
 * weights refit on 133 real lifters by ml/workouts/evaluate_workout_engine.py.
 */
class WorkoutModel(
    val pairs: Map<String, Map<String, Double>>,
    val goalPopularity: Map<String, Map<String, Double>>,
    val weights: Map<String, Double>,
    val splitTemplates: Map<Int, SplitTemplate>,
    val facts: Map<String, ExerciseFacts>
) {
    fun pairWeight(a: String, b: String): Double = pairs[a]?.get(b) ?: pairs[b]?.get(a) ?: 0.0
    fun weight(name: String): Double = weights[name] ?: 0.0

    /** Template for [days] per week; falls back to the nearest one available. */
    fun template(days: Int?): SplitTemplate? {
        if (splitTemplates.isEmpty()) return null
        val d = days ?: 3
        return splitTemplates[d] ?: splitTemplates.minByOrNull { kotlin.math.abs(it.key - d) }?.value
    }

    companion object {
        fun parse(model: Reader, attributes: Reader): WorkoutModel {
            val root = JsonParser.parseReader(model).asJsonObject
            val pairs = root.getAsJsonObject("pairs").entrySet().associate { (id, list) ->
                id to list.asJsonArray.associate { p ->
                    val arr = p.asJsonArray
                    arr[0].asString to arr[1].asDouble
                }
            }
            val popularity = root.getAsJsonObject("goal_popularity").entrySet().associate { (goal, m) ->
                goal to m.asJsonObject.entrySet().associate { (id, v) -> id to v.asDouble }
            }
            val weights = root.getAsJsonObject("weights").entrySet().associate { (k, v) -> k to v.asDouble }
            val templates = root.getAsJsonObject("split_templates").entrySet()
                .filter { it.key.toIntOrNull() != null }
                .associate { (days, t) ->
                    val o = t.asJsonObject
                    days.toInt() to SplitTemplate(
                        dayTypes = o.getAsJsonObject("day_types").entrySet().associate { (k, v) -> k to v.asDouble },
                        exercisesPerDay = o.getAsJsonObject("exercises_per_day").get("median").asDouble.toInt()
                    )
                }
            val attrRoot = JsonParser.parseReader(attributes).asJsonObject
            val facts = attrRoot.getAsJsonObject("exercises").entrySet().associate { (id, f) ->
                val o = f.asJsonObject
                fun str(key: String) = o.get(key)?.takeIf { !it.isJsonNull }?.asString
                id to ExerciseFacts(str("level"), str("mechanic"), str("force"))
            }
            return WorkoutModel(pairs, popularity, weights, templates, facts)
        }
    }
}
