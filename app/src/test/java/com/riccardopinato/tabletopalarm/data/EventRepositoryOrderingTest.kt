package com.riccardopinato.tabletopalarm.data

import android.content.Context
import android.content.ContextWrapper
import com.riccardopinato.tabletopalarm.model.AlarmEventType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.ArrayDeque
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EventRepositoryOrderingTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var directory: File
    private lateinit var context: Context
    private lateinit var dispatcher: ReverseDispatcher
    private lateinit var scope: CoroutineScope
    private var time = 0L

    @Before fun setup() {
        directory = tmp.newFolder("history")
        context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = directory
        }
        dispatcher = ReverseDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After fun tearDown() {
        scope.cancel()
        dispatcher.drain()
    }

    @Test fun clearCannotBeOvertakenByAnEarlierAddEvenWhenDispatchedInReverse() {
        val repository = EventRepository(context, scope) { time }
        time = 1_000L
        repository.add(AlarmEventType.ARMED, "old")
        repository.clear()
        dispatcher.drain()
        assertEquals(emptyList<Any>(), repository.events.value)
        assertFalse(repository.clearFailed.value)
        assertEquals("[]", File(directory, "events.json").readText())
    }

    @Test fun onlyEventsSubmittedAfterClearSurviveAndPersistInOrder() {
        val repository = EventRepository(context, scope) { time }
        time = 1_000L
        repository.add(AlarmEventType.ARMED, "pre-clear")
        repository.clear()
        time = 2_000L
        repository.add(AlarmEventType.TRIGGERED, "motion")
        time = 3_000L
        repository.add(AlarmEventType.DISARMED, "later")
        time = 99_000L
        dispatcher.drain()
        val events = repository.events.value
        assertEquals(listOf(AlarmEventType.DISARMED, AlarmEventType.TRIGGERED), events.map { it.type })
        assertEquals(listOf(3_000L, 2_000L), events.map { it.timestamp })
        assertEquals(listOf("later", "motion"), events.map { it.detail })
        assertFalse(repository.clearFailed.value)
        val persisted = JSONArray(File(directory, "events.json").readText())
        assertEquals(2, persisted.length())
        assertEquals("DISARMED", persisted.getJSONObject(0).getString("type"))
        assertEquals("TRIGGERED", persisted.getJSONObject(1).getString("type"))
        val reopened = EventRepository(context, scope) { time }
        assertEquals(events, reopened.events.value)
    }

    @Test fun equalTimestampRetainsUniqueIdsAndNewestFirstOrderAcrossBatches() {
        val repository = EventRepository(context, scope) { 1_000L }
        repository.add(AlarmEventType.ARMING_STARTED)
        dispatcher.drain()
        repository.add(AlarmEventType.ARMED)
        repository.add(AlarmEventType.TRIGGERED)
        dispatcher.drain()
        val events = repository.events.value
        assertEquals(listOf(AlarmEventType.TRIGGERED, AlarmEventType.ARMED, AlarmEventType.ARMING_STARTED), events.map { it.type })
        assertEquals(3, events.map { it.id }.toSet().size)
        assertEquals(events.map { it.id }.sortedDescending(), events.map { it.id })
    }

    @Test fun failedClearDoesNotStopQueueAndRetryCommits() {
        val repository = EventRepository(context, scope) { 1_000L }
        repository.add(AlarmEventType.ARMED)
        dispatcher.drain()
        val existing = repository.events.value
        val base = File(directory, "events.json")
        assertTrue(base.delete())
        assertTrue(base.mkdir())
        File(base, "blocking-fixture").writeText("synthetic")
        repository.clear()
        dispatcher.drain()
        assertTrue(repository.clearFailed.value)
        assertEquals(existing, repository.events.value)
        assertTrue(File(base, "blocking-fixture").delete())
        assertTrue(base.delete())
        repository.clear()
        dispatcher.drain()
        assertFalse(repository.clearFailed.value)
        assertEquals("[]", base.readText())
        assertTrue(repository.events.value.isEmpty())
    }

    private class ReverseDispatcher : CoroutineDispatcher() {
        private val pending = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.addLast(block) }
        fun drain() { while (pending.isNotEmpty()) pending.removeLast().run() }
    }
}
