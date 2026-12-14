package sheridan.dheripu.fitnutrition.data

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.util.Calendar

enum class ExperienceLevel(val label: String) {
    BEGINNER("Beginner"), INTERMEDIATE("Intermediate"), ADVANCED("Advanced")
}

data class ExperiencePrediction(
    val level: ExperienceLevel,
    val confidence: Float,
    val workoutDaysPerWeek: Int,
    val avgSessionMinutes: Int
)

sealed interface ExperienceUiState {
    data object Idle : ExperienceUiState
    data class Success(val prediction: ExperiencePrediction) : ExperienceUiState
    data class Error(val message: String) : ExperienceUiState
}

data class CompletedWorkout(val dateMillis: Long, val durationMinutes: Int)

class ExperienceRepository(context: Context) {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val session: OrtSession by lazy {
        val bytes = appContext.assets.open("experience_model.onnx").use { it.readBytes() }
        env.createSession(bytes)
    }

    fun predict(entries: List<CompletedWorkout>): ExperiencePrediction {
        // 28 is how many days before, 86400000L is no. of milliseconds in one day
        val since = System.currentTimeMillis() - 28 * 86_400_000L
        val recent = entries.filter { it.dateMillis >= since && it.durationMinutes > 0 }
        require(recent.isNotEmpty()) {
            "Log workouts with a duration in the last 4 weeks to see your level."
        }

        val sessions = recent.groupBy { dayKey(it.dateMillis) }

        val daysPerWeek = Math.round(sessions.size / 4f).coerceAtLeast(1)

        val avgMinutes = sessions.values
            .map { day -> day.sumOf { it.durationMinutes } }
            .average().toFloat()
        val avgHours = avgMinutes / 60f

        val inputName = session.inputNames.first()
        val input = arrayOf(floatArrayOf(daysPerWeek.toFloat(), avgHours))
        OnnxTensor.createTensor(env, input).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val labels = result.get("label").get().value as LongArray
                val probs = (result.get("probabilities").get().value as Array<FloatArray>)[0]
                val classIndex = (labels[0].toInt() - 1)
                return ExperiencePrediction(
                    level = ExperienceLevel.entries[classIndex],
                    confidence = probs[classIndex],
                    workoutDaysPerWeek = daysPerWeek,
                    avgSessionMinutes = avgMinutes.toInt()
                )
            }
        }
    }

    fun close() {
        session.close()
    }

    private fun dayKey(millis: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

}