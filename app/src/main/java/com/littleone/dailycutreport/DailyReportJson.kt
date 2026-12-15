package com.littleone.dailycutreport

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import kotlin.math.roundToLong

/** A compact, stable and barcode-free representation intended for clipboard export. */
object DailyReportJson {
    const val SCHEMA_VERSION = 3

    fun encode(state: TodayUiState, generatedAt: Instant = Instant.now()): String {
        val report = state.report
        val neverLoaded = report.savedAtEpochMs <= 0 || report.health.healthConnectStatus == "Not loaded"
        val root = JSONObject()
            .put("internalBurnComparison", state.internalBurn?.toJson()?.apply {
                keys().asSequence().filter { it.endsWith("Kcal") }.toList().forEach { key -> put(key, calories(getDouble(key))) }
            } ?: JSONObject.NULL)
            .put("schemaVersion", SCHEMA_VERSION)
            .put("app", "DailyCutReport")
            .put("date", report.date.toString())
            .put("generatedAt", generatedAt.toString())
            .put("goalMode", state.goals.mode.name.lowercase())
            .put("energy", JSONObject()
                .put("projectedFinalBurnKcal", report.projectedBurnCalories?.let(::calories) ?: JSONObject.NULL)
                .put("recordedBurnSoFarKcal", state.burnForecast?.liveBurnCalories?.let(::calories) ?: JSONObject.NULL)
                .put("estimatedRangeKcal", state.burnForecast?.let { forecast ->
                    if (forecast.lowerBoundCalories == null || forecast.upperBoundCalories == null) JSONObject.NULL
                    else JSONObject()
                        .put("lower", calories(forecast.lowerBoundCalories))
                        .put("upper", calories(forecast.upperBoundCalories))
                } ?: JSONObject.NULL)
                .put("forecastSource", state.burnForecast?.source?.name?.lowercase() ?: JSONObject.NULL)
                .put("forecastConfidence", state.burnForecast?.confidence?.name?.lowercase() ?: JSONObject.NULL)
                .put("forecastSampleDays", state.burnForecast?.sampleDays ?: 0)
                .put("loggedIntakeKcal", report.recordedIntake?.let(::calories) ?: JSONObject.NULL)
                .put("burnMinusIntakeKcal", report.energyBalance.signedCaloriesOrNull()?.let(::calories) ?: JSONObject.NULL)
                .put("verdict", report.verdict.name.lowercase())
                .put("desiredDeficitKcal", calories(state.goals.desiredDeficitCalories))
                .put("effectiveAllowanceKcal", state.calorieAllowance?.let(::calories) ?: JSONObject.NULL))
            .put("activity", JSONObject()
                .put("steps", report.health.steps)
                .put("distanceKm", decimal(report.health.distanceKm))
                .put("activeCaloriesKcal", calories(report.health.activeCalories))
                .put("exerciseSessions", report.health.exerciseSessions)
                .put("exerciseMinutes", report.health.exerciseMinutes)
                .put("source", report.health.healthConnectStatus)
                .put("updatedAt", if (neverLoaded) JSONObject.NULL else Instant.ofEpochMilli(report.savedAtEpochMs).toString())
                .apply {
                    val missing = if (neverLoaded) setOf("steps", "distanceKm", "activeCaloriesKcal", "exerciseSessions", "exerciseMinutes")
                                  else report.health.missingActivityFields
                    missing.forEach { put(it, JSONObject.NULL) }
                })
            .put("nutrition", nutrition(report.nutrition).put("source", "local_food_logs"))
            .put("effectiveIntake", JSONObject().apply {
                val source = when {
                    report.manual.foodCalories != null -> "manual"
                    report.nutrition.entries > 0 -> "local_food_logs"
                    report.health.nutritionRecords > 0 -> "health_connect"
                    else -> "unavailable"
                }
                put("source", source)
                put("caloriesKcal", if (source == "unavailable") JSONObject.NULL else calories(report.finalFoodCalories))
                put("proteinG", if (source == "unavailable") JSONObject.NULL else decimal(report.finalProteinG))
                put("sodiumMg", if (source == "unavailable") JSONObject.NULL else decimal(report.finalSodiumMg))
            })
            .put("targets", targets(state.targets))
            .put("spending", spending(state.spending, state.goals))
            .put("foodGroups", foodGroups(state.logs))
        return root.toString(2)
    }

    private fun nutrition(value: NutritionSummary) = JSONObject()
        .put("caloriesKcal", calories(value.calories))
        .put("proteinG", decimal(value.proteinG))
        .put("sodiumMg", decimal(value.sodiumMg))
        .put("carbohydratesG", decimal(value.carbsG))
        .put("fatG", decimal(value.fatG))
        .put("sugarG", decimal(value.sugarG))
        .put("fiberG", decimal(value.fiberG))
        .put("saturatedFatG", decimal(value.saturatedFatG))
        .put("entries", value.entries)

    private fun targets(value: DailyNutritionTargets) = JSONObject()
        .put("caloriesKcal", calories(value.calories))
        .put("proteinG", decimal(value.proteinG))
        .put("sodiumMg", decimal(value.sodiumMg))
        .put("carbohydratesG", decimal(value.carbsG))
        .put("fatG", decimal(value.fatG))
        .put("sugarG", decimal(value.sugarG))
        .put("fiberG", decimal(value.fiberG))
        .put("saturatedFatG", decimal(value.saturatedFatG))

    private fun spending(value: DailySpending, goals: UserGoals) = JSONObject()
        .put("currency", goals.currencyCode)
        .put("knownTotalMicros", value.knownTotalMicros)
        .put("budgetMicros", goals.dailyBudgetMicros)
        .put("unknownEntries", value.unknownEntries)
        .put("complete", value.isComplete)

    private fun foodGroups(logs: List<FoodLogSnapshot>): JSONArray {
        val output = JSONArray()
        logs.groupForDisplay().forEach { group ->
            when (group) {
                is FoodLogGroup.Single -> output.put(JSONObject()
                    .put("type", "entry")
                    .put("items", JSONArray().put(food(group.log))))
                is FoodLogGroup.Bulk -> output.put(JSONObject()
                    .put("type", "order")
                    .put("label", group.label)
                    .put("mealId", group.mealId)
                    .put("items", JSONArray().apply { group.logs.forEach { put(food(it)) } }))
            }
        }
        return output
    }

    private fun food(log: FoodLogSnapshot) = JSONObject()
        .put("name", log.productName)
        .put("brand", log.brand.takeIf(String::isNotBlank) ?: JSONObject.NULL)
        .put("quantity", JSONObject()
            .put("enteredAmount", decimal(log.enteredAmount))
            .put("enteredUnit", log.enteredUnit.lowercase())
            .put("servings", decimal(log.quantity))
            .put("servingLabel", log.servingLabel))
        .put("nutrition", JSONObject()
            .put("caloriesKcal", calories(log.calories))
            .put("proteinG", decimal(log.proteinG))
            .put("sodiumMg", decimal(log.sodiumMg))
            .put("carbohydratesG", decimal(log.carbsG))
            .put("fatG", decimal(log.fatG))
            .put("sugarG", decimal(log.sugarG))
            .put("fiberG", decimal(log.fiberG))
            .put("saturatedFatG", decimal(log.saturatedFatG)))
        .put("cost", JSONObject()
            .put("totalMicros", log.recordedCostMicros ?: JSONObject.NULL)
            .put("source", when {
                log.actualPaidTotalMicros != null -> "actual_paid"
                log.recordedCostMicros != null -> "catalog_estimate"
                else -> "unknown"
            })
            .put("excludedFromBudget", log.excludeCostFromBudget))

    private fun EnergyBalance.signedCaloriesOrNull(): Double? = when (this) {
        EnergyBalance.Unavailable -> null
        is EnergyBalance.Cut -> calories
        is EnergyBalance.Surplus -> -calories
        is EnergyBalance.Maintenance -> calories
    }

    private fun calories(value: Double): Long = value.takeIf(Double::isFinite)?.roundToLong() ?: 0L

    private fun decimal(value: Double): Any = value.takeIf(Double::isFinite)
        ?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros() }
        ?: JSONObject.NULL
}
