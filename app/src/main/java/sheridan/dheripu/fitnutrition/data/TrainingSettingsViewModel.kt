package sheridan.dheripu.fitnutrition.data

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import sheridan.dheripu.fitnutrition.repository.TrainingSettings
import sheridan.dheripu.fitnutrition.repository.TrainingSettingsStore

/** The Profile screen's training settings: the strict split rules switch. */
class TrainingSettingsViewModel(
    private val store: TrainingSettingsStore = TrainingSettings.store
) : ViewModel() {
    val strictSplit: StateFlow<Boolean> = store.strictSplit

    fun setStrictSplit(on: Boolean) = store.setStrictSplit(on)
}
