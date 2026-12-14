package sheridan.dheripu.fitnutrition.data

import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import sheridan.dheripu.fitnutrition.model.Exercise

interface ExerciseApiService {
    /** ExerciseDB returns pages of [PAGE_SIZE]; page with [offset] to see more. */
    @GET("exercises/bodyPart/{bodyPart}")
    fun getExercisesByBodyPart(
        @Path("bodyPart") bodyPart: String,
        @Query("limit") limit: Int = PAGE_SIZE,
        @Query("offset") offset: Int = 0
    ): Call<List<Exercise>>

    @GET("exercises/equipment/{equipment}")
    fun getExercisesByEquipment(@Path("equipment") equipment: String): Call<List<Exercise>>

    companion object {
        const val PAGE_SIZE = 10
    }
}
