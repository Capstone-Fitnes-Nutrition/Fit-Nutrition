package sheridan.dheripu.fitnutrition.data

import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import org.json.JSONArray
import org.json.JSONObject
import sheridan.dheripu.fitnutrition.repository.StepEntry

data class AiAnomaly(val date: String, val steps: Int, val type: String, val reason: String)
data class AiAnalysis(val summary: String, val anomalies: List<AiAnomaly>)

sealed interface AiUiState {
    data object Idle : AiUiState
    data object Loading : AiUiState
    data class Success(val analysis: AiAnalysis) : AiUiState
    data class Error(val message: String) : AiUiState
}

class AiActivityRepository {

    private val model by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = Schema.obj(
                    mapOf(
                        "summary" to Schema.string(),
                        "anomalies" to Schema.array(
                            Schema.obj(
                                mapOf(
                                    "date" to Schema.string(),
                                    "steps" to Schema.integer(),
                                    "type" to Schema.enumeration(listOf("HIGH", "LOW")),
                                    "reason" to Schema.string()
                                )
                            )
                        )
                    )
                )
            }
        )
    }

    suspend fun analyze(entries: List<StepEntry>): AiAnalysis {
        val recent = entries.filter { it.steps > 0 }.sortedBy { it.dateKey }.takeLast(30)
        require(recent.size >= 7) { "Log steps on at least 7 days to run the analysis." }

        val data = recent.joinToString("\n") { "${it.dateKey}: ${it.steps}" }
        val prompt = """
           You are analysing daily step counts (format: date: steps).
           Identify up to 5 unusual days (unusually HIGH or LOW compared with the user's typical pattern).
           Only use dates and step values from the data. Give a one-sentence reason for each,
           and a 1-2 sentence summary of the overall pattern.

           $data
       """.trimIndent()

        val text = model.generateContent(prompt).text
            ?: throw IllegalStateException("The AI returned an empty response.")
        return validate(text, recent)
    }

    private fun validate(json: String, recent: List<StepEntry>): AiAnalysis {
        val actual = recent.associate { it.dateKey to it.steps }
        val root = JSONObject(json)
        val arr = root.optJSONArray("anomalies") ?: JSONArray()

        val anomalies = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val date = o.optString("date")
                val type = o.optString("type")
                val reason = o.optString("reason").trim()
                val realSteps = actual[date] ?: continue
                if (type != "HIGH" && type != "LOW") continue
                if (reason.isBlank()) continue
                add(AiAnomaly(date, realSteps, type, reason))
            }
        }.take(5)

        val summary = root.optString("summary").trim()
        if (summary.isBlank()) throw IllegalStateException("The AI response was incomplete.")
        return AiAnalysis(summary, anomalies)
    }
}