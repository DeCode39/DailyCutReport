package com.littleone.dailycutreport

internal data class CartDay(val report: DailyReport, val goals: UserGoals, val spending: DailySpending)

internal data class CartImpact(
    val caloriesLeft: Double?,
    val proteinLeft: Double,
    val budgetLeftMicros: Long?
)

/** The first local checkout replaces the Health Connect nutrition fallback for that date. */
internal fun BulkDraft.impact(day: CartDay): CartImpact? {
    if (day.report.date != date || !isValid) return null
    val nutrition = day.report.nutrition
    val calories = nutrition.calories + items.sumOf { it.product.calories * requireNotNull(it.quantity) }
    val protein = nutrition.proteinG + items.sumOf { it.product.proteinG * requireNotNull(it.quantity) }
    val cost = when {
        excludeCostFromBudget -> 0L
        actualPaidText.isNotBlank() -> parseMoneyMicros(actualPaidText)
        else -> bulkEstimateMicros(this)
    }
    val budget = day.goals.dailyBudgetMicros
    val remaining = if (budget > 0 && day.spending.isComplete && cost != null) {
        runCatching { Math.subtractExact(budget - day.spending.knownTotalMicros, cost) }.getOrNull()
    } else null
    return CartImpact(
        day.goals.calorieAllowance(day.report.projectedBurnCalories)?.minus(calories),
        (day.goals.proteinG - protein).coerceAtLeast(0.0),
        remaining
    )
}
