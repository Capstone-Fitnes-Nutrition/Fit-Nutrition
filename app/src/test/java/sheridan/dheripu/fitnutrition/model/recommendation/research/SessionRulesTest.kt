package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.repository.TrainingSettings
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import java.io.StringReader

/** The twice-a-week, 48 h, group-cap and push/pull rules (ml/results/workout_rules_eval_coach.json). */
class SessionRulesTest {

    private val day = 24 * 3_600_000L
    private val now = 1_800_000_000_000L - (1_800_000_000_000L % day) + 12 * 3_600_000L

    private fun item(bodyPart: String, daysAgo: Int, sets: Int = 3) =
        WorkoutHistoryItem("x", sets, 8, 0, now - daysAgo * day, bodyPart = bodyPart)

    @Test
    fun weeklyDaysCountsDistinctDaysInTheLastWeek() {
        val days = TrainingNeed.weeklyDays(
            listOf(item("Chest", 1), item("chest", 1), item("chest", 3), item("chest", 8), item("back", 2)), now
        )
        assertEquals(mapOf("chest" to 2, "back" to 1), days)
    }

    @Test
    fun frequencyNeedAsksForEachMajorGroupTwiceAWeek() {
        val sets = mapOf("chest" to 12)
        assertEquals(0.0, TrainingNeed.need("chest", sets), 1e-9)
        assertEquals(0.5, TrainingNeed.need("chest", sets, mapOf("chest" to 1)), 1e-9)
        assertEquals(0.0, TrainingNeed.need("chest", sets, mapOf("chest" to 2)), 1e-9)
        assertEquals(1.0, TrainingNeed.need("chest", sets, emptyMap()), 1e-9)
        assertEquals(0.0, TrainingNeed.need("waist", emptyMap(), emptyMap()), 1e-9)
    }

    @Test
    fun needIsTheLargerOfVolumeAndFrequency() {
        // 4 of 10 sets (need .6) on 2 days (need 0): volume wins.
        assertEquals(0.6, TrainingNeed.need("back", mapOf("back" to 4), mapOf("back" to 2)), 1e-9)
    }

    @Test
    fun aPlannedGroupCountsOneDayHowEverManyExercises() {
        val days = TrainingNeed.withPlannedDay(mapOf("chest" to 1), listOf("Chest", "chest", "back"))
        assertEquals(mapOf("chest" to 2, "back" to 1), days)
    }

    @Test
    fun groupCapIsThreeAndAllowsMoreOfTheSameGroups() {
        assertEquals(3, SessionShape.GROUP_CAP)
        assertTrue(SessionShape.withinGroupCap("upper legs", listOf("chest", "back")))
        assertFalse(SessionShape.withinGroupCap("upper arms", listOf("chest", "back", "upper legs")))
        assertTrue(SessionShape.withinGroupCap("Chest", listOf("chest", "back", "upper legs")))
    }

    @Test
    fun pushIsBlockedOnlyWhenItWouldOutrunPullByTheCoachRatio() {
        // ratio 3.293, slack 3: with 3 pull sets, push may reach 3.293 * 3 + 3 = 12.9 sets.
        assertTrue(SessionShape.keepsPushPullBalance("chest", mapOf("chest" to 9, "back" to 3), 3))
        assertFalse(SessionShape.keepsPushPullBalance("chest", mapOf("chest" to 10, "back" to 3), 3))
        // pull may reach push / 3.293 + 3: 6 push sets allow 4.8 pull sets, so 3 fit and 6 do not.
        assertTrue(SessionShape.keepsPushPullBalance("back", mapOf("chest" to 6), 3))
        assertFalse(SessionShape.keepsPushPullBalance("back", mapOf("chest" to 6, "back" to 3), 3))
        assertTrue(SessionShape.keepsPushPullBalance("upper legs", mapOf("chest" to 30), 3))
    }

    @Test
    fun strictSplitRulesAreOnByDefault() {
        assertTrue(SessionShape.ENFORCED)
        assertTrue(TrainingSettings.STRICT_SPLIT_DEFAULT)
    }

    @Test
    fun noMuscleGroupTrainedInTheLast48Hours() {
        val history = listOf(
            WorkoutHistoryItem("barbell full squat", 3, 5, 0, now - 20 * 3_600_000L, bodyPart = "upper legs", exerciseId = "0043")
        )
        val result = engine(false).recommend(context(history), all, UserPreferenceProfile(), now)
        assertTrue(result.recommendations.none { it.item.exercise.bodyPart == "upper legs" })
    }

    @Test
    fun enforcedShapeKeepsTheSessionWithinTheGroupCap() {
        // Back trained 3 days ago, so push has room under the push/pull ratio.
        val history = listOf(
            WorkoutHistoryItem("barbell bent over row", 6, 8, 0, now - 3 * day, bodyPart = "back", exerciseId = "0027")
        )
        val result = engine(true).recommend(context(history, minutes = 24), all, UserPreferenceProfile(), now)
        assertEquals(3, result.recommendations.size)
        val groups = result.recommendations.map { it.item.exercise.bodyPart }.toSet()
        assertTrue("groups were $groups", groups.size <= SessionShape.GROUP_CAP)
    }

    @Test
    fun aGroupTrainedOnceThisWeekRanksAboveOneTrainedTwice() {
        // Both have 6 sets this week (volume need .4); back on 1 day, chest on 2 days.
        val history = listOf(
            WorkoutHistoryItem("barbell bench press", 3, 8, 0, now - 3 * day, bodyPart = "chest", exerciseId = "0025"),
            WorkoutHistoryItem("barbell bench press", 3, 8, 0, now - 5 * day, bodyPart = "chest", exerciseId = "0025"),
            WorkoutHistoryItem("barbell bent over row", 6, 8, 0, now - 4 * day, bodyPart = "back", exerciseId = "0027")
        )
        val weekly = TrainingNeed.weeklySets(history, now)
        val days = TrainingNeed.weeklyDays(history, now)
        assertTrue(TrainingNeed.need("back", weekly, days) > TrainingNeed.need("chest", weekly, days))
    }

    private val bench = Exercise("0025", "barbell bench press", "chest", "pectorals", equipment = "barbell")
    private val row = Exercise("0027", "barbell bent over row", "back", "upper back", equipment = "barbell")
    private val squat = Exercise("0043", "barbell full squat", "upper legs", "glutes", equipment = "barbell")
    private val curl = Exercise("0031", "barbell curl", "upper arms", "biceps", equipment = "barbell")
    private val fly = Exercise("0308", "dumbbell fly", "chest", "pectorals", equipment = "dumbbell")
    private val press = Exercise("0405", "dumbbell shoulder press", "shoulders", "delts", equipment = "dumbbell")
    private val all = listOf(curl, fly, bench, row, squat, press)

    private fun engine(enforce: Boolean) = WorkoutEngineV2(
        WorkoutModel.parse(StringReader(MODEL), StringReader(ATTRIBUTES)),
        exploreScale = 0.0,
        enforceSessionShape = enforce
    )

    private fun context(history: List<WorkoutHistoryItem> = emptyList(), minutes: Int? = null) = WorkoutRecommendationContext(
        fitnessGoal = "Muscle Gain", activityLevel = "Very active", availableEquipment = listOf("barbell", "dumbbell"),
        recentWorkouts = history, daysPerWeek = 4, sessionMinutes = minutes, injuries = emptyList()
    )

    private companion object {
        const val MODEL = """{
          "pairs":{"0043":[["0025",0.5],["0027",0.3]],"0025":[["0043",0.5],["0308",0.2]],"0027":[["0043",0.3]]},
          "goal_popularity":{"hypertrophy":{"0043":3.0,"0025":2.8,"0027":2.5,"0031":2.7,"0308":2.0},"strength":{},"strength_and_hypertrophy":{}},
          "weights":{"pairing":0.70,"goal_popularity":0.3655,"style_profile":0.0108,"done_before":0.1628,"intercept":-6.2},
          "split_templates":{"3":{"programs":25,"day_types":{"full body":0.9},"exercises_per_day":{"median":4.0}},
                             "4":{"programs":26,"day_types":{"full body":0.5},"exercises_per_day":{"median":5.0}},
                             "compound_first_share":0.91}}"""
        const val ATTRIBUTES = """{"exercises":{
          "0043":{"level":"beginner","mechanic":"compound","force":"push"},
          "0025":{"level":"beginner","mechanic":"compound","force":"push"},
          "0027":{"level":"intermediate","mechanic":"compound","force":"pull"},
          "0031":{"level":"beginner","mechanic":"isolation","force":"pull"},
          "0308":{"level":"beginner","mechanic":"isolation","force":"push"},
          "0405":{"level":"beginner","mechanic":"compound","force":"push"}}}"""
    }
}
