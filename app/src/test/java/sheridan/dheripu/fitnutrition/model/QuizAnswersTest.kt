package sheridan.dheripu.fitnutrition.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizAnswersTest {

    private val answers = QuizAnswers(
        likedFlavours = listOf("tag:indian"),
        dislikedFlavours = listOf("tag:seafood"),
        daysPerWeek = "3",
        sessionMinutes = "45",
        injuries = listOf("shoulders"),
        favouriteEquipment = listOf("dumbbell")
    )

    @Test
    fun `a new user's quiz fills the fields both engines need`() {
        // Registration saves only name, weight, height and goal.
        val newUser = User(id = "uid", name = "Sam", fitnessGoal = "Weight Loss")
        val saved = answers.copy(
            dietaryPreference = "Vegetarian",
            activityLevel = "Lightly Active",
            availableEquipment = listOf("body weight", "dumbbell")
        ).applyTo(newUser)

        val meal = RecommendationContextFactory.meal(saved, emptyList())
        val workout = RecommendationContextFactory.workout(saved, emptyList())
        assertTrue(meal is ContextPreparation.Ready)
        assertTrue(workout is ContextPreparation.Ready)
        assertTrue(saved.quizTaken)
    }

    @Test
    fun `fields the quiz did not ask about keep what the profile already had`() {
        val existing = User(
            dietaryPreference = "Vegan",
            activityLevel = "Very Active",
            availableEquipment = listOf("barbell")
        )
        val saved = answers.applyTo(existing)

        assertEquals("Vegan", saved.dietaryPreference)
        assertEquals("Very Active", saved.activityLevel)
        assertEquals(listOf("barbell"), saved.availableEquipment)
        assertEquals(listOf("tag:indian"), saved.likedFlavours)
    }

    @Test
    fun `a fresh profile has not taken the quiz and needs the engine fields`() {
        val fresh = User(name = "Sam")
        assertFalse(fresh.quizTaken)
        assertTrue(fresh.needsDietaryPreference && fresh.needsActivityLevel && fresh.needsAvailableEquipment)
    }
}
