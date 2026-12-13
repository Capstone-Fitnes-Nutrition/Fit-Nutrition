package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import java.io.StringReader

class WorkoutEngineV2Test {
    private val bench = Exercise("0025", "barbell bench press", "chest", "pectorals", equipment = "barbell")
    private val row = Exercise("0027", "barbell bent over row", "back", "upper back", equipment = "barbell")
    private val squat = Exercise("0043", "barbell full squat", "upper legs", "glutes", equipment = "barbell")
    private val curl = Exercise("0031", "barbell curl", "upper arms", "biceps", equipment = "barbell")
    private val fly = Exercise("0308", "dumbbell fly", "chest", "pectorals", equipment = "dumbbell")
    private val press = Exercise("0405", "dumbbell shoulder press", "shoulders", "delts", equipment = "dumbbell")
    private val all = listOf(curl, fly, bench, row, squat, press)

    @Test
    fun sessionOpensWithACompoundAndAddsItsCoachPairing() {
        val result = engine().recommend(context(), all, UserPreferenceProfile(), NOW)
        val ids = result.recommendations.map { it.itemId }
        assertEquals("0043", ids.first())
        assertEquals("0025", ids[1]) // squat and bench are the strongest pair
        assertTrue(result.recommendations[1].reasons.any { it.startsWith("Often paired with barbell full squat") })
    }

    @Test
    fun sessionSizeFollowsTheSplitTemplate() {
        assertEquals(4, engine().recommend(context(days = 3), all, UserPreferenceProfile(), NOW).recommendations.size)
        assertEquals(3, engine().recommend(context(days = 3, minutes = 25), all, UserPreferenceProfile(), NOW).recommendations.size)
    }

    @Test
    fun equipmentTheUserLacksIsFilteredOut() {
        val result = engine().recommend(context(equipment = listOf("dumbbell")), all, UserPreferenceProfile(), NOW)
        assertTrue(result.recommendations.all { it.item.exercise.equipment == "dumbbell" })
    }

    @Test
    fun muscleTrainedInTheLast48HoursIsSkipped() {
        val yesterday = WorkoutHistoryItem("barbell bench press", 3, 5, 0, NOW - 20 * HOUR, bodyPart = "chest")
        val result = engine().recommend(context(history = listOf(yesterday)), all, UserPreferenceProfile(), NOW)
        assertFalse((result.recommendations + result.reserves).any { it.item.exercise.bodyPart == "chest" })
    }

    @Test
    fun aMuscleShortOfItsWeeklySetsComesBeforeOneAlreadyTrained() {
        val chestWeek = (3..5).map { WorkoutHistoryItem("dumbbell fly", 4, 10, 0, NOW - it * 24 * HOUR, bodyPart = "chest") }
        val result = engine().recommend(context(history = chestWeek), all, UserPreferenceProfile(), NOW)
        val ids = result.recommendations.map { it.itemId }
        assertTrue(ids.indexOf("0027") in 0 until (ids.indexOf("0025").takeIf { it >= 0 } ?: ids.size))
        val rowReasons = result.recommendations.first { it.itemId == "0027" }.reasons
        assertTrue(rowReasons.first().startsWith("Back: 0 of 10 sets this week"))
    }

    @Test
    fun injuredAreasAreLeftOut() {
        val result = engine().recommend(context(injuries = listOf("shoulders")), all, UserPreferenceProfile(), NOW)
        assertFalse((result.recommendations + result.reserves).any { it.itemId == "0405" })
    }

    @Test
    fun loadComesFromTheUsersOwnHistory() {
        val lastWeek = WorkoutHistoryItem("barbell full squat", 3, 6, 0, NOW - 7 * 24 * HOUR,
            bodyPart = "upper legs", exerciseId = "0043", loadKg = 100.0, rir = 2)
        val pick = engine().recommend(context(history = listOf(lastWeek)), all, UserPreferenceProfile(), NOW)
            .recommendations.first { it.itemId == "0043" }
        assertEquals(85.0, pick.item.loadKg!!, 1e-9) // hypertrophy: 70% of e1RM 120 = 84, nearest 2.5 kg
    }

    @Test
    fun dismissingDumbbellWorkLowersItInTheLearnedStyle() {
        fun event(id: String, equipment: String, action: FeedbackAction, i: Int) = RecommendationFeedback(
            type = RecommendationType.WORKOUT, itemId = id, action = action,
            scoreSnapshot = mapOf("rx:eq:$equipment" to 1.0, "rx:bp:chest" to 1.0, "rx:bias" to 1.0),
            createdAt = NOW - i * 1000L
        )
        val events = (1..6).flatMap {
            listOf(event("0308", "dumbbell", FeedbackAction.DISMISSED, it), event("0025", "barbell", FeedbackAction.COMPLETED, it))
        }
        val style = engine().styleOf(context(), UserPreferenceProfile(events = events)).toMap()
        assertTrue(style.getValue("dumbbell") < 0.0)
        assertTrue(style.getValue("barbell") > 0.0)
        assertEquals("barbell", style.keys.first())
    }

    private fun engine() = WorkoutEngineV2(model(), exploreScale = 0.0)

    private fun context(
        days: Int? = 3,
        minutes: Int? = null,
        equipment: List<String> = listOf("barbell", "dumbbell"),
        injuries: List<String> = emptyList(),
        history: List<WorkoutHistoryItem> = emptyList()
    ) = WorkoutRecommendationContext(
        fitnessGoal = "Muscle Gain", activityLevel = "Very active", availableEquipment = equipment,
        recentWorkouts = history, daysPerWeek = days, sessionMinutes = minutes, injuries = injuries
    )

    private fun model() = WorkoutModel.parse(StringReader(MODEL), StringReader(ATTRIBUTES))

    companion object {
        const val HOUR = 3_600_000L
        const val NOW = 1_800_000_000_000L
        private const val MODEL = """{
          "pairs":{"0043":[["0025",0.5],["0027",0.3]],"0025":[["0043",0.5],["0308",0.2]],"0027":[["0043",0.3]]},
          "goal_popularity":{"hypertrophy":{"0043":3.0,"0025":2.8,"0027":2.5,"0031":2.7,"0308":2.0},"strength":{},"strength_and_hypertrophy":{}},
          "weights":{"pairing":0.70,"goal_popularity":0.3655,"style_profile":0.0108,"done_before":0.1628,"intercept":-6.2},
          "split_templates":{"3":{"programs":25,"day_types":{"full body":0.9},"exercises_per_day":{"median":4.0}},
                             "4":{"programs":26,"day_types":{"full body":0.5},"exercises_per_day":{"median":5.0}},
                             "compound_first_share":0.91}}"""
        private const val ATTRIBUTES = """{"exercises":{
          "0043":{"level":"beginner","mechanic":"compound","force":"push"},
          "0025":{"level":"beginner","mechanic":"compound","force":"push"},
          "0027":{"level":"intermediate","mechanic":"compound","force":"pull"},
          "0031":{"level":"beginner","mechanic":"isolation","force":"pull"},
          "0308":{"level":"beginner","mechanic":"isolation","force":"push"},
          "0405":{"level":"beginner","mechanic":"compound","force":"push"}}}"""
    }
}
