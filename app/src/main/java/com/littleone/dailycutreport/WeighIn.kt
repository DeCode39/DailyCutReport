package com.littleone.dailycutreport

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import org.json.JSONObject

// Only the preference and explicit observations travel in a backup, never visits or snoozes.
internal const val REMINDER_ENABLED = "weigh_in_reminders_enabled_v1"
internal const val REMINDER_VISITS = "weigh_in_visits_v1"
internal const val WEIGH_IN_NOTE = "weigh_in_note_v1:"

data class WeighInNote(val sinceEpochMs: Long, val bowelMovements: Int) {
    init { require(sinceEpochMs > 0 && bowelMovements in 0..999) }
    fun json(): JSONObject = JSONObject().put("sinceEpochMs", sinceEpochMs).put("bowelMovements", bowelMovements)

    companion object {
        fun decode(obj: JSONObject): WeighInNote = WeighInNote(
            (obj.get("sinceEpochMs") as Number).toString().toBigDecimal().longValueExact(),
            (obj.get("bowelMovements") as Number).toString().toBigDecimal().intValueExact()
        )
    }
}

data class WeighInVisits(
    val firstDay: LocalDate,
    val day: LocalDate,
    val opens: Int,
    val snoozedToday: Boolean = false
) {
    fun due(last: LocalDate?): Boolean {
        val dueDate = (last ?: firstDay).plusDays(2)
        return !snoozedToday && (day > dueDate || day == dueDate && opens >= 2)
    }

    fun encode(): String = listOf(firstDay, day, opens, snoozedToday).joinToString("|")

    companion object {
        fun decode(value: String?): WeighInVisits? = value?.let {
            runCatching {
                val parts = it.split('|')
                WeighInVisits(LocalDate.parse(parts[0]), LocalDate.parse(parts[1]),
                    parts[2].toInt().coerceIn(1, 2), parts[3].toBooleanStrict())
            }.getOrNull()
        }

        fun next(previous: WeighInVisits?, today: LocalDate) = when {
            previous == null || previous.firstDay > today -> WeighInVisits(today, today, 1)
            previous.day == today -> previous.copy(opens = 2)
            else -> WeighInVisits(previous.firstDay, today, 1)
        }
    }
}

data class WeighInHistory(
    val latest: WeightEntry?,
    val referenceKg: Double?,
    val lastFoodMinutes: Long?,
    val caloriesBefore: Double?,
    val carbs24h: Double?,
    val sodium24h: Double?,
    val uncertainFoodTimes: Int,
    val previousDaySteps: Long?,
    val previousDayExerciseMinutes: Long?,
    val note: WeighInNote?
) {
    // A typing guard only. Even a flagged value may be explicitly saved unchanged.
    fun needsConfirmation(kg: Double): Boolean = referenceKg?.let {
        abs(kg - it) + 1e-9 >= it * 0.05
    } ?: false
}

private fun List<Double>.medianOrNull(): Double? {
    if (isEmpty()) return null
    val sorted = sorted()
    return (sorted[(size - 1) / 2] + sorted[size / 2]) / 2
}

internal fun weighInHistory(
    date: LocalDate,
    at: Long,
    zone: ZoneId,
    prior: List<WeightEntry>,
    logs: List<DailyFoodLogEntity>,
    yesterday: DailyReportEntity? = null,
    note: WeighInNote? = null
): WeighInHistory {
    val weights = prior.filter { it.recordedAtEpochMs < at && it.weightKg.isFinite() && it.weightKg > 0 }
    // One median per day so a day with many scale readings cannot dominate the reference.
    val reference = weights.filter { it.date in date.minusDays(27)..date }
        .groupBy { it.date }.toSortedMap().values.toList().takeLast(7)
        .mapNotNull { day -> day.map { it.weightKg }.medianOrNull() }.medianOrNull()
    val start = at - Duration.ofDays(1).toMillis()
    val midnight = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val (matched, uncertain) = logs.partition {
        Instant.ofEpochMilli(it.loggedAt).atZone(zone).toLocalDate().toString() == it.date
    }
    val preceding = matched.filter { it.loggedAt in start until at }
    val earlierToday = preceding.filter { it.loggedAt >= midnight }
    return WeighInHistory(
        latest = weights.maxByOrNull { it.recordedAtEpochMs },
        referenceKg = reference,
        lastFoodMinutes = preceding.maxOfOrNull { it.loggedAt }?.let { (at - it) / 60_000 },
        caloriesBefore = earlierToday.takeIf { it.isNotEmpty() }?.sumOf { it.caloriesPerServing * it.quantity },
        carbs24h = preceding.takeIf { it.isNotEmpty() }?.sumOf { it.carbsGPerServing * it.quantity },
        sodium24h = preceding.takeIf { it.isNotEmpty() }?.sumOf { it.sodiumMgPerServing * it.quantity },
        uncertainFoodTimes = uncertain.size,
        previousDaySteps = yesterday?.steps?.takeIf { it > 0 },
        previousDayExerciseMinutes = yesterday?.exerciseMinutes?.takeIf { it > 0 }?.toLong(),
        note = note
    )
}

data class WeightBackupSnapshot(
    val entries: List<WeightEntryEntity>,
    val notes: Map<String, WeighInNote>,
    val remindersEnabled: Boolean
)
