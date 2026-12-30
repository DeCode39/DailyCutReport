package com.littleone.dailycutreport

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A user-requested snapshot, separate from both the report and the live burn estimator. */
data class ActivitySample(
    val collectedAt: Long,
    val zone: String,
    val intensity: SampleStatus,
    val cadence: SampleStatus,
    val stepWindows: SampleStatus,
    val days: List<ActivitySampleDay>
) {
    companion object {
        const val KEY = "calibration_activity_sample_v1"
        const val DAYS = 28
    }

    val observedDays get() = days.count { it.hasObservations }
    val intensityDays get() = days.count { it.intensity != null }

    init {
        val zoneId = ZoneId.of(zone)
        val today = Instant.ofEpochMilli(collectedAt).atZone(zoneId).toLocalDate()
        require(days.size == DAYS && collectedAt > 0)
        days.forEachIndexed { index, day ->
            require(day.date == today.minusDays((DAYS - index).toLong()))
            day.validate(zoneId)
        }
        require((intensity == SampleStatus.RECORDED) == days.any { it.intensity != null })
        require((cadence == SampleStatus.RECORDED) == days.any { it.cadence != null })
        require((stepWindows == SampleStatus.RECORDED) == days.any { it.stepWindows != null })
    }
}

enum class SampleStatus(val label: String) {
    RECORDED("recorded"), NO_RECORDS("no records"), UNSUPPORTED("not supported"),
    NOT_GRANTED("not granted"), READ_FAILED("read failed")
}

data class RecordedIntensity(val moderateMs: Long, val vigorousMs: Long, val conflictingMs: Long)
data class StepCadence(val samples: Int, val meanSpm: Double, val peakSpm: Double)
data class StepWindows(val recorded: Int, val moving: Int, val peakStepsIn5Min: Long)
data class ExerciseSummary(val durationMs: Long, val overlapMs: Long, val msByType: Map<Int, Long>)

data class ActivitySampleDay(
    val date: LocalDate,
    val daySeconds: Long,
    val steps: Long?,
    val distanceKm: Double?,
    val providerActiveKcal: Double?,
    val providerTotalKcal: Double?,
    val exercise: ExerciseSummary?,
    val intensity: RecordedIntensity?,
    val cadence: StepCadence?,
    val stepWindows: StepWindows?,
    val sources: Map<String, List<String>> = emptyMap()
) {
    val hasObservations get() = steps != null || distanceKm != null || providerActiveKcal != null ||
        providerTotalKcal != null || exercise != null || intensity != null || cadence != null || stepWindows != null

    internal fun validate(zone: ZoneId) {
        val seconds = Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).seconds
        require(daySeconds == seconds && seconds > 0)
        for ((key, packages) in sources) {
            require(when (key) {
                "dailyTotals" -> steps != null || distanceKm != null || providerActiveKcal != null || providerTotalKcal != null
                "steps" -> stepWindows != null
                "exercise" -> exercise != null
                "intensity" -> intensity != null
                "cadence" -> cadence != null
                else -> false
            })
            require(packages.size in 1..64 && packages == sourcePackages(packages))
        }
        val length = seconds * 1000
        require(steps == null || steps >= 0)
        require(listOfNotNull(distanceKm, providerActiveKcal, providerTotalKcal).all { it.isFinite() && it >= 0 })
        exercise?.let {
            require(it.durationMs in 1..length && it.overlapMs in 0..it.durationMs)
            require(it.msByType.isNotEmpty() && it.msByType.size <= 256)
            require(it.msByType.all { (type, time) -> type >= 0 && time in 1..it.durationMs })
            require(it.msByType.values.sum() >= it.durationMs)
        }
        intensity?.let {
            val times = listOf(it.moderateMs, it.vigorousMs, it.conflictingMs)
            require(times.all { time -> time in 0..length } && times.sum() in 1..length)
        }
        cadence?.let {
            require(it.samples > 0 && it.meanSpm.isFinite() && it.peakSpm.isFinite() &&
                it.meanSpm >= 0 && it.meanSpm <= it.peakSpm + 1e-8)
        }
        stepWindows?.let {
            require(it.recorded in 1..((daySeconds + 299) / 300) && it.moving in 0..it.recorded &&
                it.peakStepsIn5Min >= 0 && (it.moving > 0) == (it.peakStepsIn5Min > 0))
        }
    }
}

internal data class SampleInterval(
    val startMs: Long, val endMs: Long, val type: Int, val sourcePackage: String? = null
)

private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

internal fun sourcePackages(names: Iterable<String>): List<String> = names.asSequence()
    .filter { it.length <= 255 && packageName.matches(it) }.distinct().sorted().take(64).toList()

internal fun intervalSources(start: Long, end: Long, records: List<SampleInterval>): List<String> =
    sourcePackages(records.mapNotNull { record ->
        record.sourcePackage?.takeIf { maxOf(record.startMs, start) < minOf(record.endMs, end) }
    })

/** Split at local midnight. Count duplicate intervals once. Opposed intensity labels
 * are reported separately rather than arbitrarily counting one of the two. */
internal fun summarizeIntervals(
    startMs: Long, endMs: Long, records: List<SampleInterval>
): ExerciseSummary? {
    val changes = sortedMapOf<Long, MutableList<Pair<Int, Int>>>()
    for (record in records) {
        val start = maxOf(startMs, record.startMs)
        val end = minOf(endMs, record.endMs)
        if (end <= start) continue
        changes.getOrPut(start) { mutableListOf() }.add(record.type to 1)
        changes.getOrPut(end) { mutableListOf() }.add(record.type to -1)
    }
    if (changes.isEmpty()) return null
    val active = mutableMapOf<Int, Int>()
    val perType = sortedMapOf<Int, Long>()
    var previous = startMs
    var duration = 0L
    var overlaps = 0L
    for ((time, edges) in changes) {
        val span = time - previous
        if (active.isNotEmpty()) duration += span
        if (active.size > 1) overlaps += span
        for (type in active.keys) perType[type] = (perType[type] ?: 0L) + span
        for ((type, delta) in edges) {
            val next = (active[type] ?: 0) + delta
            if (next == 0) active.remove(type) else active[type] = next
        }
        previous = time
    }
    return ExerciseSummary(duration, overlaps, perType)
}

internal fun summarizeIntensity(startMs: Long, endMs: Long, records: List<SampleInterval>): RecordedIntensity? {
    val summary = summarizeIntervals(startMs, endMs, records) ?: return null
    return RecordedIntensity(
        (summary.msByType[0] ?: 0L) - summary.overlapMs,
        (summary.msByType[1] ?: 0L) - summary.overlapMs,
        summary.overlapMs
    )
}
