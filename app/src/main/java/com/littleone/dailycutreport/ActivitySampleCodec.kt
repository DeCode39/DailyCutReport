package com.littleone.dailycutreport

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Explicit allowlist: only package names identify sources. No record, device or account IDs. */
object ActivitySampleCodec {
    fun encode(sample: ActivitySample) = JSONObject().apply {
        put("version", 1)
        put("collectedAt", sample.collectedAt)
        put("zone", sample.zone)
        put("intensityStatus", sample.intensity.name)
        put("cadenceStatus", sample.cadence.name)
        put("stepWindowsStatus", sample.stepWindows.name)
        put("days", JSONArray().apply { sample.days.forEach { put(dayJson(it)) } })
    }

    private fun dayJson(day: ActivitySampleDay) = JSONObject().apply {
        put("date", day.date.toString())
        put("daySeconds", day.daySeconds)
        if (day.sources.isNotEmpty()) put("sources", JSONObject().apply {
            day.sources.forEach { (key, packages) -> put(key, JSONArray(packages)) }
        })
        put("steps", day.steps ?: JSONObject.NULL)
        put("distanceKm", day.distanceKm ?: JSONObject.NULL)
        put("providerActiveKcal", day.providerActiveKcal ?: JSONObject.NULL)
        put("providerTotalKcal", day.providerTotalKcal ?: JSONObject.NULL)
        put("exercise", day.exercise?.let {
            JSONObject().put("durationMs", it.durationMs).put("overlapMs", it.overlapMs)
                .put("msByType", JSONObject(it.msByType.mapKeys { entry -> entry.key.toString() }))
        } ?: JSONObject.NULL)
        put("intensity", day.intensity?.let {
            JSONObject().put("moderateMs", it.moderateMs).put("vigorousMs", it.vigorousMs)
                .put("conflictingMs", it.conflictingMs)
        } ?: JSONObject.NULL)
        put("cadence", day.cadence?.let {
            JSONObject().put("samples", it.samples).put("meanSpm", it.meanSpm).put("peakSpm", it.peakSpm)
        } ?: JSONObject.NULL)
        put("stepWindows", day.stepWindows?.let {
            JSONObject().put("recorded", it.recorded).put("moving", it.moving)
                .put("peakStepsIn5Min", it.peakStepsIn5Min)
        } ?: JSONObject.NULL)
    }

    fun decode(encoded: String): ActivitySample = decode(JSONObject(encoded))

    fun decode(root: JSONObject): ActivitySample {
        require(root.integer("version") == 1) { "Unsupported activity sample version." }
        val rows = root.getJSONArray("days")
        require(rows.length() == ActivitySample.DAYS)
        return ActivitySample(
            root.whole("collectedAt"), root.getString("zone"),
            SampleStatus.valueOf(root.getString("intensityStatus")),
            SampleStatus.valueOf(root.getString("cadenceStatus")),
            SampleStatus.valueOf(root.getString("stepWindowsStatus")),
            List(rows.length()) { decodeDay(rows.getJSONObject(it)) }
        )
    }

    private fun decodeDay(row: JSONObject) = with(row) {
        ActivitySampleDay(
            LocalDate.parse(getString("date")), whole("daySeconds"),
            optional("steps") { whole("steps") }, optional("distanceKm") { decimal("distanceKm") },
            optional("providerActiveKcal") { decimal("providerActiveKcal") },
            optional("providerTotalKcal") { decimal("providerTotalKcal") },
            optional("exercise") {
                val obj = getJSONObject("exercise")
                val types = obj.getJSONObject("msByType")
                require(types.length() <= 256)
                ExerciseSummary(obj.whole("durationMs"), obj.whole("overlapMs"),
                    types.keys().asSequence().associate { key ->
                        val code = key.toInt()
                        require(code.toString() == key)
                        code to types.whole(key)
                    })
            },
            optional("intensity") {
                val obj = getJSONObject("intensity")
                RecordedIntensity(obj.whole("moderateMs"), obj.whole("vigorousMs"), obj.whole("conflictingMs"))
            },
            optional("cadence") {
                val obj = getJSONObject("cadence")
                StepCadence(obj.integer("samples"), obj.decimal("meanSpm"), obj.decimal("peakSpm"))
            },
            optional("stepWindows") {
                val obj = getJSONObject("stepWindows")
                StepWindows(obj.integer("recorded"), obj.integer("moving"), obj.whole("peakStepsIn5Min"))
            },
            if (!has("sources")) emptyMap() else getJSONObject("sources").let { sources ->
                require(sources.length() <= 5)
                sources.keys().asSequence().associateWith { key ->
                    val apps = sources.getJSONArray(key)
                    require(apps.length() in 1..64)
                    List(apps.length()) { apps.get(it) as String }
                }
            }
        )
    }

    private inline fun <T> JSONObject.optional(key: String, read: () -> T): T? =
        if (get(key) === JSONObject.NULL) null else read()

    private fun JSONObject.decimal(key: String) = (get(key) as Number).toDouble()
    private fun JSONObject.whole(key: String) = (get(key) as Number).toString().toBigDecimal().longValueExact()
    private fun JSONObject.integer(key: String) = Math.toIntExact(whole(key))
}
