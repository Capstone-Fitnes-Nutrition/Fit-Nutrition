package sheridan.dheripu.fitnutrition.model.health

import sheridan.dheripu.fitnutrition.model.HealthMetrics

/**
 * The 7-day list on the Health tab. Today's card, this list and the alerts must all show
 * the same source, so a newer reading always replaces an older one for the same date.
 */
object HealthWeek {

    /** [fresh] replaces [shown] on the same date. Newest first, at most [limit] days. */
    fun merge(
        fresh: List<HealthMetrics>,
        shown: List<HealthMetrics>,
        limit: Int
    ): List<HealthMetrics> =
        // associateBy keeps the last entry per date, so fresh goes after shown
        (shown + fresh)
            .filter { it.date.isNotEmpty() }
            .associateBy { it.date }
            .values
            .sortedByDescending { it.date }
            .take(limit)
}
