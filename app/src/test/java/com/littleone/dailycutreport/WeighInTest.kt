package com.littleone.dailycutreport

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WeighInTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private val day = LocalDate.of(2026, 5, 4)
    private val at = day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private fun prior(days: Long, kg: Double, source: WeightSource = WeightSource.MANUAL) =
        WeightEntry("manual-$days-$kg", day.minusDays(days), at - days * 86_400_000, kg, source)

    @Test fun secondVisitOnSecondCalendarDayAndOverdueOnFirst() {
        val first = WeighInVisits.next(null, day.minusDays(2))
        assertFalse(first.due(null))
        val yesterday = WeighInVisits.next(first, day.minusDays(1))
        assertFalse(WeighInVisits.next(yesterday, yesterday.day).due(null))
        val firstToday = WeighInVisits.next(yesterday, day)
        assertFalse(firstToday.due(day.minusDays(2)))
        val second = WeighInVisits.next(WeighInVisits.decode(firstToday.encode()), day)
        assertTrue(second.due(null))
        assertTrue(second.due(day.minusDays(2)))
        assertFalse(second.due(day.minusDays(1)))
        assertFalse(second.due(day))
        val tomorrow = second.copy(snoozedToday = true)
        assertFalse(WeighInVisits.next(WeighInVisits.decode(tomorrow.encode()), day).due(null))
        assertTrue(WeighInVisits.next(tomorrow, day.plusDays(1)).due(null))
        assertTrue(WeighInVisits.next(null, day).due(day.minusDays(3)))
        assertNull(WeighInVisits.decode("broken"))
    }

    @Test fun medianRejectsSameDayBiasButDoesNotBlockLargeChanges() {
        val history = weighInHistory(day, at, zone, listOf(
            prior(1, 81.0, WeightSource.HEALTH_CONNECT), prior(2, 80.0), prior(3, 79.0),
            prior(3, 66.0), prior(3, 69.0), prior(29, 160.0), prior(0, 500.0)
        ), emptyList())
        assertEquals(80.0, history.referenceKg!!, 0.0)
        assertEquals(WeightSource.HEALTH_CONNECT, history.latest?.source)
        assertTrue(history.needsConfirmation(76.0))
        assertTrue(history.needsConfirmation(WeightUnit.LB.toKg(WeightUnit.LB.fromKg(84.0))))
        assertFalse(history.needsConfirmation(83.99))
        val stale = weighInHistory(day, at, zone, listOf(prior(29, 75.0)), emptyList())
        assertNotNull(stale.latest)
        assertFalse(stale.needsConfirmation(92.0))
        assertNull(stale.lastFoodMinutes)
        assertNull(stale.caloriesBefore)
    }

    @Test fun contextDistinguishesMidnightFromRollingWindowAndSkipsAmbiguousTimes() {
        fun log(minutes: Int, date: LocalDate = day) = DailyFoodLogEntity(
            date = date.toString(), productName = "Synthetic", quantity = 2.0,
            loggedAt = at - minutes * 60_000L, caloriesPerServing = 150.0,
            carbsGPerServing = 20.0, sodiumMgPerServing = 90.0)
        val yesterday = day.minusDays(1)
        val history = weighInHistory(day, at, zone, emptyList(), listOf(
            log(125), log(1440, yesterday), log(1441, yesterday), log(60, yesterday), log(-10), log(0)
        ), DailyReportEntity(yesterday.toString(), steps = 1234, exerciseMinutes = 23))
        assertEquals(125L, history.lastFoodMinutes)
        assertEquals(300.0, history.caloriesBefore!!, 0.0)
        assertEquals(80.0, history.carbs24h!!, 0.0)
        assertEquals(360.0, history.sodium24h!!, 0.0)
        assertEquals(1, history.uncertainFoodTimes)
        assertEquals(1234L, history.previousDaySteps)
        assertEquals(23L, history.previousDayExerciseMinutes)
    }

    @Test fun notesAndPreferencesRoundTripWithoutTransientVisitsOrImplicitZeros() {
        val older = prior(2, 72.0)
        val newer = prior(1, 73.0)
        val notes = mapOf(newer.entryId to WeighInNote(older.recordedAtEpochMs, 0))
        val payload = BackupPayload(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            weights = listOf(older.toEntity(), newer.toEntity()), weighInNotes = notes,
            weightRemindersEnabled = false)
        val json = BackupJson.encode(payload)
        assertFalse(json.contains(REMINDER_VISITS))
        val encrypted = BackupCrypto.encrypt(json.toByteArray(), "sample-only".toCharArray())
        val restored = BackupJson.decode(BackupCrypto.decrypt(encrypted, "sample-only".toCharArray()).decodeToString())
        assertFalse(restored.weightRemindersEnabled)
        assertEquals(notes, restored.weighInNotes)
        val legacy = JSONObject(json)
        val row = legacy.getJSONArray("weightEntries").getJSONObject(1)
        row.getJSONObject("weighIn").put("sinceEpochMs", at)
        assertThrows(IllegalArgumentException::class.java) { BackupJson.decode(legacy.toString()) }
        row.remove("weighIn")
        legacy.remove("weightRemindersEnabled")
        assertTrue(BackupJson.decode(legacy.toString()).weightRemindersEnabled)
        assertTrue(BackupJson.decode(legacy.toString()).weighInNotes.isEmpty())
    }

    @Test fun noteAndWeightTransactionsCheckTheIntervalAndCleanUp() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            NutritionDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.nutritionDao()
            val a = prior(2, 71.0, WeightSource.HEALTH_CONNECT)
            val b = prior(1, 72.0)
            dao.upsertWeightEntry(a.toEntity())
            val note = WeighInNote(a.recordedAtEpochMs, 2)
            val failed = runCatching { dao.recordManualWeight(b.toEntity(), note.copy(sinceEpochMs = 100)) }
            assertTrue(failed.isFailure)
            assertEquals(1, dao.allWeightEntries().size)
            dao.recordManualWeight(b.toEntity(), note)
            val snapshot = dao.weightBackupSnapshot()
            assertEquals(mapOf(b.entryId to note), snapshot.notes)
            dao.removeManualWeight(b.entryId)
            assertTrue(dao.weighInNotes().isEmpty())
            dao.replaceUserData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), UserGoalsEntity(),
                weights = snapshot.entries, weighInNotes = snapshot.notes, weightRemindersEnabled = false)
            assertEquals(snapshot.copy(remindersEnabled = false), dao.weightBackupSnapshot())
            dao.replaceUserData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), UserGoalsEntity())
            assertTrue(dao.weighInNotes().isEmpty())
            assertTrue(dao.weightBackupSnapshot().remindersEnabled)
        } finally { db.close() }
    }
}
