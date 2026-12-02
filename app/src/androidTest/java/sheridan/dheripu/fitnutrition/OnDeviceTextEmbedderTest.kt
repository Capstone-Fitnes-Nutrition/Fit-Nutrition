package sheridan.dheripu.fitnutrition

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import sheridan.dheripu.fitnutrition.data.OnDeviceTextEmbedder
import sheridan.dheripu.fitnutrition.model.recommendation.SemanticMatcher
import sheridan.dheripu.fitnutrition.model.recommendation.TasteExample
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType

/**
 * Runs the bundled sentence model on a device and checks it understands meaning, not just
 * shared words. Logs the similarities under the tag "SemanticCheck" for tuning the threshold.
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceTextEmbedderTest {

    private val embedder = OnDeviceTextEmbedder(
        InstrumentationRegistry.getInstrumentation().targetContext
    )
    private val matcher = SemanticMatcher(embedder)

    @Test
    fun theModelLoadsAndReturnsAVector() {
        val vector = embedder.embed("grilled chicken salad")

        assertNotNull(vector)
        assertTrue(requireNotNull(vector).any { it != 0f })
    }

    @Test
    fun aLikedFishDishMakesAnotherFishDishCloserThanADessert() {
        val taste = requireNotNull(
            matcher.taste(
                SemanticMatcher.mealGoalText("Muscle Gain", null),
                listOf(TasteExample(RecommendationType.MEAL, "salmon, rice, soy sauce", 1.0))
            )
        )

        // No shared words with the liked item: only meaning can link them.
        val poke = similarity(taste, "Tuna Poke Bowl. main course. Ingredients: tuna, avocado")
        val cake = similarity(taste, "Chocolate Fudge Cake. dessert. Ingredients: sugar, cocoa")

        assertTrue("poke=$poke cake=$cake", poke > cake)
    }

    @Test
    fun aStrengthGoalPrefersAWeightExerciseOverStretching() {
        val taste = requireNotNull(
            matcher.taste(SemanticMatcher.workoutGoalText("Muscle Gain"), emptyList())
        )

        val press = similarity(taste, "barbell bench press: works the pectorals, chest")
        val stretch = similarity(taste, "neck side stretch: works the levator scapulae, neck")

        assertTrue("press=$press stretch=$stretch", press > stretch)
    }

    private fun similarity(taste: FloatArray, text: String): Double {
        val value = requireNotNull(matcher.similarity(taste, text))
        Log.i("SemanticCheck", "%.3f  %s".format(value, text))
        return value
    }
}
