package com.littleone.dailycutreport

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun WeightReminderHost(
    reminders: WeighInReminders, viewModel: HealthViewModel, canShow: Boolean, message: (String) -> Unit
) {
    val pending by reminders.prompt.collectAsStateWithLifecycle()
    val prompt = pending ?: return
    if (!canShow || prompt.today != LocalDate.now()) {
        LaunchedEffect(prompt) { reminders.hide() }
        return
    }
    val profile by viewModel.weightProfile.collectAsStateWithLifecycle()
    val unit = profile?.weightUnit ?: return
    WeightEntryDialog(prompt.today, unit, viewModel, onDismiss = reminders::hide,
        onSaved = { reminders.hide(); message("Weight saved.") }, onTomorrow = reminders::snoozeTomorrow)
}

private val shortTime = DateTimeFormatter.ofPattern("HH:mm")
private val intervalTime = DateTimeFormatter.ofPattern("dd MMM, HH:mm")

@Composable
internal fun WeightEntryDialog(
    selectedDate: LocalDate,
    unit: WeightUnit,
    viewModel: HealthViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onTomorrow: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isReminder = onTomorrow != null
    val zone = ZoneId.systemDefault()
    var input by rememberSaveable(selectedDate, unit) { mutableStateOf("") }
    var nanoOfDay by rememberSaveable(selectedDate) {
        mutableLongStateOf((if (selectedDate == LocalDate.now()) LocalTime.now() else LocalTime.NOON).toNanoOfDay())
    }
    val time = LocalTime.ofNanoOfDay(nanoOfDay)
    val at = selectedDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
    val kg = parseEntryNumber(input)?.let(unit::toKg)?.takeIf { it.isFinite() && it in 10.0..1000.0 }
    var history by remember(at) { mutableStateOf<WeighInHistory?>(null) }
    var error by remember(at) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirm by remember(at) { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var count by rememberSaveable(at) { mutableStateOf<Int?>(null) }
    LaunchedEffect(at) {
        try { history = viewModel.weightContext(selectedDate, at) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not load previous recordings. Close and retry." }
    }
    val previous = history?.latest
    val valid = kg != null && history != null && !saving
    fun display(value: Double) = "${formatDecimal(unit.fromKg(value))} ${unit.label}"
    fun save() {
        val value = kg ?: return
        val snapshot = history ?: return
        if (saving) return
        if (!confirm && snapshot.needsConfirmation(value)) {
            confirm = true
            return
        }
        val note = previous?.let { last -> count?.let { WeighInNote(last.recordedAtEpochMs, it) } }
        saving = true
        scope.launch {
            try {
                viewModel.saveManualWeight(selectedDate, time, value, note)
                onSaved()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                error = if (e is IllegalArgumentException) e.message else "Could not save weight. Retry."
                confirm = false
            } finally { saving = false }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) { if (confirm) confirm = false else onDismiss() } },
        title = { Text(when {
            confirm -> "Check this weight"
            isReminder -> "Time for a weigh-in"
            else -> "Weight for $selectedDate"
        }) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirm) {
                    Text("You entered ${display(requireNotNull(kg))}. Your recent median was ${display(requireNotNull(history?.referenceKg))}.")
                    Text("Save this reading as entered?")
                } else {
                    previous?.let {
                        Text("Last: ${display(it.weightKg)} · ${it.displayInstant(zone).format(intervalTime)}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    DecimalField("Weight (${unit.label})", input) { input = it; error = null }
                    if (input.isNotBlank() && kg == null) {
                        Text("Check your weight and units.", color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(onClick = {
                        TimePickerDialog(context, { _, hour, minutes -> nanoOfDay = LocalTime.of(hour, minutes).toNanoOfDay() },
                            time.hour, time.minute, true).show()
                    }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                        Text("Recorded at ${time.format(shortTime)}")
                    }
                    if (previous != null) {
                        MovementCount(count, !saving) { count = it }
                    }
                    history?.let {
                        TextButton(onClick = { details = !details }) {
                            Text(if (details) "Hide context" else "View log context")
                        }
                        if (details) WeightContextDetails(it)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (isReminder) {
                        HorizontalDivider()
                        Text("Remind me", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = onDismiss, enabled = !saving) { Text("Next opening") }
                            TextButton(onClick = requireNotNull(onTomorrow), enabled = !saving) { Text("Tomorrow") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { save() }) {
                Text(when {
                    saving -> "Saving…"
                    confirm -> "Confirm"
                    isReminder -> "Record weight"
                    else -> "Save"
                })
            }
        },
        dismissButton = {
            if (confirm) TextButton(onClick = { confirm = false }, enabled = !saving) { Text("Edit") }
            else if (!isReminder) TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") }
        }
    )
}

@Composable
private fun MovementCount(count: Int?, enabled: Boolean, onChange: (Int?) -> Unit) {
    Text("Bowel movements since last weigh-in", style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        if (count == null) {
            Text("Not tracked", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onChange(0) }, enabled = enabled) { Text("Add count") }
        } else {
            OutlinedButton(onClick = { onChange(count - 1) }, enabled = enabled && count > 0,
                modifier = Modifier.size(48.dp).semantics { contentDescription = "Decrease count" },
                contentPadding = PaddingValues(0.dp)) { Text("−") }
            Text(count.toString())
            OutlinedButton(onClick = { onChange(count + 1) }, enabled = enabled && count < 999,
                modifier = Modifier.size(48.dp).semantics { contentDescription = "Increase count" },
                contentPadding = PaddingValues(0.dp)) { Text("+") }
            TextButton(onClick = { onChange(null) }, enabled = enabled) { Text("Clear") }
        }
    }
}

@Composable
internal fun SavedWeightContext(entry: WeightEntry, viewModel: HealthViewModel) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide context" else "View log context")
    }
    if (expanded) {
        var history by remember { mutableStateOf<WeighInHistory?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(entry) {
            try { history = viewModel.weightContext(entry.date, entry.recordedAtEpochMs, entry.entryId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
        }
        history?.let { WeightContextDetails(it) } ?: Text(if (failed) "Context unavailable" else "Loading…")
    }
}

@Composable
private fun WeightContextDetails(history: WeighInHistory) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        history.note?.let { note ->
            val since = Instant.ofEpochMilli(note.sinceEpochMs).atZone(ZoneId.systemDefault()).format(intervalTime)
            Text("Bowel movements since $since: ${note.bowelMovements}")
        }
        val minutes = history.lastFoodMinutes
        if (minutes == null) Text("No timed food logs in the previous 24 hours.")
        else {
            Text("Last food log: ${minutes / 60} h ${minutes % 60} min before")
            history.caloriesBefore?.let { Text("Logged earlier that day: ${formatCalories(it)} kcal") }
            Text("Prior 24 h: ${formatDecimal(requireNotNull(history.carbs24h))} g carbs · " +
                "${formatDecimal(requireNotNull(history.sodium24h))} mg sodium")
        }
        history.previousDaySteps?.let { Text("Previous day: ${formatInteger(it)} steps") }
        history.previousDayExerciseMinutes?.let { Text("Previous day: $it min of exercise") }
        Text("Log times are approximate, not confirmed meal times." +
            if (history.uncertainFoodTimes > 0) " Backdated logs without a matching time were excluded." else "",
            style = MaterialTheme.typography.bodySmall)
    }
}
