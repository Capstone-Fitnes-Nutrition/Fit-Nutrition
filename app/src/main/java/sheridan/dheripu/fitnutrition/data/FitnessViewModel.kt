package sheridan.dheripu.fitnutrition.data

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.WorkoutItem
import sheridan.dheripu.fitnutrition.repository.FitnessRepository
import sheridan.dheripu.fitnutrition.repository.StepEntry
import sheridan.dheripu.fitnutrition.repository.StepsRepository
import sheridan.dheripu.fitnutrition.repository.WorkoutRepository
import sheridan.dheripu.fitnutrition.repository.dateKey
import java.util.Calendar

// estimate value
private const val CALORIES_PER_MINUTE = 5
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
class FitnessViewModel : ViewModel() {
    private val repository = FitnessRepository()
    private val workoutRepository = WorkoutRepository()
    private val stepsRepository = StepsRepository()
    val myWorkouts = mutableStateOf<List<WorkoutItem>>(emptyList())

    var exercises = mutableStateOf<List<Exercise>>(emptyList())

    var errorMessage by mutableStateOf<String?>(null)
    var stepsState by mutableStateOf(StepsUiState())

    var selectedTab by mutableIntStateOf(0)
    private val days get() = if (selectedTab == 0) 7 else 30

    val workoutStats by derivedStateOf { buildWorkoutStats(myWorkouts.value, days) }
    val stepsStats by derivedStateOf { buildStepsStats(stepsState.entries, days) }

    val trend by derivedStateOf {
        trendText(
            workoutStats.totalMinutes,
            workoutStats.previousMinutes,
            if (selectedTab == 0) "week" else "month"
        )
    }


    init {
        loadWorkouts()
    }
    fun loadWorkouts() {
        val uid = AuthManager.currentUser?.uid ?:return
        workoutRepository.getWorkouts(
            userId = uid,
            onSuccess = {
                myWorkouts.value = it
            },
            onError = { message ->
                errorMessage = if (message.contains("PERMISSION_DENIED", ignoreCase = true)) {
                    "Saved workout history isn't accessible for this account. " +
                        "Check Firestore rules for users/{uid}/workouts."
                } else {
                    message
                }
            }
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
}

fun buildWorkoutStats(workouts: List<WorkoutItem>, days: Int): WorkoutStats {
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
        totalCalories = totalMinutes * CALORIES_PER_MINUTE,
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

