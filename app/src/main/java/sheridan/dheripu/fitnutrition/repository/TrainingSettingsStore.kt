package sheridan.dheripu.fitnutrition.repository

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The user's local training settings. Kept on the phone only; nothing goes to Firestore. */
interface TrainingSettingsStore {
    /** Strict split rules: SessionShape's muscle-group cap and push/pull balance. */
    val strictSplit: StateFlow<Boolean>
    fun setStrictSplit(on: Boolean)
}

/** In memory, for unit tests and before [TrainingSettings.init] runs. */
class InMemoryTrainingSettings(strictSplit: Boolean = TrainingSettings.STRICT_SPLIT_DEFAULT) : TrainingSettingsStore {
    private val state = MutableStateFlow(strictSplit)
    override val strictSplit: StateFlow<Boolean> = state.asStateFlow()
    override fun setStrictSplit(on: Boolean) { state.value = on }
}

/** Backed by SharedPreferences, so the choice survives restarts. */
private class SharedPrefsTrainingSettings(context: Context) : TrainingSettingsStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_STRICT, TrainingSettings.STRICT_SPLIT_DEFAULT))
    override val strictSplit: StateFlow<Boolean> = state.asStateFlow()

    override fun setStrictSplit(on: Boolean) {
        prefs.edit().putBoolean(KEY_STRICT, on).apply()
        state.value = on
    }

    private companion object {
        const val PREFS = "training_settings"
        const val KEY_STRICT = "strict_split"
    }
}

/** Holds the app's one settings store so ViewModels don't need a Context. */
object TrainingSettings {
    /** On by Florian's decision (13 Dec 2026), although the rules failed their pass rules. */
    const val STRICT_SPLIT_DEFAULT = true

    @Volatile
    var store: TrainingSettingsStore = InMemoryTrainingSettings()
        private set

    fun init(context: Context) {
        if (store is InMemoryTrainingSettings) store = SharedPrefsTrainingSettings(context.applicationContext)
    }
}
