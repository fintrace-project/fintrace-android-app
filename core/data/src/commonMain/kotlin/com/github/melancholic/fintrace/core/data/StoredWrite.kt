package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.Write
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val WRITE_FORMAT = 1

// One step per format, over JSON: format 2 adds `1 to { old -> … }`. A step is never changed once released.
internal val upgrades: Map<Int, (JsonObject) -> JsonObject> = emptyMap()

@OptIn(ExperimentalSerializationApi::class)
internal val QueueJson =
    Json {
        classDiscriminator = "type"
        explicitNulls = true
        // Its messages otherwise quote the payload, and failures get logged.
        exceptionsWithDebugInfo = false
    }

// The columns of queued_write that hold the write.
internal data class StoredWrite(
    val type: String,
    val entityId: String,
    val format: Int,
    val payload: String,
)

internal fun Write.stored(): StoredWrite {
    val json = QueueJson.encodeToJsonElement<Write>(this).jsonObject
    return StoredWrite(json.text("type"), json.text("id"), WRITE_FORMAT, json.toString())
}

internal fun readWrite(
    format: Int,
    payload: String,
    current: Int = WRITE_FORMAT,
    steps: Map<Int, (JsonObject) -> JsonObject> = upgrades,
): Write {
    if (format > current) throw UnreadableWrite(format, "this version reads up to $current")
    return try {
        var json = QueueJson.parseToJsonElement(payload).jsonObject
        for (step in format until current) json = steps.getValue(step)(json)
        QueueJson.decodeFromJsonElement<Write>(json)
    } catch (e: Exception) {
        // Not as the cause: its message may quote the payload.
        throw UnreadableWrite(format, e::class.simpleName)
    }
}

// The one failure of readWrite, whatever is wrong with the row.
internal class UnreadableWrite(
    format: Int,
    reason: String?
) : Exception("A queued write of format $format cannot be read: $reason")

private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
