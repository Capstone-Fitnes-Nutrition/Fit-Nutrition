package sheridan.dheripu.fitnutrition.model

/**
 * What the two-step onboarding quiz collected: foods first, then training.
 *
 * Reason: registration only saves name, weight, height and goal, so a new user's suggestions
 * stopped at "Your profile needs a few details first". The quiz asks for the missing profile
 * fields too (dietary preference, activity level, equipment owned) when they are blank; a null
 * here means "not asked", so an answer the user already saved is never overwritten.
 */
data class QuizAnswers(
    val likedFlavours: List<String>,
    val dislikedFlavours: List<String>,
    val daysPerWeek: String,
    val sessionMinutes: String,
    val injuries: List<String>,
    val favouriteEquipment: List<String>,
    val dietaryPreference: String? = null,
    val activityLevel: String? = null,
    val availableEquipment: List<String>? = null
) {
    fun applyTo(user: User): User = user.copy(
        likedFlavours = likedFlavours,
        dislikedFlavours = dislikedFlavours,
        daysPerWeek = daysPerWeek,
        sessionMinutes = sessionMinutes,
        injuries = injuries,
        favouriteEquipment = favouriteEquipment,
        dietaryPreference = dietaryPreference?.takeIf(String::isNotBlank) ?: user.dietaryPreference,
        activityLevel = activityLevel?.takeIf(String::isNotBlank) ?: user.activityLevel,
        availableEquipment = availableEquipment?.takeIf { it.isNotEmpty() } ?: user.availableEquipment
    )
}

/** True once the user has answered the taste and training quiz at least once. */
val User.quizTaken: Boolean
    get() = likedFlavours.isNotEmpty() || dislikedFlavours.isNotEmpty() || daysPerWeek.isNotBlank()

/** Profile fields the quiz should also ask for because the engines need them and they are blank. */
val User.needsDietaryPreference: Boolean get() = dietaryPreference.isBlank()
val User.needsActivityLevel: Boolean get() = activityLevel.isBlank()
val User.needsAvailableEquipment: Boolean get() = availableEquipment.isEmpty()
