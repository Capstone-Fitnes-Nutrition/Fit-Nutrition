package sheridan.dheripu.fitnutrition.model

/**
 * One day of health data. Saved in Firestore at users/{uid}/healthMetrics/{yyyy-MM-dd}.
 * Health Connect, the mock and the demo panel all produce this same class.
 */
data class HealthMetrics(
    val date: String = "",
    val steps: Int = 0,
    val distance: Double = 0.0,
    val calories: Int = 0,
    val heartRate: Int = 0,
    val activeMinutes: Int = 0,
    val sleepMinutes: Int = 0,
    val lastSyncTime: String = "",
    val activityLevel: String = "UNKNOWN",
    val timestamp: Long = System.currentTimeMillis()
)
