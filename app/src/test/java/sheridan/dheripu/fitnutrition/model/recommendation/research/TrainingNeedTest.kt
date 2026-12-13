package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.WorkoutHistoryItem

class TrainingNeedTest {

    private val day = 24 * 3_600_000L
    private val now = 100 * day

    private fun item(bodyPart: String, sets: Int, daysAgo: Int) =
        WorkoutHistoryItem("x", sets, 10, 0, now - daysAgo * day, bodyPart = bodyPart)

    @Test
    fun countsOnlyTheLastSevenDaysPerBodyPart() {
        val weekly = TrainingNeed.weeklySets(
            listOf(item("Chest", 4, 1), item("chest", 3, 6), item("chest", 5, 8), item("back", 3, 2)),
            now
        )
        assertEquals(7, weekly["chest"])
        assertEquals(3, weekly["back"])
    }

    @Test
    fun needFallsFromOneToZeroAtTheWeeklyTarget() {
        assertEquals(1.0, TrainingNeed.need("upper legs", emptyMap()), 1e-9)
        assertEquals(0.4, TrainingNeed.need("upper legs", mapOf("upper legs" to 6)), 1e-9)
        assertEquals(0.0, TrainingNeed.need("upper legs", mapOf("upper legs" to 14)), 1e-9)
    }

    @Test
    fun minorGroupsGetNoBoost() {
        assertEquals(0.0, TrainingNeed.need("waist", emptyMap()), 1e-9)
        assertEquals(0.0, TrainingNeed.need("lower legs", emptyMap()), 1e-9)
    }

    @Test
    fun plannedExercisesCountTowardTheWeek() {
        val weekly = TrainingNeed.withPlanned(mapOf("chest" to 4), listOf("Chest", "back"))
        assertEquals(7, weekly["chest"])
        assertEquals(3, weekly["back"])
    }

    @Test
    fun reasonOnlyWhenClearlyShort() {
        assertEquals("Back: 2 of 10 sets this week (ACSM 2026)", TrainingNeed.reason("back", mapOf("back" to 2)))
        assertNull(TrainingNeed.reason("back", mapOf("back" to 8)))
        assertTrue(TrainingNeed.reason("waist", emptyMap()) == null)
    }
}
