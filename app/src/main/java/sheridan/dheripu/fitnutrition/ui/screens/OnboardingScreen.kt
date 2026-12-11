package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import sheridan.dheripu.fitnutrition.data.ProfileViewModel
import sheridan.dheripu.fitnutrition.ui.components.ScreenHeader

/**
 * Shown once, straight after registration: the two-step taste and training quiz.
 *
 * Reason: the quiz used to live only behind Profile, so a new user never found it and their
 * first suggestions had nothing to go on. If the profile could not be found, this says so and
 * offers the profile editor instead of an empty quiz.
 */
@Composable
fun OnboardingScreen(
    onDone: () -> Unit,
    onOpenProfileEditor: () -> Unit,
    modifier: Modifier = Modifier,
    profileViewModel: ProfileViewModel = viewModel()
) {
    val uiState by profileViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { profileViewModel.loadProfile() }

    LaunchedEffect(uiState.saveMessage) {
        if (uiState.saveMessage != null) {
            profileViewModel.clearSaveMessage()
            onDone()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        ScreenHeader(
            title = "Welcome",
            subtitle = "Two quick questions so your first suggestions fit you"
        )
        when {
            uiState.isLoading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            uiState.profile == null -> MissingProfilePrompt(
                message = uiState.errorMessage,
                onOpenProfileEditor = onOpenProfileEditor,
                onSkip = onDone
            )

            else -> TasteQuiz(
                profile = uiState.profile,
                isSaving = uiState.isSaving,
                onSave = { answers -> profileViewModel.saveQuiz(answers) },
                onCancel = onDone,
                cancelLabel = "Skip for now"
            )
        }
        uiState.errorMessage?.takeIf { uiState.profile != null }?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
private fun MissingProfilePrompt(
    message: String?,
    onOpenProfileEditor: () -> Unit,
    onSkip: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Your profile isn't saved yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Suggestions and the taste quiz need a saved profile. Open the profile editor, " +
                    "save your details, and the quiz follows.",
                style = MaterialTheme.typography.bodyMedium
            )
            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSkip) { Text("Later") }
                Button(onClick = onOpenProfileEditor) { Text("Open profile editor") }
            }
        }
    }
}
