package com.littleone.dailycutreport

import java.lang.reflect.Proxy
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WeighInRemindersTest {
    private val today = LocalDate.of(2026, 3, 9)
    private val prior = WeightEntryEntity("scale", today.minusDays(2).toString(), 1L, 70.0, "HEALTH_CONNECT")
    private val weight = MutableStateFlow<WeightEntryEntity?>(prior)
    private val enabled = MutableStateFlow<String?>(null)
    private var visits: String? = null
    private val dao = Proxy.newProxyInstance(NutritionDao::class.java.classLoader,
        arrayOf(NutritionDao::class.java)) { _, method, args ->
        when (method.name) {
            "metadata" -> visits
            "upsertMetadata" -> { visits = (args!![0] as AppMetadataEntity).value; Unit }
            "observeLatestWeight" -> weight
            "observeMetadata" -> enabled
            else -> error("Unexpected call: ${method.name}")
        }
    } as NutritionDao

    @Test fun recreationAndExternalReturnsDoNotCountAndTomorrowSurvivesRestart() = runTest {
        val session = WeighInReminders(dao, backgroundScope)
        session.onResume(today)
        session.onResume(today)
        runCurrent()
        assertNull(session.prompt.value)
        session.onBackground()
        session.externalReturn()
        session.onResume(today)
        runCurrent()
        assertEquals(1, WeighInVisits.decode(visits)?.opens)
        session.onBackground()
        session.onResume(today)
        runCurrent()
        assertEquals(prior.toDomain(), session.prompt.value?.last)
        session.hide()
        assertNull(session.prompt.value)
        session.onBackground()
        session.onResume(today)
        runCurrent()
        assertNotNull(session.prompt.value)
        session.snoozeTomorrow()
        runCurrent()
        val restarted = WeighInReminders(dao, backgroundScope)
        restarted.onResume(today)
        runCurrent()
        assertNull(restarted.prompt.value)
        restarted.onBackground()
        restarted.onResume(today.plusDays(1))
        runCurrent()
        assertNotNull(restarted.prompt.value)
        weight.value = prior.copy(entryId = "manual-1", source = "MANUAL", date = today.toString())
        runCurrent()
        assertNull(restarted.prompt.value)
    }

    @Test fun importedWeightsAndOngoingInteractionsSuppressDelayedPrompts() = runTest {
        val session = WeighInReminders(dao, backgroundScope)
        val sync = Job()
        session.historyReady = sync
        val overdue = today.plusDays(1)
        session.onResume(overdue)
        runCurrent()
        assertNull(session.prompt.value)
        weight.value = prior.copy(date = today.toString())
        sync.complete()
        runCurrent()
        assertNull(session.prompt.value)
        weight.value = prior
        session.onBackground()
        session.onResume(overdue)
        session.onInteraction()
        runCurrent()
        assertNull(session.prompt.value)
        session.onBackground()
        session.onResume(overdue)
        runCurrent()
        assertNotNull(session.prompt.value)
        enabled.value = "false"
        runCurrent()
        assertNull(session.prompt.value)
        session.onBackground()
        session.onResume(overdue)
        runCurrent()
        assertNull(session.prompt.value)
    }
}
