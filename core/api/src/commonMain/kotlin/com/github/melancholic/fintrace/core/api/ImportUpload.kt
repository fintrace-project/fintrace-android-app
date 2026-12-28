package com.github.melancholic.fintrace.core.api

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.BadContentTypeFormatException
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writePacket
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CancellationException
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.RawSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.concurrent.Volatile
import kotlin.random.Random

private const val CHUNK = 64L * 1024

/*
 * The multipart body of an import, read from the file as it is sent: one use. The flags tell what became of
 * the sending, which the exception a client wraps it in does not.
 */
class ImportUpload(
    private val open: () -> RawSource,
    private val timeZone: String,
    private val limit: Long,
) : OutgoingContent.WriteChannelContent() {
    private val boundary = "fintrace-${Random.nextLong().toULong().toString(16)}"

    // The whole body was handed over: until then the server cannot have imported anything.
    @Volatile
    var sent = false
        private set

    @Volatile
    var tooLarge = false
        private set

    @Volatile
    var unreadable = false
        private set

    override val contentType = ContentType.MultiPart.FormData.withParameter("boundary", boundary)

    override suspend fun writeTo(channel: ByteWriteChannel) {
        val source = reading(open)
        try {
            // The file's own name stays on the phone.
            channel.writeStringUtf8(
                "--$boundary\r\nContent-Disposition: form-data; name=\"timeZone\"\r\n\r\n$timeZone\r\n" +
                    "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"history.mok\"\r\n" +
                    "Content-Type: application/octet-stream\r\n\r\n",
            )
            val chunk = Buffer()
            var total = 0L
            while (true) {
                val read = reading { source.readAtMostTo(chunk, CHUNK) }
                if (read == -1L) break
                total += read
                if (total > limit) {
                    tooLarge = true
                    throw IOException("The file is over the limit")
                }
                channel.writePacket(chunk)
                channel.flush()
            }
            // Set first: once the closing line is out, the server may act on the whole body.
            sent = true
            channel.writeStringUtf8("\r\n--$boundary--\r\n")
            channel.flush()
        } finally {
            source.close()
        }
    }

    private inline fun <T> reading(read: () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        unreadable = true
        throw IOException("The file cannot be read")
    }
}

// Core's ImportJob, as far as the app shows it. Read by hand: a new diagnostic's code must not lose the outcome.
data class ImportJob(
    val failed: Boolean,
    val accounts: Int?,
    val categories: Int?,
    val operations: Int?,
)

// A refused job comes with 422 and the same body as a successful one; every other answer is sorted as usual.
internal suspend fun importJob(response: HttpResponse): ImportJob {
    val answersWithJob = response.status == HttpStatusCode.OK || response.status == HttpStatusCode.UnprocessableEntity
    val json = try {
        response.contentType()?.match(ContentType.Application.Json) == true
    } catch (_: BadContentTypeFormatException) {
        false
    }
    val job = if (answersWithJob && json) {
        try {
            CoreJson.parseToJsonElement(response.bodyAsText()) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    } else {
        null
    }
    val status = (job?.get("status") as? JsonPrimitive)?.content
    if (status != "SUCCEEDED" && status != "FAILED") {
        requireSuccess(response)
        throw NoVerdict(response.status.value)
    }

    fun count(name: String) = (job[name] as? JsonPrimitive)?.intOrNull
    return ImportJob(status == "FAILED", count("accounts"), count("categories"), count("operations"))
}
