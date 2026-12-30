package com.littleone.dailycutreport

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.ActivityIntensityRecord
import android.os.Build
import android.os.OutcomeReceiver
import android.os.ext.SdkExtensions
import androidx.annotation.DoNotInline
import androidx.annotation.RequiresApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val INTENSITY_PERMISSION = "android.permission.health.READ_ACTIVITY_INTENSITY"

internal fun supportsActivityIntensity(): Boolean = Build.VERSION.SDK_INT >= 36 ||
    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 16)

internal fun Context.intensityGranted(): Boolean = supportsActivityIntensity() &&
    checkSelfPermission(INTENSITY_PERMISSION) == PackageManager.PERMISSION_GRANTED

// Keep platform classes out of the normal AndroidX path. Android 14/15 can receive
// this API in U extension 16, before API 36. No preview AndroidX dependency required.
@RequiresApi(36)
internal object RecordedIntensityReader {
    @DoNotInline
    suspend fun intervals(context: Context, start: Instant, end: Instant): List<SampleInterval> {
        val service = requireNotNull(context.getSystemService(android.health.connect.HealthConnectManager::class.java))
        val filter = TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(end).build()
        val result = mutableListOf<SampleInterval>()
        val tokens = mutableSetOf<Long>()
        var next: Long? = null
        do {
            currentCoroutineContext().ensureActive()
            val request = ReadRecordsRequestUsingFilters.Builder(ActivityIntensityRecord::class.java)
                .setTimeRangeFilter(filter).setPageSize(1000)
            next?.let { request.setPageToken(it) }
            val page = suspendCancellableCoroutine<ReadRecordsResponse<ActivityIntensityRecord>> { continuation ->
                service.readRecords(request.build(), context.mainExecutor,
                    object : OutcomeReceiver<ReadRecordsResponse<ActivityIntensityRecord>, HealthConnectException> {
                        override fun onResult(value: ReadRecordsResponse<ActivityIntensityRecord>) {
                            if (continuation.isActive) continuation.resume(value)
                        }
                        override fun onError(error: HealthConnectException) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    })
            }
            for (record in page.records) {
                val type = when (record.activityIntensityType) {
                    ActivityIntensityRecord.ACTIVITY_INTENSITY_TYPE_MODERATE -> 0
                    ActivityIntensityRecord.ACTIVITY_INTENSITY_TYPE_VIGOROUS -> 1
                    else -> continue
                }
                result.add(SampleInterval(record.startTime.toEpochMilli(), record.endTime.toEpochMilli(),
                    type, record.metadata.dataOrigin.packageName))
            }
            next = page.nextPageToken.takeUnless { it == -1L }
            check(next == null || tokens.add(next)) { "Repeated activity page." }
        } while (next != null)
        return result
    }
}
