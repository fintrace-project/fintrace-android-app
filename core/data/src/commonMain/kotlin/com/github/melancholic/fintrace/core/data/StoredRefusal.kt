package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.Refusal
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Core's Problem as the queue holds it. Odd details must not hide a refused write: its code is then unknown.
internal fun readRefusal(problem: String?): Refusal {
    val json = try {
        problem?.let { QueueJson.parseToJsonElement(it) as? JsonObject }
    } catch (_: SerializationException) {
        null
    }
    val errors = json?.get("errors") as? JsonArray
    return Refusal(
        code = json.text("code").orEmpty(),
        fields = errors.orEmpty().mapNotNull { it.text("field") }.toSet(),
        traceId = json.text("traceId"),
    )
}

internal fun JsonElement?.text(name: String) = ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
