package sheridan.dheripu.fitnutrition.repository

import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import sheridan.dheripu.fitnutrition.data.RetrofitInstance
import sheridan.dheripu.fitnutrition.model.Exercise

class FitnessRepository {

    fun getExercisesByBodyPart(
        bodyPart: String,
        onSuccess: (List<Exercise>) -> Unit,
        onError: (String) -> Unit,
        offset: Int = 0
    ) {
        if (bodyPart.isBlank()) {
            onError("Body part cannot be empty")
            return
        }

        if (!RetrofitInstance.isConfigured) {
            onError(
                "Exercise API key is missing. Add EXERCISE_API_KEY to local.properties " +
                    "and rebuild."
            )
            return
        }

        val call = RetrofitInstance.api.getExercisesByBodyPart(bodyPart.lowercase(), offset = offset)

        call.enqueue(object : Callback<List<Exercise>> {
            override fun onResponse(call: Call<List<Exercise>>, response: Response<List<Exercise>>) {
                if (response.isSuccessful) {
                    onSuccess(response.body().orEmpty())
                } else {
                    onError("Couldn't load exercises (error ${response.code()}). Try again later")
                }
            }

            override fun onFailure(call: Call<List<Exercise>>, t: Throwable) {
                onError("Failed to fetch any exercises. Something might be wrong with wifi")
            }
        })
    }
}