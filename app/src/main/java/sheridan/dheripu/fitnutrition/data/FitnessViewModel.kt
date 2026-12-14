package sheridan.dheripu.fitnutrition.data

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.WorkoutItem
import sheridan.dheripu.fitnutrition.repository.FitnessRepository
import sheridan.dheripu.fitnutrition.repository.ProfileRepository
import sheridan.dheripu.fitnutrition.repository.StepEntry
import sheridan.dheripu.fitnutrition.repository.StepsRepository
import sheridan.dheripu.fitnutrition.repository.WorkoutRepository
import sheridan.dheripu.fitnutrition.repository.dateKey
import java.util.Calendar
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

data class StepsUiState(
    val entries: List<StepEntry> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class WorkoutStats(
    val totalWorkouts: Int,
    val totalMinutes: Int,
    val avgMinutes: Int,
    val totalCalories: Int,
    val previousMinutes: Int,
    val topMuscles: List<Pair<String, Int>>,
    val topExercises: List<Pair<String, Int>>,
)

data class DaySteps(val dayStart: Long, val steps:Int)

data class StepsStats(
    val days: List<DaySteps>,
    val total: Int,
    val average: Int,
    val max: Int
)

data class StepsForecast(
    val nextDays: List<Int>,
    val predictedTotal: Int,
    val predictedAverage: Int,
    val trendPerDay: Int
)

data class WorkoutSuggestion(
    val sets: Int,
    val reps: Int,
    val minutes: Int,
    val basedOn: Int,
)
class FitnessViewModel : ViewModel() {
    private val repository = FitnessRepository()
    private val workoutRepository = WorkoutRepository()
    private val stepsRepository = StepsRepository()

    private val profileRepository = ProfileRepository()
    private var profileListener: ListenerRegistration? = null
    var weightKg by mutableStateOf<Double?>(null)
    val myWorkouts = mutableStateOf<List<WorkoutItem>>(emptyList())

    var exercises = mutableStateOf<List<Exercise>>(emptyList())

    var errorMessage by mutableStateOf<String?>(null)
    var stepsState by mutableStateOf(StepsUiState())

    /** Observable copies of the history load state, for screens that render it. */
    val isLoadingWorkouts = mutableStateOf(false)
    val workoutsError = mutableStateOf<String?>(null)
    var selectedTab by mutableIntStateOf(0)
    private val days get() = if (selectedTab == 0) 7 else 30

    val workoutStats by derivedStateOf { buildWorkoutStats(myWorkouts.value, days, weightKg) }
    val stepsStats by derivedStateOf { buildStepsStats(stepsState.entries, days) }

    val stepsForecast by derivedStateOf { buildStepsForecast(buildStepsStats(stepsState.entries, 28).days) }

    val trend by derivedStateOf {
        trendText(
            workoutStats.totalMinutes,
            workoutStats.previousMinutes,
            if (selectedTab == 0) "week" else "month"
        )
    }


    private var experienceRepository: ExperienceRepository? = null
    var experienceState by mutableStateOf<ExperienceUiState>(ExperienceUiState.Idle)

    private val aiRepository = AiActivityRepository()
    var aiState by mutableStateOf<AiUiState>(AiUiState.Idle)

    fun predictExperience(context: Context) {
        val entries = myWorkouts.value.map {
            CompletedWorkout(dateMillis = it.completedAt, durationMinutes = it.time)
        }
        viewModelScope.launch(Dispatchers.Default) {
            val state = try {
                val repo = experienceRepository
                    ?: ExperienceRepository(context).also { experienceRepository = it }
                ExperienceUiState.Success(repo.predict(entries))
            } catch (e: IllegalArgumentException) {
                ExperienceUiState.Error(e.message ?: "Not enough workout data.")
            } catch (e: Exception) {
                android.util.Log.e("Experience", "Prediction failed", e)
                ExperienceUiState.Error("Could not run the prediction.")
            }
            experienceState = state
        }
    }

    init {
        loadWorkouts()
        loadWeight()
    }
    fun loadWorkouts() {
        val uid = AuthManager.currentUser?.uid ?:return
        isLoadingWorkouts.value = true
        workoutsError.value = null
        workoutRepository.getWorkouts(
            userId = uid,
            onSuccess = {
                myWorkouts.value = it
                isLoadingWorkouts.value = false
            },
            onError = { message ->
                errorMessage = if (message.contains("PERMISSION_DENIED", ignoreCase = true)) {
                    "Saved workout history isn't accessible for this account. " +
                        "Check Firestore rules for users/{uid}/workouts."
                } else {
                    message
                }
                workoutsError.value = errorMessage
                isLoadingWorkouts.value = false
            }
        )
    }

    private fun loadWeight() {
        val uid = AuthManager.currentUser?.uid ?: return
        profileListener = profileRepository.observeProfile(
            userId = uid,
            onProfileChanged = { profile ->
                weightKg = profile?.weight?.toString()?.toDoubleOrNull()
            },
            onError = {}
        )
    }
    fun fetchExercisesByBodyPart(bodyPart: String) {
        repository.getExercisesByBodyPart (
            bodyPart = bodyPart,
            onSuccess = { fetchedExercises ->
                exercises.value = fetchedExercises
                errorMessage = null
            },
            onError = { error ->
                exercises.value = emptyList()
                errorMessage = error
            }
        )
    }
    fun addWorkoutItem(item: WorkoutItem){
        myWorkouts.value = myWorkouts.value + item
        val uid = AuthManager.currentUser?.uid ?:return
        workoutRepository.addWorkout(
            userId = uid,
            item = item,
            onSuccess = {},
            onError = { errorMessage = it}
        )
    }
    fun clearExercises() {
        exercises.value = emptyList()
        errorMessage = null
    }

    // Steps
    fun loadSteps() {
        val uid = AuthManager.currentUser?.uid ?:return
        stepsState = stepsState.copy(isLoading = true, errorMessage = null)
        stepsRepository.getSteps(
            uid,
            onSuccess = {
                stepsState = StepsUiState(entries = it)
            },
            onError = {
                stepsState = stepsState.copy(isLoading = false, errorMessage = "Unable to load steps")
            }
        )
    }

    fun saveTodaySteps(steps: Int, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val uid = AuthManager.currentUser?.uid ?:return
        stepsRepository.saveTodaySteps(
            userId = uid,
            steps = steps,
            onSuccess = {
                loadSteps()
                onSuccess()
            },
            onError = onError
        )
    }
    private fun trendText(current: Int, previous: Int, periodName: String): String {
        if (previous == 0) {
            return if (current == 0) "" else "No workouts last $periodName to compare."
        }
        val percent = (current - previous) * 100 / previous
        return when {
            percent > 0 -> "Total duration is up $percent% from last $periodName."
            percent < 0 -> "Total duration is down ${-percent}% from last $periodName."
            else -> "Total duration is the same as last $periodName."
        }
    }

    fun analyzeActivity() {
        if (aiState is AiUiState.Loading) return
        aiState = AiUiState.Loading
        viewModelScope.launch {
            aiState = try {
                AiUiState.Success(aiRepository.analyze(stepsState.entries))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                AiUiState.Error(e.message ?: "Not enough data.")
            } catch (e: Exception) {
                android.util.Log.e("AiAnalysis", "Gemini call failed", e)
                AiUiState.Error("Could not run the AI analysis.")
            }
        }
    }

    override fun onCleared() {
        profileListener?.remove()
        experienceRepository?.close()
        super.onCleared()
    }
}

fun buildWorkoutStats(workouts: List<WorkoutItem>, days: Int, weightKg: Double?): WorkoutStats {
    val windowStart = startOfDayDaysAgo(days - 1)
    val previousStart = startOfDayDaysAgo(days * 2 - 1)

    val current = workouts.filter { it.completedAt >= windowStart }
    val previousMinutes = workouts
        .filter { it.completedAt >= previousStart && it.completedAt < windowStart }
        .sumOf { it.time }
    val totalMinutes = current.sumOf { it.time }

    return WorkoutStats(
        totalWorkouts = current.size,
        totalMinutes = totalMinutes,
        avgMinutes = if (current.isEmpty()) 0 else totalMinutes / current.size,
        totalCalories = current.sumOf {
            CalorieEstimator.estimate(it.exercise.bodyPart, it.time, weightKg)
        },
        previousMinutes = previousMinutes,
        topMuscles = current.map { it.exercise.target }.topCounts(),
        topExercises = current.map { it.exercise.name }.topCounts()
    )
}

fun buildStepsStats(entries: List<StepEntry>, days: Int): StepsStats {
    val firstDay = Calendar.getInstance().apply { timeInMillis = startOfDayDaysAgo(days - 1) }

    val dailySteps = List(days) { i ->
        val millis = (firstDay.clone() as Calendar)
            .apply { add(Calendar.DAY_OF_YEAR, i) }
            .timeInMillis
        val key = dateKey(millis)
        DaySteps(millis, entries.find { it.dateKey == key }?.steps ?: 0)
    }

    val total = dailySteps.sumOf { it.steps }
    val loggedDays = dailySteps.count { it.steps > 0 }

    return StepsStats(
        days = dailySteps,
        total = total,
        average = if (loggedDays > 0) total / loggedDays else 0,
        max = maxOf(dailySteps.maxOf { it.steps }, 1)
    )
}

fun buildStepsForecast(days:List <DaySteps>, horizon: Int = 7, minLoggedDays: Int=7): StepsForecast?{
    val points = days.mapIndexedNotNull { i, d ->
        if (d.steps > 0) i to d.steps else null
    }
    if (points.size < minLoggedDays) return null

    val n = points.size
    val meanX = points.sumOf { it.first.toDouble() } / n
    val meanY = points.sumOf { it.second.toDouble() } / n
    val sxx = points.sumOf { (it.first - meanX) * (it.first - meanX)}
    val sxy = points.sumOf { (it.first - meanX) * (it.second - meanY)}

    val slope = if (sxx == 0.0) 0.0 else sxy /sxx
    val intercept = meanY - slope * meanX

    val predictions = (days.size until days.size + horizon).map { x ->
        (intercept + slope * x).roundToInt().coerceAtLeast(0)
    }

    return StepsForecast(
        nextDays = predictions,
        predictedTotal = predictions.sum(),
        predictedAverage = predictions.sum() / horizon,
        trendPerDay = slope.roundToInt()
    )
}

private fun List<String>.topCounts(): List<Pair<String, Int>> =
    filter { it.isNotBlank() }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(3)
        .map { it.key to it.value }

private fun startOfDayDaysAgo(daysAgo: Int): Long = Calendar.getInstance().run {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    add(Calendar.DAY_OF_YEAR, -daysAgo)
    timeInMillis
}

object CalorieEstimator {
    private const val DEFAULT_WEIGHT_KG = 70.0
    // MET values taken from this site : https://pacompendium.com/adult-compendium/
    private fun metFor(bodyPart: String): Double = when (bodyPart.lowercase()) {
        "cardio" -> 6.0
        "waist" -> 3.8
        "upper legs", "lower legs" -> 5.0
        else -> 3.5
    }

    fun estimate(bodyPart: String,minutes: Int, weightKg: Double?): Int{
        val kg = if (weightKg != null && weightKg >0) weightKg else DEFAULT_WEIGHT_KG
        return (metFor(bodyPart) * kg * minutes / 60.0).roundToInt()
    }
}

fun buildWorkoutSuggestion(
    history: List<WorkoutItem>,
    exercise: Exercise,
    sessions: Int = 3
): WorkoutSuggestion? {
    val recent = history
        .filter { it.exercise.id == exercise.id }
        .sortedByDescending { it.completedAt }
        .take(sessions)
    if (recent.isEmpty()) return null

    return WorkoutSuggestion(
        sets = recent.map { it.sets }.avgRounded(),
        reps = recent.map { it.reps }.avgRounded(),
        minutes = recent.map { it.time }.avgRounded(),
        basedOn = recent.size
    )
}

private fun List<Int>.avgRounded(): Int =
    if (isEmpty()) 0 else (sum().toDouble() / size).roundToInt()