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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sheridan.dheripu.fitnutrition.model.health.DevPanelState
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.model.health.ForcedOutcome
import sheridan.dheripu.fitnutrition.model.health.HealthScenario
import sheridan.dheripu.fitnutrition.model.health.SimulatedWatch
import kotlinx.coroutines.launch
import sheridan.dheripu.fitnutrition.BuildConfig
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.HealthAlert
import sheridan.dheripu.fitnutrition.model.health.HealthAlertEvaluator
import sheridan.dheripu.fitnutrition.model.health.HealthWeek
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.repository.HealthRepository
import sheridan.dheripu.fitnutrition.repository.RecentHealthStore
import sheridan.dheripu.fitnutrition.repository.MockHealthOverrideStore
import java.time.LocalDate
import java.time.ZoneId

class HealthViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = application.applicationContext
        .getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val realSource = HealthConnectDataSource(application.applicationContext)
    private val overrides = MockHealthOverrideStore(application.applicationContext)
    private val demoWatch = DemoWatchBridge(application.applicationContext)

    private val _devPanel = MutableStateFlow(loadDevPanel())

    /** What the debug dev panel has set: simulated watch, scenario, forced outcome. */
    val devPanel: StateFlow<DevPanelState> = _devPanel.asStateFlow()

    private val _devMessage = MutableStateFlow<String?>(null)

    /** The last thing the dev panel did, or why it couldn't. */
    val devMessage: StateFlow<String?> = _devMessage.asStateFlow()

    private val mockSource = MockHealthDataSource(
        overrides = overrides,
        devPanel = { _devPanel.value }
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

    /** What the walkthrough asks Health Connect for, also while sample data is on. */
    val healthConnectPermissions: Set<String> get() = realSource.requiredPermissions

    /** Whether Health Connect itself is on this phone, whatever the data source. */
    val isHealthConnectInstalled: Boolean get() = realSource.isConfigured

    private val _hasAccess = MutableStateFlow(false)

    /** Whether Health Connect has granted read access, even while the user is disconnected. */
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    private val _healthMetrics = MutableStateFlow<HealthMetrics?>(null)
    val healthMetrics: StateFlow<HealthMetrics?> = _healthMetrics.asStateFlow()

    private val _weeklyMetrics = MutableStateFlow<List<HealthMetrics>>(emptyList())
    val weeklyMetrics: StateFlow<List<HealthMetrics>> = _weeklyMetrics.asStateFlow()

    // last week Firestore sent, shown again when sample data is switched off
    private var savedWeek: List<HealthMetrics> = emptyList()

    private val _sources = MutableStateFlow<List<WatchSource>>(emptyList())

    /** Apps and devices that wrote today's records, watches first. */
    val sources: StateFlow<List<WatchSource>> = _sources.asStateFlow()

    private val _devices = MutableStateFlow(DeviceOverview.EMPTY)

    /** Every device with data this week, and where each of today's numbers comes from. */
    val devices: StateFlow<DeviceOverview> = _devices.asStateFlow()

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
        viewModelScope.launch { _weeklyMetrics.collect { RecentHealthStore.publish(it) } }
        observeWeeklyHistory()
        checkAuthentication()
    }

    /** Switch between mock and real data. Saved so it stays after a restart. */
    fun setUseMockData(enabled: Boolean) {
        if (_useMockData.value == enabled) return
        settings.edit().putBoolean(KEY_USE_MOCK, enabled).apply()
        _useMockData.value = enabled
        // switching modes starts from "not connected", so the connect flow can be shown
        disconnected = true
        _healthMetrics.value = null
        // the week and alerts follow the same source as Today
        _weeklyMetrics.value = if (enabled) emptyList() else savedWeek
        _sources.value = emptyList()
        _devices.value = DeviceOverview.EMPTY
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
            _hasAccess.value = connected && !_useMockData.value && !revokedThisSession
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
        val sample = _useMockData.value
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            val result = source.fetchDay(today())
            // the mode changed while reading: drop this result, the new mode fetches its own
            if (sample != _useMockData.value) {
                _isLoading.value = false
                return@launch
            }
            // sources before the spinner stops, so the connect flow can judge the result
            if (result.isSuccess) {
                _sources.value = source.sourcesFor(today())
                _devices.value = source.deviceOverview(HISTORY_DAYS)
            }
            // stop the spinner as soon as we have numbers, don't wait for the save
            _isLoading.value = false
            result
                .onSuccess { metrics ->
                    _healthMetrics.value = metrics
                    showLocally(listOf(metrics))
                    if (sample) loadSampleWeek() else persistInBackground(metrics)
                }
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "Could not sync your health data."
                }
        }
    }

    // Sample data stays on the phone, so it never overwrites the user's saved history.
    private fun loadSampleWeek() {
        viewModelScope.launch {
            val days = source.fetchRecentDays(HISTORY_DAYS)
            if (_useMockData.value) showLocally(days)
        }
    }

    private fun persistInBackground(today: HealthMetrics) {
        viewModelScope.launch {
            saveToHistory(today)
            val days = source.fetchRecentDays(HISTORY_DAYS)
            if (!_useMockData.value) showLocally(days)
            days.forEach { saveToHistory(it) }
        }
    }

    // Show the week right away instead of waiting for Firestore to send it back.
    private fun showLocally(days: List<HealthMetrics>) {
        if (days.isEmpty()) return
        _weeklyMetrics.value = HealthWeek.merge(days, _weeklyMetrics.value, HISTORY_DAYS)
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
                result.onSuccess { week ->
                    savedWeek = week
                    if (!_useMockData.value) _weeklyMetrics.value = week
                }
                    .onFailure { Log.w(TAG, "Weekly history unavailable: ${it.message}") }
            }
        }
    }

    fun logout() {
        source.disconnect()
        disconnected = true
        _isAuthenticated.value = false
        _healthMetrics.value = null
        _sources.value = emptyList()
        _devices.value = DeviceOverview.EMPTY
        _errorMessage.value = null
    }

    /** Which watch the simulated records claim to be from. */
    fun setSimulatedWatch(watch: SimulatedWatch) {
        updateDevPanel(_devPanel.value.copy(watch = watch))
        if (_useMockData.value) {
            refreshIfConnected()
        } else {
            writeScenarioToHealthConnect()
        }
    }

    /** A second simulated device that takes over sleep and heart rate, or none. */
    fun setSecondDevice(device: SimulatedWatch?) {
        updateDevPanel(_devPanel.value.copy(secondDevice = device))
        if (_useMockData.value) {
            refreshIfConnected()
        } else {
            writeScenarioToHealthConnect()
        }
    }

    /**
     * Puts [scenario]'s week in front of the app: straight into the sample data, or through
     * Demo Watch Sync into Health Connect when reading the real thing.
     */
    fun setScenario(scenario: HealthScenario) {
        updateDevPanel(_devPanel.value.copy(scenario = scenario))
        if (_useMockData.value) {
            _weeklyMetrics.value = emptyList()
            _devMessage.value = "Sample data now shows: ${scenario.title}."
            refreshIfConnected()
        } else {
            writeScenarioToHealthConnect()
        }
    }

    fun setForcedOutcome(outcome: ForcedOutcome) {
        updateDevPanel(_devPanel.value.copy(outcome = outcome))
    }

    /** The outcome the connect run that is starting must end in. Used once. */
    fun takeForcedOutcome(): ForcedOutcome {
        val (outcome, after) = _devPanel.value.takeOutcome()
        updateDevPanel(after)
        return outcome
    }

    // Health Connect finishes a revoke only once this process ends, so until then the grant
    // still reads as there; treat it as gone so the walkthrough starts from the top.
    private var revokedThisSession = false

    /** Takes back Health Connect access, so the tab is back at "Not connected". */
    fun revokeAccess() {
        viewModelScope.launch {
            val revoked = realSource.revokeAccess()
            revokedThisSession = revoked.isSuccess
            logout()
            _hasAccess.value = false
            _devMessage.value = revoked.fold(
                {
                    "Access revoked. The tab is back to Not connected; Health Connect " +
                        "finishes the revoke when the app next restarts."
                },
                { "Couldn't revoke access: ${it.message}" }
            )
        }
    }

    /** Removes everything the demo tools wrote, and goes back to "Not connected". */
    fun clearDemoData() {
        updateDevPanel(_devPanel.value.cleared())
        logout()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { overrides.clearAll() }
            if (_useMockData.value) _weeklyMetrics.value = emptyList()
            val cleared = if (_useMockData.value) Result.success("") else demoWatch.clearWeek()
            _devMessage.value = cleared.fold(
                { "Demo data cleared." },
                { "Sample days cleared, Health Connect not: ${it.message}" }
            )
        }
    }

    private fun writeScenarioToHealthConnect() {
        val panel = _devPanel.value
        viewModelScope.launch {
            _devMessage.value = "Writing ${panel.scenario.title} through Demo Watch Sync…"
            val week = panel.scenario.week(LocalDate.now(ZoneId.systemDefault()))
            demoWatch.writeWeek(week, panel.watch, panel.watchMetrics, append = false)
                .mapCatching { written ->
                    val second = panel.secondDevice ?: return@mapCatching written
                    demoWatch.writeWeek(week, second, panel.secondDeviceMetrics, append = true)
                        .getOrThrow()
                }
                .onSuccess {
                    val devices = listOfNotNull(panel.watch, panel.secondDevice)
                        .joinToString(" and ") { it.label }
                    _devMessage.value = "${panel.scenario.title} is in Health Connect from $devices."
                    refreshIfConnected()
                }
                .onFailure { _devMessage.value = "Couldn't write the week: ${it.message}" }
        }
    }

    private fun refreshIfConnected() {
        if (_isAuthenticated.value) fetchHealthMetrics()
    }

    private fun updateDevPanel(state: DevPanelState) {
        _devPanel.value = state
        settings.edit()
            .putString(KEY_WATCH, state.watch.name)
            .putString(KEY_SCENARIO, state.scenario.name)
            .putString(KEY_SECOND_DEVICE, state.secondDevice?.name)
            .apply()
    }

    private fun loadDevPanel(): DevPanelState = DevPanelState(
        watch = enumOrDefault(settings.getString(KEY_WATCH, null), SimulatedWatch.PIXEL_WATCH),
        scenario = enumOrDefault(
            settings.getString(KEY_SCENARIO, null), HealthScenario.NORMAL_WEEK
        ),
        secondDevice = SimulatedWatch.entries.firstOrNull {
            it.name == settings.getString(KEY_SECOND_DEVICE, null)
        }
    )

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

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
        private const val KEY_DISCONNECTED = "watch_disconnected"
        private const val KEY_WATCH = "dev_simulated_watch"
        private const val KEY_SCENARIO = "dev_scenario"
        private const val KEY_SECOND_DEVICE = "dev_second_device"
    }
}
