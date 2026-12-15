package com.littleone.dailycutreport

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import java.time.LocalDate

object DailyCutWidgetUpdater {
    suspend fun updateAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val ids = manager.getAppWidgetIds(ComponentName(appContext, QuickScanWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val state = todayState(appContext)
        ids.forEach { id ->
            manager.updateAppWidget(
                id,
                QuickScanWidgetProvider.widgetViews(
                    appContext, state,
                    QuickScanWidgetProvider.isExpanded(manager.getAppWidgetOptions(id))
                )
            )
        }
    }

    private suspend fun todayState(context: Context): TodayWidgetState {
        val dao = NutritionDatabase.get(context).nutritionDao()
        val date = LocalDate.now()
        val today = date.toString()
        val forecast = dao.metadata(burnForecastMetadataKey(date))?.let(BurnForecastCodec::decode)
        val totals = dao.totalsForDate(today)
        val report = (dao.dailyReport(today) ?: DailyReportEntity(date = today)).toDomain(totals.toSummary(emptyMap()))
        val goals = (dao.userGoals() ?: UserGoalsEntity()).toDomain()
        val spending = dao.spendingForDate(today)
        return widgetState(report, goals, forecast, spending.knownTotalMicros)
    }

    internal fun widgetState(report: DailyReport, goals: UserGoals, forecast: BurnForecast?, spent: Long): TodayWidgetState {
        val allowance = goals.calorieAllowance(report.projectedBurnCalories)
        val food = report.recordedIntake
        val intake = food?.let { formatCalories(it) } ?: "—"
        val balanceLabel = when {
            goals.mode == GoalMode.CALORIE -> "$intake / ${formatCalories(goals.calories)} kcal"
            report.projectedBurnCalories == null -> "Burn unavailable"
            food == null -> "Intake not recorded"
            else -> {
                val deficit = requireNotNull(report.projectedBurnCalories) - food
                when {
                    deficit > 0 -> "−${formatCalories(deficit)} kcal deficit"
                    deficit < 0 -> "+${formatCalories(-deficit)} kcal surplus"
                    else -> "Maintenance"
                }
            }
        }
        fun percent(value: Double, target: Double) =
            if (target <= 0.0) 0 else ((value / target) * 100).toInt().coerceIn(0, 100)
        return TodayWidgetState(
            balanceLabel,
            allowance?.let {
                "$intake / ${formatCalories(it)} kcal" +
                    if (forecast?.isEstimate == true) " · ${forecast.confidence.name.lowercase()}" else ""
            } ?: "Intake $intake kcal",
            allowance?.let { percent(food ?: 0.0, it) } ?: 0,
            "${if (food == null) "—" else formatDecimal(report.finalProteinG)} / ${formatDecimal(goals.proteinG)} g protein",
            percent(report.finalProteinG, goals.proteinG),
            if (goals.dailyBudgetMicros > 0L) {
                "${formatMoney(spent, goals.currencyCode)} / ${formatMoney(goals.dailyBudgetMicros, goals.currencyCode)}"
            } else "Budget not set",
            if (goals.dailyBudgetMicros > 0L) percent(spent.toDouble(), goals.dailyBudgetMicros.toDouble()) else 0
        )
    }
}
