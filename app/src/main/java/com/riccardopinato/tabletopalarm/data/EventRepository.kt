package com.riccardopinato.tabletopalarm.data

import android.content.Context
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonToken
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
import java.io.StringReader
import java.io.File
import java.io.IOException
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption
import kotlin.math.max

class EventRepository internal constructor(
    context: Context,
    private val scope: CoroutineScope,
    atomicFileFactory: (File) -> AtomicFile,
    private val clock: () -> Long
) {
    internal constructor(context: Context, scope: CoroutineScope, clock: () -> Long) :
        this(context, scope, { AtomicFile(it) }, clock)

    constructor(context: Context) : this(
        context,
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        clock = { System.currentTimeMillis() }
    )

    private val file =
        File(
            context.filesDir,
            "events.json"
        )

    private val atomicFile = atomicFileFactory(file)

    private sealed interface Operation {
        data class Add(val type: AlarmEventType, val detail: String, val timestamp: Long) : Operation
        data object Clear : Operation
    }

    // FIFO admission before IO dispatch: a prior add cannot reappear after clear.
    // Low-frequency alarm lifecycle transitions, not sensor samples.
    private val operations = Channel<Operation>(Channel.UNLIMITED)

    // null means the initial persisted history could not be read, not an empty history.
    private val initialHistory = loadFromDisk()

    val historyUnavailable: Boolean = initialHistory == null

    private val _events = MutableStateFlow(initialHistory ?: emptyList())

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
        if (historyUnavailable) {
            android.util.Log.w("TabletopAlarm", "Event history unavailable; addition withheld")
            return
        }
        try {
            val event = AlarmEvent(
                id = nextEventId(operation.timestamp),
                timestamp = operation.timestamp,
                type = operation.type,
                detail = operation.detail
            )
            val updated = (listOf(event) + _events.value).take(MAX_EVENTS)
            persist(updated)
            _events.value = updated
        } catch (_: IOException) {
            android.util.Log.w("TabletopAlarm", "Event history write failed")
        } catch (_: SecurityException) {
            android.util.Log.w("TabletopAlarm", "Event history write denied")
        }
    }

    private fun clearCommitted() {
        if (historyUnavailable) {
            _clearFailed.value = true
            return
        }
        try {
            persist(emptyList())
            _events.value = emptyList()
            _clearFailed.value = false
        } catch (_: IOException) {
            _clearFailed.value = true
            android.util.Log.w("TabletopAlarm", "Event history deletion failed")
        } catch (_: SecurityException) {
            _clearFailed.value = true
            android.util.Log.w("TabletopAlarm", "Event history deletion denied")
        }
    }

    private fun nextEventId(
        nowMillis: Long
    ): Long {
        // Exhaustion must not wrap, create duplicate IDs, or make the last
        // valid record unreadable. Explicit clearing remains possible.
        val timeBased = try {
            Math.multiplyExact(nowMillis, ID_MULTIPLIER)
        } catch (_: ArithmeticException) {
            throw IOException("Event timestamp cannot produce an identity")
        }
        val lastId = _events.value.maxOfOrNull { it.id } ?: 0L
        if (lastId == Long.MAX_VALUE) throw IOException("Event identities exhausted")
        return max(timeBased, lastId + 1L)
    }

    private fun loadFromDisk(): List<AlarmEvent>? {
        // openRead must run first: Android AtomicFile may recover a legacy .bak
        // even when the base file is absent. Only a genuinely absent base and
        // recovery sidecars, rather than an inaccessible path, mean empty.
        return try {
            val bytes = atomicFile.openRead().use { it.readBytes() }
            val raw = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()

            rejectInvalidStringSyntax(raw)
            JsonReader(StringReader(raw)).use { reader ->
                reader.isLenient = false
                val ids = HashSet<Long>()
                reader.beginArray()
                val records = buildList {
                    while (reader.hasNext()) {
                        reader.beginObject()
                        val seen = HashSet<String>()
                        var id: Long? = null
                        var timestamp: Long? = null
                        var type: AlarmEventType? = null
                        var detail: String? = null
                        while (reader.hasNext()) {
                            val name = reader.nextName()
                            if (!seen.add(name)) throw IOException("Duplicate event field")
                            when (name) {
                                "id" -> id = requiredLong(reader)
                                "timestamp" -> timestamp = requiredLong(reader)
                                "type" -> type = try {
                                    AlarmEventType.valueOf(requiredString(reader))
                                } catch (_: IllegalArgumentException) {
                                    throw IOException("Unknown event type")
                                }
                                "detail" -> detail = requiredString(reader)
                                else -> throw IOException("Unsupported event field")
                            }
                        }
                        reader.endObject()
                        // The bootstrap and every historical writer persisted
                        // exactly these four mandatory typed fields.
                        val event = AlarmEvent(
                            id ?: throw IOException("Missing event identity"),
                            timestamp ?: throw IOException("Missing timestamp"),
                            type ?: throw IOException("Missing event type"),
                            detail ?: throw IOException("Missing event detail")
                        )
                        if (!ids.add(event.id)) throw IOException("Duplicate event identity")
                        add(event)
                    }
                }
                reader.endArray()
                if (reader.peek() != JsonToken.END_DOCUMENT) {
                    throw IOException("Unexpected data after event history")
                }
                records
            }
        } catch (_: FileNotFoundException) {
            val absent = try {
                listOf(file, File(file.path + ".bak"), File(file.path + ".new")).all {
                    Files.notExists(it.toPath(), LinkOption.NOFOLLOW_LINKS)
                }
            } catch (_: SecurityException) {
                false
            }
            if (absent) emptyList() else null
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun requiredLong(reader: JsonReader): Long {
        if (reader.peek() != JsonToken.NUMBER) throw IOException("Invalid event number")
        val raw = reader.nextString()
        if (!raw.matches(INTEGER_PATTERN)) throw IOException("Non-integral event number")
        return raw.toLongOrNull() ?: throw IOException("Event number out of range")
    }

    private fun requiredString(reader: JsonReader): String {
        if (reader.peek() != JsonToken.STRING) throw IOException("Invalid event string")
        val value = reader.nextString()
        var i = 0
        while (i < value.length) {
            val ch = value[i++]
            if (Character.isHighSurrogate(ch)) {
                if (i == value.length || !Character.isLowSurrogate(value[i++])) {
                    throw IOException("Invalid event string surrogate")
                }
            } else if (Character.isLowSurrogate(ch)) {
                throw IOException("Invalid event string surrogate")
            }
        }
        return value
    }

    // JsonReader handles structure and token types in strict mode, but
    // Android readers may still accept raw controls or nonstandard escapes.
    // Validate the JSON string lexemes before interpreting any values.
    private fun rejectInvalidStringSyntax(raw: String) {
        var inString = false
        var i = 0
        while (i < raw.length) {
            val ch = raw[i++]
            if (!inString) {
                if (ch == '"') inString = true
                else if (ch < ' ' && ch != '\t' && ch != '\r' && ch != '\n') {
                    throw IOException("Invalid control in event history")
                }
            } else when {
                ch == '"' -> inString = false
                ch < ' ' -> throw IOException("Unescaped control in event string")
                ch == '\\' -> {
                    if (i == raw.length) throw IOException("Incomplete event string escape")
                    val escaped = raw[i++]
                    if (escaped == 'u') {
                        repeat(4) {
                            if (i == raw.length || raw[i++] !in "0123456789abcdefABCDEF") {
                                throw IOException("Invalid event Unicode escape")
                            }
                        }
                    } else if (escaped !in "\"\\/bfnrt") {
                        throw IOException("Invalid event string escape")
                    }
                }
            }
        }
        if (inString) throw IOException("Unclosed event string")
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
        val INTEGER_PATTERN = Regex("-?(0|[1-9][0-9]*)")

        const val MAX_EVENTS =
            200

        const val ID_MULTIPLIER =
            1_000L
    }
}
