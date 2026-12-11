package sheridan.dheripu.fitnutrition.model

data class User(
    val id: String = "",
    val email: String = "",
    val name: String = "",
    val weight: String = "",
    val height: String = "",
    val fitnessGoal: String = "",
    val activityLevel: String = "",
    val dailyCalorieTarget: String = "",
    val dailyProteinTarget: String = "",
    val dietaryPreference: String = "",
    val dietaryRestrictions: List<String> = emptyList(),
    val availableEquipment: List<String> = emptyList(),
    // Onboarding quiz answers, used by the research recommenders.
    /** Flavour attribute keys the user likes, e.g. "tag:indian", "ing:rice". */
    val likedFlavours: List<String> = emptyList(),
    val dislikedFlavours: List<String> = emptyList(),
    /** Training days per week (2..6), or blank. */
    val daysPerWeek: String = "",
    /** Minutes per session, or blank. */
    val sessionMinutes: String = "",
    /** Body parts to keep out of workouts, e.g. "shoulders". */
    val injuries: List<String> = emptyList(),
    /** Equipment the user enjoys training with; seeds the training-style profile. */
    val favouriteEquipment: List<String> = emptyList(),
    /** When the user last reset their taste and training-style profile; older feedback is ignored. */
    val tasteResetAt: Long = 0L
)
