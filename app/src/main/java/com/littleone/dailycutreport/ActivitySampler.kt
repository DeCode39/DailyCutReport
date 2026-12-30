package com.littleone.dailycutreport

import android.annotation.SuppressLint
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class SampleSeries<T>(val status: SampleStatus, val byDate: Map<LocalDate, T> = emptyMap())

internal suspend fun <T> optionalSeries(read: suspend () -> Map<LocalDate, T>): SampleSeries<T> = try {
    val data = withTimeoutOrNull(25_000) { read() }
    when {
        data == null -> SampleSeries(SampleStatus.READ_FAILED)
        data.isEmpty() -> SampleSeries(SampleStatus.NO_RECORDS)
        else -> SampleSeries(SampleStatus.RECORDED, data)
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: SecurityException) {
    SampleSeries(SampleStatus.NOT_GRANTED)
} catch (_: Exception) {
    SampleSeries(SampleStatus.READ_FAILED)
}

/** Manual collection only. Never modifies ordinary report data, permissions, or predictions. */
internal class ActivitySampler(
    private val hc: HealthConnectClient,
    private val context: Context,
    private val now: Instant = Instant.now(),
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    private val today = now.atZone(zone).toLocalDate()
    private val dates = List(ActivitySample.DAYS) { today.minusDays((ActivitySample.DAYS - it).toLong()) }
    private fun midnight(date: LocalDate) = date.atStartOfDay(zone).toInstant()
    private val start = midnight(dates.first())
    private val end = midnight(today)
    private val range = TimeRangeFilter.between(start, end)

    suspend fun collect(exercises: suspend (TimeRangeFilter) -> List<SampleInterval>): ActivitySample {
        val sessions = exercises(range)
        val cadenceSources = mutableMapOf<LocalDate, MutableSet<String>>()
        val stepSources = mutableMapOf<LocalDate, MutableSet<String>>()
        val intensitySources = mutableMapOf<LocalDate, List<String>>()
        val days = dates.map { date ->
            val a = midnight(date)
            val b = midnight(date.plusDays(1))
            val total = hc.aggregate(AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL, DistanceRecord.DISTANCE_TOTAL,
                    ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(a, b)
            ))
            ActivitySampleDay(
                date, Duration.between(a, b).seconds, total[StepsRecord.COUNT_TOTAL],
                total[DistanceRecord.DISTANCE_TOTAL]?.inKilometers,
                total[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories,
                total[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories,
                summarizeIntervals(a.toEpochMilli(), b.toEpochMilli(), sessions), null, null, null,
                buildMap {
                    val origins = sourcePackages(total.dataOrigins.map { it.packageName })
                    if (origins.isNotEmpty() && (total[StepsRecord.COUNT_TOTAL] != null ||
                            total[DistanceRecord.DISTANCE_TOTAL] != null ||
                            total[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL] != null ||
                            total[TotalCaloriesBurnedRecord.ENERGY_TOTAL] != null)) put("dailyTotals", origins)
                    val exercise = intervalSources(a.toEpochMilli(), b.toEpochMilli(), sessions)
                    if (exercise.isNotEmpty()) put("exercise", exercise)
                }
            )
        }
        val intensity = readIntensity(intensitySources)
        val cadence = optionalSeries { readCadence(cadenceSources) }
        val windows = optionalSeries { readWindows(stepSources) }
        return ActivitySample(now.toEpochMilli(), zone.id, intensity.status, cadence.status, windows.status,
            days.map { day -> day.copy(
                intensity = intensity.byDate[day.date], cadence = cadence.byDate[day.date],
                stepWindows = windows.byDate[day.date],
                // Never retain partial source lists from a failed or timed-out optional read.
                sources = buildMap {
                    putAll(day.sources)
                    if (day.date in intensity.byDate) intensitySources[day.date]?.takeIf { it.isNotEmpty() }
                        ?.let { put("intensity", it) }
                    if (day.date in cadence.byDate) sourcePackages(cadenceSources[day.date].orEmpty())
                        .takeIf { it.isNotEmpty() }?.let { put("cadence", it) }
                    if (day.date in windows.byDate) sourcePackages(stepSources[day.date].orEmpty())
                        .takeIf { it.isNotEmpty() }?.let { put("steps", it) }
                }
            ) })
    }

    @SuppressLint("NewApi") // supportsActivityIntensity checks API 36 or U extension 16.
    private suspend fun readIntensity(sources: MutableMap<LocalDate, List<String>>): SampleSeries<RecordedIntensity> {
        if (!supportsActivityIntensity()) return SampleSeries(SampleStatus.UNSUPPORTED)
        if (!context.intensityGranted()) return SampleSeries(SampleStatus.NOT_GRANTED)
        return optionalSeries {
            val records = RecordedIntensityReader.intervals(context, start, end)
            dates.mapNotNull { date ->
                val a = midnight(date).toEpochMilli()
                val b = midnight(date.plusDays(1)).toEpochMilli()
                sources[date] = intervalSources(a, b, records)
                summarizeIntensity(a, b, records)
                    ?.let { date to it }
            }.toMap()
        }
    }

    private suspend fun readCadence(sources: MutableMap<LocalDate, MutableSet<String>>): Map<LocalDate, StepCadence> {
        val counts = mutableMapOf<LocalDate, StepCadence>()
        val seen = mutableSetOf<String>()
        var next: String? = null
        do {
            currentCoroutineContext().ensureActive()
            val page = hc.readRecords(ReadRecordsRequest(
                recordType = StepsCadenceRecord::class, timeRangeFilter = range, pageSize = 100, pageToken = next
            ))
            for (record in page.records) for (sample in record.samples) {
                val rate = sample.rate
                if (sample.time < start || sample.time >= end || !rate.isFinite() || rate < 0) continue
                val date = sample.time.atZone(zone).toLocalDate()
                sources.getOrPut(date) { mutableSetOf() }.add(record.metadata.dataOrigin.packageName)
                val old = counts[date] ?: StepCadence(0, 0.0, 0.0)
                val n = old.samples + 1
                counts[date] = StepCadence(n, old.meanSpm + (rate - old.meanSpm) / n, maxOf(old.peakSpm, rate))
            }
            next = page.pageToken
            check(next == null || seen.add(next)) { "Repeated cadence page." }
        } while (next != null)
        return counts
    }

    // Movement distribution is useful even if a provider records no cadence or intensity.
    // A five-minute bucket is NOT a claim that all five minutes were active.
    private suspend fun readWindows(sources: MutableMap<LocalDate, MutableSet<String>>): Map<LocalDate, StepWindows> {
        val counts = mutableMapOf<LocalDate, StepWindows>()
        for (chunk in dates.chunked(3)) {
            val a = midnight(chunk.first())
            val b = midnight(chunk.last().plusDays(1))
            val buckets = hc.aggregateGroupByDuration(AggregateGroupByDurationRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(a, b),
                timeRangeSlicer = Duration.ofMinutes(5)
            ))
            for (bucket in buckets) {
                if (bucket.startTime < a || bucket.startTime >= b) continue
                val steps = bucket.result[StepsRecord.COUNT_TOTAL] ?: continue
                val date = bucket.startTime.atZone(zone).toLocalDate()
                bucket.result.dataOrigins.mapTo(sources.getOrPut(date) { mutableSetOf() }) { it.packageName }
                val old = counts[date] ?: StepWindows(0, 0, 0)
                counts[date] = StepWindows(old.recorded + 1, old.moving + (if (steps > 0) 1 else 0),
                    maxOf(old.peakStepsIn5Min, steps))
            }
        }
        return counts
    }
}
