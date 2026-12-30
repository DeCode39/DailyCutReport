package com.littleone.dailycutreport

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WeighInPrompt(val today: LocalDate, val last: WeightEntry?)

/**
 * Process stop, not activity recreation, arms the next opening. MainActivity consumes
 * the opening on resume, after the system has delivered any external activity result.
 */
class WeighInReminders(
    private val dao: NutritionDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val lock = Mutex()
    private val visible = MutableStateFlow<WeighInPrompt?>(null)
    val prompt = visible.asStateFlow()
    private var consumed = false
    private var generation = 0L
    private var watcher: Job? = null
    var historyReady: Job? = null

    fun onBackground() {
        consumed = false
        hide()
    }

    fun externalReturn() {
        consumed = true
        hide()
    }

    fun onResume(today: LocalDate = LocalDate.now()) {
        if (consumed) return
        consumed = true
        val visit = ++generation
        val history = historyReady
        scope.launch {
            try {
                val visits = lock.withLock {
                    val prior = WeighInVisits.decode(dao.metadata(REMINDER_VISITS))
                    WeighInVisits.next(prior, today).also {
                        dao.upsertMetadata(AppMetadataEntity(REMINDER_VISITS, it.encode()))
                    }
                }
                history?.join()
                if (visit != generation || visits.snoozedToday) return@launch
                watcher = launch {
                    try {
                        combine(dao.observeLatestWeight(), dao.observeMetadata(REMINDER_ENABLED).distinctUntilChanged()) {
                            last, enabled -> last to (enabled != "false")
                        }.collect { (last, enabled) ->
                            val entry = last?.toDomain()
                            if (visit != generation) return@collect
                            if (!enabled || !visits.due(entry?.date) ||
                                visible.value?.let { it.last?.entryId != entry?.entryId } == true) {
                                hide()
                            } else visible.value = WeighInPrompt(today, entry)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { if (visit == generation) hide() }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (visit == generation) hide() }
        }
    }

    // Do not spring a delayed prompt on someone who has already started using the app.
    fun onInteraction() {
        if (consumed && visible.value == null) hide()
    }

    fun snoozeTomorrow() {
        val today = visible.value?.today ?: return
        hide()
        scope.launch {
            try {
                lock.withLock {
                    val state = WeighInVisits.decode(dao.metadata(REMINDER_VISITS))
                    if (state?.day == today) {
                        dao.upsertMetadata(AppMetadataEntity(REMINDER_VISITS, state.copy(snoozedToday = true).encode()))
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Fall back to next opening if local storage is unavailable. */ }
        }
    }

    fun hide() {
        generation++
        watcher?.cancel()
        watcher = null
        visible.value = null
    }
}
