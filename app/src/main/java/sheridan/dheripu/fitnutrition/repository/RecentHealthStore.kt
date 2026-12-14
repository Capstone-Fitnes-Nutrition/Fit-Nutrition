package sheridan.dheripu.fitnutrition.repository

import sheridan.dheripu.fitnutrition.model.HealthMetrics

/**
 * The week the Health tab is showing right now, sample or real. The recommender reads it so
 * the readiness rule sees exactly what the user sees, including dev-panel scenarios that are
 * never written to Firestore. Empty until the Health tab has loaded a week in this process.
 */
object RecentHealthStore {
    @Volatile
    var days: List<HealthMetrics> = emptyList()
        private set

    fun publish(week: List<HealthMetrics>) {
        days = week
    }
}
