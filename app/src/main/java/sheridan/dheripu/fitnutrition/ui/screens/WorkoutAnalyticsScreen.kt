package sheridan.dheripu.fitnutrition.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberStart
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.columnSeries
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.data.AiUiState
import sheridan.dheripu.fitnutrition.data.ExperienceUiState
import sheridan.dheripu.fitnutrition.data.FitnessViewModel
import sheridan.dheripu.fitnutrition.data.StepsForecast
import sheridan.dheripu.fitnutrition.data.StepsStats
import sheridan.dheripu.fitnutrition.data.StepsUiState
import sheridan.dheripu.fitnutrition.data.WorkoutStats
import sheridan.dheripu.fitnutrition.model.WorkoutItem
import sheridan.dheripu.fitnutrition.repository.StepEntry
import sheridan.dheripu.fitnutrition.repository.dateKey
import sheridan.dheripu.fitnutrition.ui.components.InfoCard
import sheridan.dheripu.fitnutrition.ui.components.ScreenHeader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.collections.find


@Composable
fun WorkoutAnalyticsScreen(
    onBackClick: () -> Unit,
    fitnessViewModel: FitnessViewModel = viewModel(key = "fitness-${AuthManager.currentUser?.uid ?: "guest"}")
) {
    BackHandler { onBackClick() }

    val stepsState = fitnessViewModel.stepsState
    val selectedTab = fitnessViewModel.selectedTab
    val tabs = listOf("Weekly", "Monthly", "AI Analysis")

    // Reason: the only load of the workout history was the ViewModel's init, so a workout
    // logged after that — from the recommendation card, which writes straight to Firestore and
    // never touches this list — was missing from the analytics until the app restarted.
    LaunchedEffect(Unit) {
        fitnessViewModel.loadWorkouts()
        fitnessViewModel.loadSteps()
    }

    val context = LocalContext.current
    LaunchedEffect(fitnessViewModel.myWorkouts.value) {
        fitnessViewModel.predictExperience(context)
    }


    Column(
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        IconButton(onClick = onBackClick, modifier = Modifier.padding(start = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")

        }

        ScreenHeader(
            title = "Workout Analytics",
            subtitle = "Track your workout progress",
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        TabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = {fitnessViewModel.selectedTab = index},
                    text = {Text(title)}
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            when (selectedTab) {
                0,1-> {
                    WorkoutSection(
                        stats = fitnessViewModel.workoutStats,
                        trend = fitnessViewModel.trend
                    )
                    StepsSection(
                        state = stepsState,
                        stats = fitnessViewModel.stepsStats,
                        forecast = fitnessViewModel.stepsForecast,
                        isWeekly = selectedTab == 0,
                        onRetry = fitnessViewModel::loadSteps
                    )
                }
                2 -> {
                    ExperienceCard(fitnessViewModel.experienceState)
                    AiAnalysisCard(
                        state = fitnessViewModel.aiState,
                        onAnalyze = fitnessViewModel::analyzeActivity
                    )
                }
            }
        }
    }
}
@Composable
private fun WorkoutSection(stats: WorkoutStats, trend: String) {
    SectionTitle("Quick Stats")

    Row(modifier = Modifier.fillMaxWidth()) {
        InfoCard("Workouts", "${stats.totalWorkouts}", "total", Modifier.weight(1f))
        InfoCard("Total Duration", "${stats.totalMinutes}", "min", Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        InfoCard("Avg Duration", "${stats.avgMinutes}", "min", Modifier.weight(1f))
        InfoCard("Est. Calories Burnt", "${stats.totalCalories}", "kcal", Modifier.weight(1f))
    }

    if (trend.isNotEmpty()) {
        Text(
            text = trend,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp)
        )
    }

    SectionTitle("Most trained muscles")
    CountCard(stats.topMuscles)

    SectionTitle("Most logged exercises")
    CountCard(stats.topExercises)
}

@Composable
private fun CountCard(items: List<Pair<String, Int>>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (items.isEmpty()) {
                Text("No workouts in this period")
            } else {
                items.forEachIndexed { index, (label, count) ->
                    if (index > 0) Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(label, modifier = Modifier.weight(1f))
                        Text(
                            text = if (count == 1) "1 workout" else "$count workouts",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepsSection(
    state: StepsUiState,
    stats: StepsStats,
    forecast: StepsForecast?,
    isWeekly: Boolean,
    onRetry: () -> Unit
) {
    SectionTitle("Steps")

    when {
        state.isLoading -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }

        state.errorMessage != null -> {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(text = state.errorMessage, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Try again")
                }
            }
        }

        else -> {
            Row(modifier = Modifier.fillMaxWidth()) {
                InfoCard("Total Steps", "${stats.total}", "steps", Modifier.weight(1f))
                InfoCard("Avg (logged days)", "${stats.average}", "steps", Modifier.weight(1f))
            }
            StepsChart(stats = stats, isWeekly = isWeekly)
            if (isWeekly) StepsForecastCard(forecast)
        }
    }
}

// used vico documentation as reference
// https://guide.vico.patrykandpatrick.com/
@Composable
private fun StepsChart(stats: StepsStats, isWeekly: Boolean) {
    val modelProducer = remember(isWeekly) { CartesianChartModelProducer() }

    val labels = remember(stats.days, isWeekly) {
        val dateFormat = SimpleDateFormat(
            if (isWeekly) "E" else "d",
            Locale.getDefault()
        )
        stats.days.map { dateFormat.format(it.dayStart) }
    }

    LaunchedEffect(modelProducer, stats.days) {
        modelProducer.runTransaction {
            columnSeries { series(stats.days.map { it.steps }) }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        key(isWeekly) {
            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberColumnCartesianLayer(),
                    startAxis = VerticalAxis.rememberStart(),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        valueFormatter = { _, value, _ ->
                            labels.getOrNull(value.toInt()).orEmpty()
                        },
                        itemPlacer = remember(isWeekly) {
                            HorizontalAxis.ItemPlacer.aligned(spacing = { if (isWeekly) 1 else 5 })
                        }
                    )
                ),
                modelProducer = modelProducer,
                scrollState = rememberVicoScrollState(scrollEnabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .padding(12.dp)

            )
        }
    }
}

@Composable
private fun StepsForecastCard(forecast: StepsForecast?) {
    SectionTitle("Next 7 days prediction")

    if (forecast ==null) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Log steps on at least 7 days to see predictions")
            }
        }
    } else {
        Text (
            text = when {
                forecast.trendPerDay > 0 ->
                    "You're trending up by about ${forecast.trendPerDay} steps per day. Keep it up!"
                forecast.trendPerDay < 0 ->
                    "You're trending down by about ${-forecast.trendPerDay} steps per day"
                else -> "Your step count is ready"
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)){
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("Predicted daily average", modifier = Modifier.weight(1f))
                    Text("${forecast.predictedAverage} steps", fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("Predicted total", modifier = Modifier.weight(1f))
                    Text("${forecast.predictedTotal} steps", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
    )
}


@Composable
private fun ExperienceCard(state: ExperienceUiState) {
    SectionTitle("Experience Level")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (state) {
                is ExperienceUiState.Idle -> Text("Analysing your workouts...")
                is ExperienceUiState.Error ->
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                is ExperienceUiState.Success -> {
                    val p = state.prediction
                    Text(
                        p.level.label,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Confidence: ${(p.confidence * 100).toInt()}%")
                    Spacer(Modifier.height(8.dp))
                    Text("Average Workout Days/Week: ${p.workoutDaysPerWeek}")
                    Text("Average session: ${p.avgSessionMinutes} min")
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "This experience level is predicted using a trained Random Forest model based on your workout activity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AiAnalysisCard(state: AiUiState, onAnalyze: () -> Unit) {
    SectionTitle("AI Activity Analysis")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (state) {
                is AiUiState.Idle -> Text("Find unusual patterns in your step history.")
                is AiUiState.Loading -> CircularProgressIndicator()
                is AiUiState.Error -> Text(state.message, color = MaterialTheme.colorScheme.error)
                is AiUiState.Success -> {
                    Text(state.analysis.summary)
                    if (state.analysis.anomalies.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("No unusual days found.")
                    }
                    state.analysis.anomalies.forEach {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "${it.date} · ${it.steps} steps (${it.type})",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(it.reason, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onAnalyze, enabled = state !is AiUiState.Loading) {
                Text(if (state is AiUiState.Success) "Re-run analysis" else "Analyze my activity")
            }
        }
    }
}

