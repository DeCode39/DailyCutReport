package com.littleone.dailycutreport

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class ActivitySampleTest {
    private fun fixture(today: LocalDate = LocalDate.of(2026, 3, 15)): ActivitySample {
        val zone = ZoneId.of("America/New_York")
        val days = List(28) { i ->
            val date = today.minusDays(28L - i)
            val seconds = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).seconds
            if (i != 27) ActivitySampleDay(date, seconds, null, null, null, null, null, null, null, null)
            else ActivitySampleDay(date, seconds, 5000, 3.1, 0.0, null,
                ExerciseSummary(120000, 0, mapOf(79 to 120000L)), RecordedIntensity(60000, 0, 0),
                StepCadence(200, 90.5, 113.0), StepWindows(120, 35, 510),
                sources = mapOf("exercise" to listOf("com.test.activity"), "steps" to listOf("com.test.steps")))
        }
        return ActivitySample(today.atTime(2, 30).atZone(zone).toInstant().toEpochMilli(), zone.id,
            SampleStatus.RECORDED, SampleStatus.RECORDED, SampleStatus.RECORDED, days)
    }

    @Test fun onlyCompletedLocalDaysAndDstBoundariesAreAccepted() {
        val spring = fixture()
        assertEquals(1, spring.observedDays)
        assertEquals(1, spring.intensityDays)
        assertEquals(23 * 3600L, spring.days.minOf { it.daySeconds })
        assertEquals(25 * 3600L, fixture(LocalDate.of(2026, 11, 9)).days.maxOf { it.daySeconds })
        assertThrows(IllegalArgumentException::class.java) { spring.copy(days = spring.days.drop(1)) }
        assertThrows(IllegalArgumentException::class.java) { spring.copy(days = spring.days.reversed()) }
        assertThrows(IllegalArgumentException::class.java) { spring.copy(intensity = SampleStatus.NOT_GRANTED) }
    }

    @Test fun packagesAreOptionalDistinctAndBoundToContributingIntervals() {
        val intervals = listOf(SampleInterval(-1, 3, 1, "com.test.walk"),
            SampleInterval(1, 4, 1, "com.test.walk"), SampleInterval(4, 6, 1, "org.test.later"),
            SampleInterval(0, 4, 1, "private text"), SampleInterval(3, 4, 1, "app.test"))
        assertEquals(listOf("app.test", "com.test.walk"), intervalSources(0, 4, intervals))
        assertEquals(listOf("org.test.later"), intervalSources(4, 6, intervals))
        val document = ActivitySampleCodec.encode(fixture())
        val day = document.getJSONArray("days").getJSONObject(27)
        day.remove("sources")
        assertTrue(ActivitySampleCodec.decode(document).days.last().sources.isEmpty())
        day.put("sources", JSONObject().put("exercise", org.json.JSONArray().put("bad source")))
        assertThrows(IllegalArgumentException::class.java) { ActivitySampleCodec.decode(document) }
    }

    @Test fun duplicateExerciseAndConflictingIntensityAreNotDoubleCounted() {
        val intervals = listOf(SampleInterval(-5000, 3000, 0), SampleInterval(0, 3000, 0),
            SampleInterval(2000, 5000, 1), SampleInterval(4000, 4500, 1))
        assertEquals(RecordedIntensity(2000, 1000, 1000), summarizeIntensity(0, 4000, intervals))
        assertEquals(RecordedIntensity(0, 1000, 0), summarizeIntensity(4000, 6000, intervals))
        assertNull(summarizeIntensity(6000, 7000, intervals))
        assertEquals(ExerciseSummary(4000, 1000, mapOf(0 to 3000L, 1 to 2000L)),
            summarizeIntervals(0, 4000, intervals))
    }

    @Test fun optionalCoverageDistinguishesEmptyDeniedFailedAndCancelled() = runBlocking {
        assertEquals(SampleStatus.NO_RECORDS, optionalSeries<Int> { emptyMap() }.status)
        assertEquals(SampleStatus.NOT_GRANTED, optionalSeries<Int> { throw SecurityException() }.status)
        assertEquals(SampleStatus.READ_FAILED, optionalSeries<Int> { error("provider unavailable") }.status)
        assertEquals(SampleStatus.RECORDED, optionalSeries { mapOf(LocalDate.now() to 0) }.status)
        try {
            optionalSeries<Int> { throw CancellationException() }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun encryptedBackupRoundTripPreservesUnavailableVersusZeroAndLegacyDocuments() {
        val sample = fixture()
        val payload = BackupPayload(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), activitySample = sample)
        val json = BackupJson.encode(payload)
        val encrypted = BackupCrypto.encrypt(json.toByteArray(), "synthetic-test".toCharArray())
        val restored = BackupJson.decode(BackupCrypto.decrypt(encrypted, "synthetic-test".toCharArray()).decodeToString())
        assertEquals(sample, restored.activitySample)
        assertNull(restored.activitySample!!.days.first().intensity)
        assertEquals(0L, restored.activitySample.days.last().intensity!!.vigorousMs)
        val legacy = JSONObject(json).apply { remove("activitySample") }
        assertNull(BackupJson.decode(legacy.toString()).activitySample)
        assertFalse(BackupJson.encode(payload.copy(activitySample = null)).contains("activitySample"))
    }

    @Test fun restoringLegacyDataClearsThePreviousSnapshotInTheSameTransaction() = runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, NutritionDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = db.nutritionDao()
            val encoded = ActivitySampleCodec.encode(fixture()).toString()
            dao.replaceUserData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), UserGoalsEntity(),
                activitySample = encoded)
            assertEquals(encoded, dao.metadata(ActivitySample.KEY))
            dao.replaceUserData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), UserGoalsEntity())
            assertNull(dao.metadata(ActivitySample.KEY))
        } finally { db.close() }
    }

    @Test fun corruptAndUnsupportedSamplesFailBeforeReplacement() {
        val sample = fixture()
        val encoded = ActivitySampleCodec.encode(sample)
        encoded.getJSONArray("days").getJSONObject(27).getJSONObject("intensity").put("moderateMs", -1L)
        assertThrows(IllegalArgumentException::class.java) { ActivitySampleCodec.decode(encoded) }
        assertThrows(IllegalArgumentException::class.java) {
            ActivitySampleCodec.decode(ActivitySampleCodec.encode(sample).put("version", 2))
        }
    }
}
