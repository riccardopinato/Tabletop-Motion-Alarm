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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.max

class EventRepository(context: Context) {

    private val file =
        File(
            context.filesDir,
            "events.json"
        )

    private val atomicFile =
        AtomicFile(file)

    private val scope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO
        )

    private val mutex =
        Mutex()

    private val _events =
        MutableStateFlow(
            loadFromDisk()
        )

    val events:
        StateFlow<List<AlarmEvent>> =
        _events.asStateFlow()

    private val _clearFailed = MutableStateFlow(false)

    val clearFailed: StateFlow<Boolean> = _clearFailed.asStateFlow()

    fun add(
        type: AlarmEventType,
        detail: String = ""
    ) {
        scope.launch {
            mutex.withLock {
                val now =
                    System.currentTimeMillis()

                val event =
                    AlarmEvent(
                        id =
                            nextEventId(
                                now
                            ),
                        timestamp =
                            now,
                        type =
                            type,
                        detail =
                            detail
                    )

                val updated =
                    (
                        listOf(event) +
                            _events.value
                        )
                        .take(
                            MAX_EVENTS
                        )

                try {
                    persist(updated)
                    _events.value = updated
                } catch (_: IOException) {
                    // History is best effort. A full disk must not crash the
                    // service or present the uncommitted event as saved.
                    android.util.Log.w("TabletopAlarm", "Event history write failed")
                }
            }
        }
    }

    fun clear() {
        scope.launch {
            mutex.withLock {
                try {
                    persist(emptyList())
                    // AtomicFile.finishWrite() may log a rename failure instead of
                    // throwing. Confirm the committed file before reporting deletion.
                    val committed = atomicFile.openRead()
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    if (committed != "[]") {
                        throw IOException("Event history deletion not confirmed")
                    }
                    _events.value = emptyList()
                    _clearFailed.value = false
                } catch (_: IOException) {
                    // Preserve the last known history and offer retry; never crash
                    // the caller or advertise an unconfirmed deletion.
                    _clearFailed.value = true
                    android.util.Log.w("TabletopAlarm", "Event history deletion failed")
                }
            }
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

        val output =
            atomicFile
                .startWrite()

        try {
            output.write(
                array
                    .toString()
                    .toByteArray(
                        Charsets.UTF_8
                    )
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
    }

    private companion object {
        const val MAX_EVENTS =
            200

        const val ID_MULTIPLIER =
            1_000L
    }
}
