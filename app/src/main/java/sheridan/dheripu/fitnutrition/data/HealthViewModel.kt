package sheridan.dheripu.fitnutrition.data

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import sheridan.dheripu.fitnutrition.BuildConfig
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.HealthAlert
import sheridan.dheripu.fitnutrition.model.health.HealthAlertEvaluator
import sheridan.dheripu.fitnutrition.model.health.WatchBrand
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.repository.HealthRepository
import sheridan.dheripu.fitnutrition.repository.MockHealthOverrideStore
import java.time.LocalDate
import java.time.ZoneId

class HealthViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = application.applicationContext
        .getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val realSource = HealthConnectDataSource(application.applicationContext)
    private val mockSource = MockHealthDataSource(
        overrides = MockHealthOverrideStore(application.applicationContext)
    )
    private val healthRepository = HealthRepository()

    private val _useMockData = MutableStateFlow(
        settings.getBoolean(KEY_USE_MOCK, BuildConfig.USE_MOCK_HEALTH)
    )

    /** True when the Health tab shows mock data instead of Health Connect. */
    val useMockData: StateFlow<Boolean> = _useMockData.asStateFlow()

    private val source: HealthDataSource
        get() = if (_useMockData.value) mockSource else realSource

    val requiredPermissions: Set<String> get() = source.requiredPermissions

    private val _hasAccess = MutableStateFlow(false)

    /** Whether Health Connect has granted read access, even while the user is disconnected. */
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    private val _healthMetrics = MutableStateFlow<HealthMetrics?>(null)
    val healthMetrics: StateFlow<HealthMetrics?> = _healthMetrics.asStateFlow()

    private val _weeklyMetrics = MutableStateFlow<List<HealthMetrics>>(emptyList())
    val weeklyMetrics: StateFlow<List<HealthMetrics>> = _weeklyMetrics.asStateFlow()

    private val _selectedWatch = MutableStateFlow(
        WatchBrand.fromName(settings.getString(KEY_WATCH, null))
    )

    /** The watch picked in the connect walkthrough, kept across restarts. */
    val selectedWatch: StateFlow<WatchBrand?> = _selectedWatch.asStateFlow()

    fun setSelectedWatch(brand: WatchBrand) {
        settings.edit().putString(KEY_WATCH, brand.name).apply()
        _selectedWatch.value = brand
        setUseMockData(brand.isSample)
    }

    private val _sources = MutableStateFlow<List<WatchSource>>(emptyList())

    /** Apps and devices that wrote today's records, watches first. */
    val sources: StateFlow<List<WatchSource>> = _sources.asStateFlow()

    /** BR4 and BR5 alerts, updated whenever the metrics change. */
    val alerts: StateFlow<List<HealthAlert>> =
        combine(_healthMetrics, _weeklyMetrics) { today, week ->
            HealthAlertEvaluator.evaluate(today, week)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val isHealthSourceConfigured: Boolean get() = source.isConfigured

    init {
        observeWeeklyHistory()
        checkAuthentication()
    }

    /** Switch between mock and real data. Saved so it stays after a restart. */
    fun setUseMockData(enabled: Boolean) {
        if (_useMockData.value == enabled) return
        settings.edit().putBoolean(KEY_USE_MOCK, enabled).apply()
        _useMockData.value = enabled
        _healthMetrics.value = null
        _sources.value = emptyList()
        _errorMessage.value = null
        checkAuthentication()
    }

    // Disconnect in the app only stops reading; the grant itself lives in Health Connect.
    private var disconnected: Boolean
        get() = settings.getBoolean(KEY_DISCONNECTED, false)
        set(value) = settings.edit().putBoolean(KEY_DISCONNECTED, value).apply()

    /** Checks permissions and syncs if we're allowed to read. */
    fun checkAuthentication() {
        viewModelScope.launch {
            val connected = source.isConnected()
            _hasAccess.value = connected && !_useMockData.value
            _isAuthenticated.value = connected && !disconnected
            if (_isAuthenticated.value) fetchHealthMetrics()
        }
    }

    /** Called by the connect walkthrough: reading is wanted again. */
    fun reconnect() {
        disconnected = false
        checkAuthentication()
    }

    /** Called after the Health Connect permission screen closes. */
    fun onPermissionResult(granted: Set<String>) {
        if (granted.isEmpty()) {
            _errorMessage.value = "Health Connect access was not granted."
            _isAuthenticated.value = false
            return
        }
        _errorMessage.value = null
        disconnected = false
        checkAuthentication()
    }

    /** Loads today, then saves it and fills in the week in the background. */
    fun fetchHealthMetrics() {
        if (!_isAuthenticated.value) {
            _errorMessage.value = "Connect Health Connect first."
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            val result = source.fetchDay(today())
            // stop the spinner as soon as we have numbers, don't wait for the save
            _isLoading.value = false
            result
                .onSuccess { metrics ->
                    _healthMetrics.value = metrics
                    loadSources()
                    persistInBackground(metrics)
                }
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "Could not sync your health data."
                }
        }
    }

    private fun loadSources() {
        viewModelScope.launch { _sources.value = source.sourcesFor(today()) }
    }

    private fun persistInBackground(today: HealthMetrics) {
        viewModelScope.launch {
            saveToHistory(today)
            val days = source.fetchRecentDays(HISTORY_DAYS)
            showLocally(days)
            days.forEach { saveToHistory(it) }
        }
    }

    // Show the week right away instead of waiting for Firestore to send it back.
    private fun showLocally(days: List<HealthMetrics>) {
        if (days.isEmpty()) return
        val byDate = (days + _weeklyMetrics.value).associateBy { it.date }
        _weeklyMetrics.value = byDate.values.sortedByDescending { it.date }.take(HISTORY_DAYS)
    }

    private suspend fun saveToHistory(metrics: HealthMetrics) {
        // timeout so a save with no network doesn't hang forever
        val saved = withTimeoutOrNull(SAVE_TIMEOUT_MILLIS) {
            healthRepository.saveHealthMetrics(metrics).first()
        }
        when {
            saved == null -> Log.w(TAG, "Timed out saving health history for ${metrics.date}")
            saved.isFailure -> Log.w(TAG, "Could not save health history: ${saved.exceptionOrNull()?.message}")
        }
    }

    private fun observeWeeklyHistory() {
        viewModelScope.launch {
            healthRepository.getWeeklyHealthMetrics().collect { result ->
                result.onSuccess { _weeklyMetrics.value = it }
                    .onFailure { Log.w(TAG, "Weekly history unavailable: ${it.message}") }
            }
        }
    }

    fun logout() {
        source.disconnect()
        disconnected = true
        if (_useMockData.value) {
            settings.edit().putBoolean(KEY_USE_MOCK, false).apply()
            _useMockData.value = false
        }
        _isAuthenticated.value = false
        _healthMetrics.value = null
        _sources.value = emptyList()
        _errorMessage.value = null
    }

    fun clearError() {
        _errorMessage.value = null
    }

    private fun today(): String = LocalDate.now(ZoneId.systemDefault()).toString()

    companion object {
        private const val TAG = "HealthViewModel"
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val HISTORY_DAYS = 7
        private const val SAVE_TIMEOUT_MILLIS = 5_000L
        private const val SETTINGS_PREFS = "health_settings"
        private const val KEY_USE_MOCK = "use_mock_health"
        private const val KEY_WATCH = "selected_watch"
        private const val KEY_DISCONNECTED = "watch_disconnected"
    }
}
