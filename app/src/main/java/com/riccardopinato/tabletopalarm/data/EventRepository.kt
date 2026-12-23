package com.riccardopinato.tabletopalarm.data

import android.content.Context
import android.util.AtomicFile
import com.riccardopinato.tabletopalarm.model.AlarmEvent
import com.riccardopinato.tabletopalarm.model.AlarmEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.max

class EventRepository internal constructor(
    context: Context,
    private val scope: CoroutineScope,
    private val clock: () -> Long
) {
    constructor(context: Context) : this(
        context,
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        { System.currentTimeMillis() }
    )

    private val file =
        File(
            context.filesDir,
            "events.json"
        )

    private val atomicFile =
        AtomicFile(file)

    private sealed interface Operation {
        data class Add(val type: AlarmEventType, val detail: String, val timestamp: Long) : Operation
        data object Clear : Operation
    }

    // FIFO admission before IO dispatch: a prior add cannot reappear after clear.
    // Low-frequency alarm lifecycle transitions, not sensor samples.
    private val operations = Channel<Operation>(Channel.UNLIMITED)

    private val _events =
        MutableStateFlow(
            loadFromDisk()
        )

    val events:
        StateFlow<List<AlarmEvent>> =
        _events.asStateFlow()

    private val _clearFailed = MutableStateFlow(false)

    val clearFailed: StateFlow<Boolean> = _clearFailed.asStateFlow()

    init {
        scope.launch {
            for (operation in operations) {
                when (operation) {
                    is Operation.Add -> addCommitted(operation)
                    Operation.Clear -> clearCommitted()
                }
            }
        }.invokeOnCompletion { operations.close() }
    }

    fun add(type: AlarmEventType, detail: String = "") {
        if (operations.trySend(Operation.Add(type, detail, clock())).isFailure) {
            android.util.Log.w("TabletopAlarm", "Event history queue unavailable")
        }
    }

    fun clear() {
        if (operations.trySend(Operation.Clear).isFailure) {
            _clearFailed.value = true
            android.util.Log.w("TabletopAlarm", "Event history deletion queue unavailable")
        }
    }

    private fun addCommitted(operation: Operation.Add) {
        val event = AlarmEvent(
            id = nextEventId(operation.timestamp),
            timestamp = operation.timestamp,
            type = operation.type,
            detail = operation.detail
        )
        val updated = (listOf(event) + _events.value).take(MAX_EVENTS)
        try {
            persist(updated)
            _events.value = updated
        } catch (_: IOException) {
            android.util.Log.w("TabletopAlarm", "Event history write failed")
        }
    }

    private fun clearCommitted() {
        try {
            persist(emptyList())
            _events.value = emptyList()
            _clearFailed.value = false
        } catch (_: IOException) {
            _clearFailed.value = true
            android.util.Log.w("TabletopAlarm", "Event history deletion failed")
        }
    }

    private fun nextEventId(
        nowMillis: Long
    ): Long {
        val timeBased =
            nowMillis *
                ID_MULTIPLIER

        val lastId =
            _events.value
                .maxOfOrNull {
                    it.id
                }
                ?: 0L

        return max(
            timeBased,
            lastId + 1L
        )
    }

    private fun loadFromDisk():
        List<AlarmEvent> {

        if (!file.exists()) {
            return emptyList()
        }

        return runCatching {
            val raw =
                atomicFile
                    .openRead()
                    .bufferedReader(
                        Charsets.UTF_8
                    )
                    .use {
                        it.readText()
                    }

            val array =
                JSONArray(raw)

            buildList {
                for (
                    i in
                    0 until
                        array.length()
                ) {
                    val item =
                        array
                            .getJSONObject(
                                i
                            )

                    add(
                        AlarmEvent(
                            id =
                                item
                                    .optLong(
                                        "id"
                                    ),
                            timestamp =
                                item
                                    .optLong(
                                        "timestamp"
                                    ),
                            type =
                                runCatching {
                                    AlarmEventType
                                        .valueOf(
                                            item
                                                .optString(
                                                    "type"
                                                )
                                        )
                                }
                                    .getOrDefault(
                                        AlarmEventType
                                            .ERROR
                                    ),
                            detail =
                                item
                                    .optString(
                                        "detail"
                                    )
                        )
                    )
                }
            }
        }
            .getOrDefault(
                emptyList()
            )
    }

    private fun persist(
        events: List<AlarmEvent>
    ) {
        val array =
            JSONArray()

        events.forEach {
            event ->

            array.put(
                JSONObject()
                    .put(
                        "id",
                        event.id
                    )
                    .put(
                        "timestamp",
                        event.timestamp
                    )
                    .put(
                        "type",
                        event.type.name
                    )
                    .put(
                        "detail",
                        event.detail
                    )
            )
        }

        val expected = array.toString()
        val output =
            atomicFile
                .startWrite()

        try {
            output.write(
                expected.toByteArray(Charsets.UTF_8)
            )

            atomicFile
                .finishWrite(
                    output
                )
        } catch (
            throwable:
                Throwable
        ) {
            atomicFile
                .failWrite(
                    output
                )

            throw throwable
        }

        // finishWrite may log rename failure instead of throwing. Confirm disk
        // content for additions as well as deletion before publishing UI state.
        val committed = atomicFile.openRead()
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        if (committed != expected) throw IOException("Event history write not confirmed")
    }

    private companion object {
        const val MAX_EVENTS =
            200

        const val ID_MULTIPLIER =
            1_000L
    }
}
