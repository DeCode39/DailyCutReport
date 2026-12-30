package com.littleone.dailycutreport

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WeighInDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun secondOpeningShowsReminderAndUserCanCorrectInsteadOfSavingATypo() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            NutritionDatabase::class.java).build()
        val dao = db.nutritionDao()
        val today = LocalDate.now()
        val day = today.minusDays(2)
        val zone = ZoneId.systemDefault()
        val previous = WeightEntry("from-scale", day, day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            80.0, WeightSource.HEALTH_CONNECT)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val reminders = WeighInReminders(dao, scope)
        val saves = mutableListOf<Pair<Double, WeighInNote?>>()
        val repository = Proxy.newProxyInstance(DailyCutRepository::class.java.classLoader,
            arrayOf(DailyCutRepository::class.java)) { _, method, args ->
            when (method.name) {
                "observeHealthProfile" -> flowOf(HealthProfile())
                "weightContext" -> weighInHistory(today, args!![1] as Long, zone, listOf(previous), emptyList())
                "addManualWeight" -> { saves.add(args!![2] as Double to args[3] as WeighInNote?); Unit }
                else -> error("Unexpected call: ${method.name}")
            }
        } as DailyCutRepository
        val model = HealthViewModel(repository, MutableStateFlow(today))
        fun nextOpening() = compose.runOnIdle { reminders.onBackground(); reminders.onResume() }
        fun waitForTitle() = compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Time for a weigh-in").fetchSemanticsNodes().isNotEmpty()
        }
        try {
            runBlocking { dao.upsertWeightEntry(previous.toEntity()) }
            compose.setContent { DailyCutTheme { WeightReminderHost(reminders, model, true) {} } }
            compose.runOnIdle {
                reminders.onResume()
                reminders.onResume() // no process stop, e.g. rotation
            }
            compose.waitUntil(10_000) { runBlocking { dao.metadata(REMINDER_VISITS) != null } }
            assertEquals(1, runBlocking { WeighInVisits.decode(dao.metadata(REMINDER_VISITS)) }?.opens)
            compose.onNodeWithText("Time for a weigh-in").assertDoesNotExist()
            nextOpening()
            waitForTitle()
            if (android.os.Build.VERSION.SDK_INT >= 29) compose.captureSyntheticReleaseMedia("weigh-in")
            compose.onNodeWithText("Next opening").performScrollTo().performClick()
            compose.onNodeWithText("Time for a weigh-in").assertDoesNotExist()
            nextOpening()
            waitForTitle()
            compose.onNodeWithText("Add count").performScrollTo().performClick()
            compose.onNodeWithText("Weight (kg)").performTextReplacement("70")
            compose.onNodeWithText("Record weight").performClick()
            compose.onNodeWithText("Check this weight").assertIsDisplayed()
            assertTrue(saves.isEmpty())
            compose.onNodeWithText("Edit").performClick()
            compose.onNodeWithText("Weight (kg)").performTextReplacement("79")
            compose.onNodeWithText("Record weight").performClick()
            compose.waitForIdle()
            assertEquals(79.0, saves.single().first, 0.0)
            assertEquals(WeighInNote(previous.recordedAtEpochMs, 0), saves.single().second)
            nextOpening()
            waitForTitle()
            compose.onNodeWithText("Tomorrow").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                runBlocking { WeighInVisits.decode(dao.metadata(REMINDER_VISITS))?.snoozedToday == true }
            }
            nextOpening()
            compose.onNodeWithText("Time for a weigh-in").assertDoesNotExist()
        } finally {
            compose.runOnIdle { reminders.onBackground(); scope.cancel() }
            db.close()
        }
    }
}
