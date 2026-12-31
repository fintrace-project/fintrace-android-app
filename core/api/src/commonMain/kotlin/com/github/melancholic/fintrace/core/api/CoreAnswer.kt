package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.FieldError
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.BadContentTypeFormatException
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

// Not the generated CoreProblem: its `code` is an enum, and a code Core adds later must still be read.
data class Problem(
    val code: String,
    val title: String? = null,
    val detail: String? = null,
    val traceId: String? = null,
    val errors: List<FieldError> = emptyList(),
)

// Core refused this write (design record §3.7): sent again, it would be refused again.
class CoreRefusal(
    val status: Int,
    val problem: Problem,
) : Exception("$status ${problem.code}")

// Nothing here says what Core made of the request.
class NoVerdict(
    val status: Int,
    val problem: Problem? = null,
) : Exception("$status, no verdict of Core") {
    // Core or the BFF has no such endpoint: they and the app are of different versions.
    val isUnknownRoute get() = problem?.code == ROUTE_NOT_FOUND
}

// A sign-in or a limit in the way, not the write itself.
private val NOT_ABOUT_THE_WRITE = setOf(401, 403, 429)

private const val ROUTE_NOT_FOUND = "ROUTE_NOT_FOUND"

internal suspend fun requireSuccess(response: HttpResponse) {
    val status = response.status.value
    val type =
        try {
            response.contentType()
        } catch (_: BadContentTypeFormatException) {
            throw NoVerdict(status)
        }
    if (response.status.isSuccess()) {
        // A captive portal answers 200 too.
        if (status == HttpStatusCode.NoContent.value || type?.match(ContentType.Application.Json) == true) return
        throw NoVerdict(status)
    }
    val problem = if (type?.match(ContentType.Application.ProblemJson) == true) readProblem(response) else null
    val noVerdict = NoVerdict(status, problem)
    if (problem == null || problem.code.isBlank() || noVerdict.isUnknownRoute) throw noVerdict
    if (status in 400..499 && status !in NOT_ABOUT_THE_WRITE) throw CoreRefusal(status, problem)
    throw noVerdict
}

// Field by field: odd details must not cost a refusal its code.
private suspend fun readProblem(response: HttpResponse): Problem? {
    val json =
        try {
            CoreJson.parseToJsonElement(response.bodyAsText()) as? JsonObject
        } catch (_: IllegalArgumentException) {
            // Not JSON, or a charset nobody knows.
            null
        } ?: return null

    fun text(name: String) = (json[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    val errors =
        try {
            json["errors"]?.let { CoreJson.decodeFromJsonElement<List<FieldError>>(it) }
        } catch (_: SerializationException) {
            null
        }
    return text("code")?.let { Problem(it, text("title"), text("detail"), text("traceId"), errors.orEmpty()) }
}
