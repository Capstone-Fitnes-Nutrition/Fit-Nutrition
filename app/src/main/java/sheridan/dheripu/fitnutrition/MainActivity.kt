package sheridan.dheripu.fitnutrition

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import sheridan.dheripu.fitnutrition.data.ResearchAssets
import sheridan.dheripu.fitnutrition.repository.TrainingSettings
import sheridan.dheripu.fitnutrition.model.NavigationItem
import sheridan.dheripu.fitnutrition.ui.navigation.BottomNavigationBar
import sheridan.dheripu.fitnutrition.ui.screens.*
import sheridan.dheripu.fitnutrition.ui.theme.FitNutritionTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ResearchAssets.init(this)
        TrainingSettings.init(this)
        // Reason: Android draws behind the status and navigation bars. Without this the app
        // letterboxes itself on modern devices; with it, Scaffold's innerPadding keeps content
        // clear of the system bars and the keyboard.
        enableEdgeToEdge()

        setContent {
            FitNutritionTheme {
                FitNutritionApp()
            }
        }
    }
}

@Composable
fun FitNutritionApp() {
    var showSplash by remember { mutableStateOf(true) }
    var appState by remember { mutableStateOf<AppState>(AppState.Loading) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1500)
        showSplash = false
        appState = if (AuthManager.isUserLoggedIn) {
            AppState.MainApp()
        } else {
            AppState.Auth
        }
    }

    if (showSplash) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
    } else {
        when (appState) {
            AppState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            AppState.Auth -> {
                AuthNavigation(
                    onAuthSuccess = { appState = AppState.MainApp() },
                    onRegisterSuccess = { appState = AppState.Onboarding }
                )
            }
            AppState.Onboarding -> {
                OnboardingScreen(
                    onDone = { appState = AppState.MainApp() },
                    onOpenProfileEditor = {
                        appState = AppState.MainApp(
                            selectedRoute = NavigationItem.Profile.route,
                            editProfile = true
                        )
                    }
                )
            }
            is AppState.MainApp -> {
                MainAppScreen(
                    initialRoute = (appState as AppState.MainApp).selectedRoute,
                    startEditingProfile = (appState as AppState.MainApp).editProfile,
                    onLogout = {
                        AuthManager.logout()
                        appState = AppState.Auth
                    },
                    onNavigateToRecipeDetail = { recipeId, returnRoute ->
                        appState = AppState.RecipeDetail(recipeId, returnRoute)
                    },
                    onNavigateToWorkoutAnalytics = {
                        appState = AppState.WorkoutAnalytics
                    },
                    onNavigateToNutritionAnalytics = {
                        appState = AppState.NutritionAnalytics
                    }
                )
            }
            is AppState.RecipeDetail -> {
                // Show recipe detail screen
                RecipeDetailScreen(
                    recipeId = (appState as AppState.RecipeDetail).recipeId,
                    onBackClick = {
                        appState = AppState.MainApp(
                            (appState as AppState.RecipeDetail).returnRoute
                        )
                    }
                )
            }
            is AppState.WorkoutAnalytics -> {
                // Show workout analytics screen
                WorkoutAnalyticsScreen(
                    onBackClick = { appState = AppState.MainApp() }
                )
            }
            is AppState.NutritionAnalytics -> {
                NutritionAnalyticsScreen(
                    onBackClick = { appState = AppState.MainApp() }
                )
            }
        }
    }
}

@Composable
fun AuthNavigation(onAuthSuccess: () -> Unit, onRegisterSuccess: () -> Unit = onAuthSuccess) {
    var showLogin by remember { mutableStateOf(true) }

    if (showLogin) {
        LoginScreen(
            onLoginSuccess = onAuthSuccess,
            onNavigateToRegister = { showLogin = false }
        )
    } else {
        RegisterScreen(
            onRegisterSuccess = onRegisterSuccess,
            onNavigateToLogin = { showLogin = true }
        )
    }
}

@Composable
fun MainAppScreen(
    initialRoute: String,
    startEditingProfile: Boolean = false,
    onNavigateToRecipeDetail: (Int, String) -> Unit,
    onLogout: () -> Unit,
    onNavigateToWorkoutAnalytics : () -> Unit,
    onNavigateToNutritionAnalytics: () -> Unit,
) {

    var currentRoute by remember(initialRoute) { mutableStateOf(initialRoute) }
    // Reason: "Complete profile" on a suggestion card should land in the editor, not on the
    // summary with the edit button still to find.
    var editProfileRequested by remember(startEditingProfile) { mutableStateOf(startEditingProfile) }
    val openProfileEditor = {
        editProfileRequested = true
        currentRoute = NavigationItem.Profile.route
    }

    val navigationItems = listOf(
        NavigationItem.Home,
        NavigationItem.Nutrition,
        NavigationItem.Fitness,
        NavigationItem.Health,
        NavigationItem.Profile
    )
    val currentScreen = navigationItems.find { it.route == currentRoute } ?: NavigationItem.Home

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            BottomNavigationBar(
                currentRoute = currentScreen.route,
                onItemSelected = { screen -> currentRoute = screen.route }
            )
        }
    ) { innerPadding ->
        when (currentScreen) {
            is NavigationItem.Home -> {
                HomeScreen(padding = Modifier.padding(innerPadding),
                    onNavigateToNutrition = {
                        currentRoute = NavigationItem.Nutrition.route
                    },
                    onNavigateToWorkoutAnalytics = onNavigateToWorkoutAnalytics,
                    onNavigateToNutritionAnalytics = onNavigateToNutritionAnalytics)
            }
            is NavigationItem.Nutrition -> {
                NutritionScreen(padding = Modifier.padding(innerPadding),
                    onRecipeClick = { recipeId ->
                        onNavigateToRecipeDetail(recipeId, currentScreen.route)
                    },
                    onNavigateToNutritionAnalytics = onNavigateToNutritionAnalytics,
                    onNavigateToProfile = openProfileEditor)
            }
            is NavigationItem.Fitness -> {
                FitnessScreen(
                    padding = Modifier.padding(innerPadding),
                    onNavigateToWorkoutAnalytics = onNavigateToWorkoutAnalytics,
                    onNavigateToProfile = openProfileEditor
                )
            }
            is NavigationItem.Health -> {
                WearableScreen(padding = Modifier.padding(innerPadding))
            }
            is NavigationItem.Profile -> {
                ProfileScreen(
                    onLogout = onLogout,
                    modifier = Modifier.padding(innerPadding),
                    startEditing = editProfileRequested,
                    onStartEditingHandled = { editProfileRequested = false }
                )
            }
        }
    }
}

sealed class AppState {
    object Loading : AppState()
    object Auth : AppState()
    data class MainApp(
        val selectedRoute: String = NavigationItem.Home.route,
        val editProfile: Boolean = false
    ) : AppState()
    /** The two-step taste and training quiz, shown once right after registration. */
    object Onboarding : AppState()
    data class RecipeDetail(val recipeId: Int, val returnRoute: String) : AppState()
    object WorkoutAnalytics : AppState()
    object NutritionAnalytics : AppState()
}
