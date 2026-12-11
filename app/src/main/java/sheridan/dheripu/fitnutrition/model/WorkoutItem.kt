package sheridan.dheripu.fitnutrition.model

data class WorkoutItem(
    val exercise: Exercise = Exercise(),
    val sets: Int = 0,
    val reps: Int = 0,
    val time: Int = 0,
    /** Load lifted per set in kg; 0 when not recorded (body weight or cardio). */
    val loadKg: Double = 0.0,
    /** Reps in reserve after the hardest set (ACSM 2026 effort scale); -1 when not recorded. */
    val rir: Int = -1,
    val completedAt: Long = System.currentTimeMillis()
)
