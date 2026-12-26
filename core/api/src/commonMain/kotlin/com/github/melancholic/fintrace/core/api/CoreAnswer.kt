package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.FieldError
import com.github.melancholic.fintrace.core.api.contract.client.infrastructure.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

// Not the generated CoreProblem: its `code` is an enum, and a code Core adds later must still be read.
@Serializable
data class Problem(
    val code: String,
    val title: String? = null,
    val detail: String? = null,
    val traceId: String? = null,
    val errors: List<FieldError> = emptyList(),
)

sealed class CoreAnswerException(
    val status: Int,
    message: String,
) : Exception(message)

class CoreRefusal(
    status: Int,
    val problem: Problem,
) : CoreAnswerException(status, "$status ${problem.code}")

// A proxy's or a portal's answer: nothing in it says what Core made of the request.
class ForeignAnswer(
    status: Int,
) : CoreAnswerException(status, "$status, not an answer of Core")

suspend fun <T : Any> HttpResponse<T>.bodyOrThrow(): T {
    val type = response.contentType()
    if (success) {
        // A captive portal answers 200 too.
        val fromCore = status == HttpStatusCode.NoContent.value || type?.match(ContentType.Application.Json) == true
        return if (fromCore) body() else throw ForeignAnswer(status)
    }
    val problem =
        if (type?.match(ContentType.Application.ProblemJson) == true) parseProblem(response.bodyAsText()) else null
    throw problem?.let { CoreRefusal(status, it) } ?: ForeignAnswer(status)
}

private fun parseProblem(body: String): Problem? = try {
    CoreJson.decodeFromString<Problem>(body)
} catch (_: SerializationException) {
    null
}
