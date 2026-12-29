package com.littleone.dailycutreport

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun ActivitySampleSection(viewModel: SettingsViewModel, state: SettingsUiState) {
    val sample by viewModel.activitySample.collectAsStateWithLifecycle()
    val busy by viewModel.sampling.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.intensityGranted()) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LifecycleResumeEffect(context) {
        granted = context.intensityGranted()
        onPauseOrDispose { }
    }

    HorizontalDivider()
    Text("Activity sample", style = MaterialTheme.typography.titleLarge)
    Text("Collect the last 28 completed days for comparison. Includes movement, exercise and available intensity summaries in your encrypted backup. Does not change calorie targets or burn estimates.",
        style = MaterialTheme.typography.bodySmall)
    when {
        !supportsActivityIntensity() -> Text("Recorded intensity is unavailable on this Android version.")
        granted -> Text("Optional intensity permission granted")
        else -> OutlinedButton(
            onClick = { permission.launch(INTENSITY_PERMISSION) },
            enabled = state.healthAvailable && !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Allow recorded intensity (optional)") }
    }
    Text("Steps and cadence describe movement, not recorded intensity.", style = MaterialTheme.typography.bodySmall)
    Button(
        onClick = viewModel::collectActivitySample,
        enabled = state.healthAvailable && state.corePermissionsGranted && !busy && !state.isRefreshingHealth,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(when {
            busy -> "Working…"
            sample == null -> "Collect 28-day sample"
            else -> "Replace 28-day sample"
        })
    }
    sample?.let { saved ->
        Text("${saved.days.first().date} – ${saved.days.last().date} · ${saved.observedDays}/28 days with data",
            style = MaterialTheme.typography.titleMedium)
        fun coverage(status: SampleStatus, count: Int) =
            if (status == SampleStatus.RECORDED) "$count/28 days" else status.label
        val days = saved.days
        Text("Steps: ${days.count { it.steps != null }}/28 days · Distance: ${days.count { it.distanceKm != null }}/28 days")
        Text("Exercise sessions: ${days.count { it.exercise != null }}/28 days")
        Text("5-minute step counts: ${coverage(saved.stepWindows, days.count { it.stepWindows != null })}")
        Text("Step cadence: ${coverage(saved.cadence, days.count { it.cadence != null })}")
        Text("Recorded intensity: ${coverage(saved.intensity, saved.intensityDays)}")
        days.lastOrNull { it.intensity != null }?.let { day ->
            val intensity = requireNotNull(day.intensity)
            Text("${day.date}: ${formatDecimal(intensity.moderateMs / 60000.0)} min moderate · " +
                "${formatDecimal(intensity.vigorousMs / 60000.0)} min vigorous", style = MaterialTheme.typography.bodySmall)
        }
        if (granted && saved.intensity == SampleStatus.NOT_GRANTED) Text("Replace the sample to include intensity.")
        Text("Export via Settings → Backup & restore. Only the latest sample is kept here.",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { confirmRemoval = true }, enabled = !busy) { Text("Remove sample") }
        if (confirmRemoval) AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text("Remove activity sample?") },
            text = { Text("This removes the local sample only. Previous backups and Health Connect records are unchanged.") },
            confirmButton = { TextButton(onClick = { confirmRemoval = false; viewModel.clearActivitySample() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") } }
        )
    }
}
