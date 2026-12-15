package com.littleone.dailycutreport

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class LedgerAccuracyTest {
    private val date = LocalDate.now()
    private val goals = UserGoals(mode = GoalMode.CALORIE, calories = 2000.0, proteinG = 120.0, dailyBudgetMicros = 100_000_000)
    private val item = ProductEntity(productId = "food", name = "Example", purchaseUnitServings = 2.0,
        purchasePriceMicros = 30_000_000, calories = 150.0, proteinG = 10.0)
    private val draft = BulkDraft(date, items = listOf(BulkDraftItem(item)))
    private val report = DailyReport(date, HealthSummary(totalCalories = 2200.0),
        NutritionSummary(entries = 1, calories = 500.0, proteinG = 20.0))

    @Test fun checkoutPreviewUsesItsDestinationAndRespectsDiscountsFreeAndBudgetExclusion() {
        val day = CartDay(report, goals, DailySpending(knownTotalMicros = 20_000_000))
        assertEquals(CartImpact(1200.0, 80.0, 50_000_000), draft.impact(day))
        assertEquals(70_000_000L, draft.copy(actualPaidText = "10").impact(day)!!.budgetLeftMicros)
        assertEquals(80_000_000L, draft.copy(actualPaidText = "0").impact(day)!!.budgetLeftMicros)
        assertEquals(80_000_000L, draft.copy(excludeCostFromBudget = true).impact(day)!!.budgetLeftMicros)
        assertNull(draft.impact(day.copy(spending = DailySpending(unknownEntries = 1)))!!.budgetLeftMicros)
        assertNull(draft.copy(date = date.minusDays(1)).impact(day))
        assertNull(draft.copy(actualPaidText = "x").impact(day))
    }

    @Test fun missingAndZeroAreDistinctAcrossReportsAndWidgets() {
        val missing = report.copy(nutrition = NutritionSummary())
        val activeOnly = report.copy(health = HealthSummary(activeCalories = 200.0))
        val zero = report.copy(nutrition = NutritionSummary(entries = 1))
        val deficitGoals = goals.copy(mode = GoalMode.DEFICIT)
        assertEquals(EnergyBalance.Unavailable, missing.energyBalance)
        assertEquals(EnergyBalance.Unavailable, activeOnly.energyBalance)
        assertEquals(EnergyBalance.Cut(2200.0), zero.energyBalance)
        assertEquals("Intake not recorded", DailyCutWidgetUpdater.widgetState(missing, deficitGoals, null, 0).balance)
        assertEquals("Burn unavailable", DailyCutWidgetUpdater.widgetState(activeOnly, deficitGoals, null, 0).balance)
    }

    @Test fun healthFallbackIsNotAddedToTheFirstLocalCheckout() {
        val hc = report.copy(nutrition = NutritionSummary(), health = HealthSummary(totalCalories = 2200.0,
            nutritionCalories = 1200.0, nutritionProteinG = 50.0, nutritionRecords = 1))
        assertEquals(50.0, hc.effectiveNutrition.proteinG, 0.0)
        assertEquals(1000.0, (hc.energyBalance as EnergyBalance.Cut).calories, 0.0)
        assertEquals(1700.0, draft.impact(CartDay(hc, goals, DailySpending()))!!.caloriesLeft!!, 0.0)
    }

    @Test fun rolloverOnlyFollowsToday() {
        val dates = ReportDateViewModel()
        dates.onDayChanged(date.plusDays(1))
        assertEquals(date.plusDays(1), dates.selectedDate.value)
        dates.select(date.minusDays(3))
        dates.onDayChanged(date.plusDays(1))
        assertEquals(date.minusDays(3), dates.selectedDate.value)
    }

    @Test fun correctionPreviewIncludesExtraNutrientsButNotPrice() {
        val extra = ProductExtraNutrientEntity(item.productId, "Calcium", 10.0, "mg")
        val saved = ProductWithExtras(item, listOf(extra))
        assertTrue(saved.nutritionChanges(item.copy(purchasePriceMicros = 0), listOf(extra)).isEmpty())
        val diff = saved.nutritionChanges(item.copy(calories = 130.0), emptyList())
        assertEquals(listOf("Calories: 150 → 130 kcal", "Calcium: 10 mg → —"), diff)
    }
}
