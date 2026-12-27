package com.riccardopinato.tabletopalarm.data

import android.content.Context
import android.content.ContextWrapper
import android.util.AtomicFile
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
import java.io.FileOutputStream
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

    @Test fun deniedPersistenceDoesNotTerminateQueueAndDoesNotPublishChanges() {
        var deny = false
        val repository = EventRepository(context, scope, atomicFileFactory = { file ->
            object : AtomicFile(file) {
                override fun startWrite(): FileOutputStream {
                    if (deny) throw SecurityException("Synthetic write denial")
                    return super.startWrite()
                }
            }
        }) { time }
        time = 1_000L
        repository.add(AlarmEventType.ARMED)
        dispatcher.drain()
        val previous = repository.events.value
        val base = File(directory, "events.json")
        val previousBytes = base.readText()
        deny = true
        repository.add(AlarmEventType.TRIGGERED)
        repository.clear()
        dispatcher.drain()
        assertTrue(repository.clearFailed.value)
        assertEquals(previous, repository.events.value)
        assertEquals(previousBytes, base.readText())
        deny = false
        time = 2_000L
        repository.add(AlarmEventType.DISARMED)
        dispatcher.drain()
        assertEquals(listOf(AlarmEventType.DISARMED, AlarmEventType.ARMED), repository.events.value.map { it.type })
        repository.clear()
        dispatcher.drain()
        assertFalse(repository.clearFailed.value)
        assertTrue(repository.events.value.isEmpty())
        assertEquals("[]", base.readText())
    }

    @Test fun corruptInitialHistoryIsNotReplacedByAddOrClear() {
        val base = File(directory, "events.json")
        val original = "[invalid history"
        base.writeText(original)
        val repository = EventRepository(context, scope) { 1_000L }
        assertTrue(repository.historyUnavailable)
        repository.add(AlarmEventType.ARMED)
        repository.clear()
        dispatcher.drain()
        assertEquals(original, base.readText())
        assertTrue(repository.clearFailed.value)
        assertTrue(repository.events.value.isEmpty())
    }

    @Test fun validJsonWithInvalidOrUnsupportedRecordsIsNotRewritten() {
        val fixtures = listOf(
            """[{"id":1,"timestamp":1,"type":"ARMED"}]""",
            """[{"id":"1","timestamp":1,"type":"ARMED","detail":""}]""",
            """[{"id":1,"timestamp":1.5,"type":"ARMED","detail":""}]""",
            """[{"id":1,"timestamp":1,"type":"FUTURE_TYPE","detail":""}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":null}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":"","future":2}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":""},{"id":1,"timestamp":2,"type":"DISARMED","detail":""}]""",
            """[{"id":1,"id":2,"timestamp":1,"type":"ARMED","detail":""}]""",
            """[{'id':1,"timestamp":1,"type":"ARMED","detail":""}]""",
            """[/*unsupported*/{"id":1,"timestamp":1,"type":"ARMED","detail":""}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":"bad\q"}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":"\uD800"}]""",
            """[{"id":1,"timestamp":1,"type":"ARMED","detail":"RAW_NUL"}]""".replace("RAW_NUL", '\u0000'.toString()),
            """[]""" + '\u0000',
            """[] []"""
        )
        val base = File(directory, "events.json")
        for (original in fixtures) {
            base.writeText(original)
            val repository = EventRepository(context, scope) { 1_000L }
            assertTrue(original, repository.historyUnavailable)
            repository.add(AlarmEventType.ARMED)
            repository.clear()
            dispatcher.drain()
            assertEquals(original, base.readText())
            assertTrue(repository.events.value.isEmpty())
        }
    }

    @Test fun malformedUtf8CannotBeNormalizedToReplacementCharacters() {
        val base = File(directory, "events.json")
        val prefix = """[{"id":1,"timestamp":1,"type":"ARMED","detail":""" + "\""
        val bytes = prefix.toByteArray() + byteArrayOf(0xC3.toByte(), 0x28) + "\"}]".toByteArray()
        base.writeBytes(bytes)
        val repository = EventRepository(context, scope) { 1_000L }
        assertTrue(repository.historyUnavailable)
        repository.add(AlarmEventType.ARMED)
        dispatcher.drain()
        assertTrue(bytes.contentEquals(base.readBytes()))
    }

    @Test fun maximumIdentityCanBeReadButCannotWrapOrDiscardHistory() {
        val base = File(directory, "events.json")
        base.writeText("""[{"id":9223372036854775806,"timestamp":1,"type":"ARMED","detail":"legacy"}]""")
        val repository = EventRepository(context, scope) { 1_000L }
        assertFalse(repository.historyUnavailable)
        repository.add(AlarmEventType.TRIGGERED)
        dispatcher.drain()
        assertEquals(Long.MAX_VALUE, repository.events.value.first().id)
        val committed = base.readText()
        val reopened = EventRepository(context, scope) { 2_000L }
        assertFalse(reopened.historyUnavailable)
        assertEquals(repository.events.value, reopened.events.value)
        reopened.add(AlarmEventType.DISARMED)
        dispatcher.drain()
        assertEquals(committed, base.readText())
        assertEquals(repository.events.value, reopened.events.value)
        reopened.clear()
        dispatcher.drain()
        assertEquals("[]", base.readText())
    }

    @Test fun escapedLegacyUnicodeAndControlsRoundTrip() {
        val base = File(directory, "events.json")
        base.writeText("""[{"id":1,"timestamp":1,"type":"ARMED","detail":"A\n\t\"\/\\\uD83C\uDF33"}]""")
        val repository = EventRepository(context, scope) { 1_000L }
        assertFalse(repository.historyUnavailable)
        val original = repository.events.value.single()
        repository.add(AlarmEventType.TRIGGERED)
        dispatcher.drain()
        val reopened = EventRepository(context, scope) { 2_000L }
        assertEquals(original, reopened.events.value.last())
    }

    @Test fun legacySignedNanoTimeIdentityIsPreserved() {
        val base = File(directory, "events.json")
        base.writeText("""[{"id":-5,"timestamp":1,"type":"ARMED","detail":""}]""")
        val repository = EventRepository(context, scope) { 1_000L }
        assertFalse(repository.historyUnavailable)
        assertEquals(-5L, repository.events.value.single().id)
        repository.add(AlarmEventType.TRIGGERED)
        dispatcher.drain()
        assertEquals(-5L, repository.events.value.last().id)
    }

    @Test fun inaccessibleInitialHistoryIsPreserved() {
        val base = File(directory, "events.json")
        assertTrue(base.mkdir())
        val fixture = File(base, "preserve")
        fixture.writeText("existing data")
        val repository = EventRepository(context, scope) { 1_000L }
        assertTrue(repository.historyUnavailable)
        repository.add(AlarmEventType.ARMED)
        repository.clear()
        dispatcher.drain()
        assertEquals("existing data", fixture.readText())
        assertTrue(repository.clearFailed.value)
    }

    @Test fun legacyAtomicFileBackupIsRecoveredBeforeAppend() {
        val backup = File(directory, "events.json.bak")
        backup.writeText("""[{"id":1,"timestamp":1,"type":"ARMED","detail":"previous"}]""")
        val repository = EventRepository(context, scope) { 1_000L }
        assertFalse(repository.historyUnavailable)
        assertEquals(listOf("previous"), repository.events.value.map { it.detail })
        repository.add(AlarmEventType.TRIGGERED, "new")
        dispatcher.drain()
        assertEquals(listOf("new", "previous"), repository.events.value.map { it.detail })
        val reopened = EventRepository(context, scope) { 1_000L }
        assertEquals(repository.events.value, reopened.events.value)
    }

    @Test fun loneIncompleteAtomicSidecarIsNotTreatedAsAnEmptyHistory() {
        val sidecar = File(directory, "events.json.new")
        val partial = "[incomplete"
        sidecar.writeText(partial)
        val repository = EventRepository(context, scope) { 1_000L }
        assertTrue(repository.historyUnavailable)
        repository.add(AlarmEventType.ARMED)
        repository.clear()
        dispatcher.drain()
        assertEquals(partial, sidecar.readText())
        assertFalse(File(directory, "events.json").exists())
    }

    @Test fun missingHistoryAllowsFirstAppend() {
        val repository = EventRepository(context, scope) { 1_000L }
        assertFalse(repository.historyUnavailable)
        repository.add(AlarmEventType.ARMED)
        dispatcher.drain()
        assertEquals(1, repository.events.value.size)
        assertEquals(1, JSONArray(File(directory, "events.json").readText()).length())
    }

    private class ReverseDispatcher : CoroutineDispatcher() {
        private val pending = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.addLast(block) }
        fun drain() { while (pending.isNotEmpty()) pending.removeLast().run() }
    }
}
